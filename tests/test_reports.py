from datetime import datetime, timedelta, timezone

from conftest import ME, NEWSLETTER_HEADERS, NOW, make_email

from inboxish.brief import build_brief, render_brief, send_brief
from inboxish.config import Config
from inboxish.digest import build_digest, render_digest, send_digest
from inboxish.llm import FakeLLM
from inboxish.models import (
    CalendarEvent,
    Category,
    Classification,
    Deadline,
    PackageInfo,
)
from inboxish.providers.fake import FakeCalendarProvider
from inboxish.schedule import brief_due, digest_due, mark_brief_sent


def save(store, email, cat, **kw):
    store.save_decision(email, Classification(cat, 0.9, "llm", **kw))
    return email


# ---------------------------------------------------------------- schedule
def test_brief_due_respects_local_time_and_once_per_day(config, store, mail):
    config.brief.time = "07:00"
    before = datetime(2026, 12, 14, 11, 30, tzinfo=timezone.utc)  # 06:30 New York
    after = datetime(2026, 12, 14, 12, 30, tzinfo=timezone.utc)  # 07:30 New York
    assert not brief_due(config, store, mail, before)
    assert brief_due(config, store, mail, after)
    mark_brief_sent(config, store, after)
    assert not brief_due(config, store, mail, after + timedelta(hours=3))
    assert brief_due(config, store, mail, after + timedelta(days=1))


def test_brief_not_resent_if_found_in_gmail_after_state_loss(config, store, mail):
    t = datetime(2026, 12, 14, 13, 0, tzinfo=timezone.utc)
    mail.now = t
    mail.ensure_labels(config.all_labels)
    mail.send_email(ME, "Your inbox brief - Mon Dec 14", "<p>x</p>", "x", labels=[config.brief_label])
    assert not brief_due(config, store, mail, t + timedelta(minutes=15))
    assert store.get("last_brief_date") == "2026-12-14"


def test_brief_disabled(store, mail):
    cfg = Config.model_validate({"brief": {"enabled": False}})
    assert not brief_due(cfg, store, mail, NOW)


def test_digest_due_on_configured_day(config, store, mail):
    config.digest.day = "sunday"
    config.digest.time = "09:00"
    sunday_10 = datetime(2026, 12, 13, 15, 0, tzinfo=timezone.utc)  # Sun 10:00 NY
    sunday_8 = datetime(2026, 12, 13, 13, 0, tzinfo=timezone.utc)
    monday = datetime(2026, 12, 14, 15, 0, tzinfo=timezone.utc)
    assert digest_due(config, store, mail, sunday_10)
    assert not digest_due(config, store, mail, sunday_8)
    assert not digest_due(config, store, mail, monday)
    send_digest(config, store, mail, None, sunday_10)
    assert not digest_due(config, store, mail, sunday_10 + timedelta(hours=2))


# ------------------------------------------------------------------- brief
def test_brief_sections(config, store, mail):
    q = save(store, mail.add(make_email(sender="a@x.example", subject="Need answer", hours_ago=5)), Category.NEEDS_ME,
             needs_reply=True, summary="A wants an answer", deadlines=[Deadline("Send deck", "2026-12-16")])
    other = save(store, mail.add(make_email(sender="b@x.example", subject="Look at this")), Category.NEEDS_ME)
    replied = save(store, mail.add(make_email(sender="c@x.example", subject="Old q", hours_ago=10, thread_id="tr")),
                   Category.NEEDS_ME, needs_reply=True)
    mail.add(make_email(sender=ME, subject="Re: Old q", hours_ago=2, thread_id="tr", labels=["SENT"]))
    save(store, make_email(sender="d@x.example", subject="Far deadline"), Category.FYI,
         deadlines=[Deadline("Way later", "2027-02-01")])
    save(store, make_email(sender="ship@x.example", subject="Shipped", hours_ago=30), Category.RECEIPT,
         package=PackageInfo("UPS", "1ZA", "shipped"))
    save(store, make_email(sender="ship@x.example", subject="Out for delivery", hours_ago=2), Category.RECEIPT,
         package=PackageInfo("UPS", "1ZA", "out for delivery"))
    save(store, make_email(sender="old@x.example", subject="Delivered long ago", hours_ago=100), Category.RECEIPT,
         package=PackageInfo("USPS", "94", "delivered"))
    save(store, make_email(sender="f@x.example", subject="fyi thing"), Category.FYI, summary="F shipped v2")
    day = datetime(2026, 12, 14, 5, 0, tzinfo=timezone.utc)
    cal = FakeCalendarProvider([CalendarEvent("Standup", day + timedelta(hours=9), day + timedelta(hours=10)),
                                CalendarEvent("Tomorrow", day + timedelta(days=1, hours=9), day + timedelta(days=1, hours=10))])

    b = build_brief(config, store, mail, cal, NOW)
    assert [m.id for m in b.needs_reply] == [q.id]
    assert [m.id for m in b.needs_me_other] == [other.id]
    assert replied.id not in [m.id for m in b.needs_reply + b.needs_me_other]
    assert [e.title for e in b.events] == ["Standup"]
    assert [d.description for d in b.deadlines] == ["Send deck"] and b.deadlines[0].days_left == 2
    assert len(b.packages) == 1 and b.packages[0].status == "out for delivery"
    assert b.fyi and b.fyi[0].summary == "F shipped v2"
    subject, html, text = render_brief(config, b)
    assert "1 to reply" in subject and "1 event" in subject
    assert "A wants an answer" in html and "A wants an answer" in text
    assert "Standup" in html and "Send deck" in text


def test_brief_escapes_hostile_content(config, store, mail):
    save(store, make_email(subject="<script>alert(1)</script>"), Category.NEEDS_ME, needs_reply=True,
         summary='<img src=x onerror="steal()">')
    _, html, text = render_brief(config, build_brief(config, store, None, None, NOW))
    assert "<script>alert(1)</script>" not in html and "&lt;script&gt;" in html
    assert "<img src=x" not in html
    assert "<script>alert(1)</script>" in text  # plain text stays literal


def test_brief_quiet_day(config, store):
    b = build_brief(config, store, None, None, NOW)
    assert b.is_quiet
    _, html, _ = render_brief(config, b)
    assert "Nothing needs you" in html


def test_calendar_failure_is_reported_not_fatal(config, store):
    class Broken:
        def events_between(self, a, b):
            raise TimeoutError()

    b = build_brief(config, store, None, Broken(), NOW)
    assert "calendar" in b.calendar_error.lower()


def test_send_brief_to_self_with_label(config, store, mail):
    save(store, make_email(), Category.NEEDS_ME, needs_reply=True)
    send_brief(config, store, mail, None, NOW)
    assert len(mail.sent) == 1
    s = mail.sent[0]
    assert s.to == ME and config.brief_label in s.labels and s.subject.startswith("Your inbox brief")
    assert store.get("last_brief_date") == "2026-12-14"


def test_send_brief_dry_run_sends_nothing(config, store, mail):
    send_brief(config, store, mail, None, NOW, dry_run=True)
    assert mail.sent == []


# ------------------------------------------------------------------ digest
def test_digest_groups_and_unsubscribe(config, store, mail):
    for i in range(4):
        save(store, make_email(sender="news@weekly.example", sender_name="Weekly", subject=f"Issue {i}", hours_ago=24 * i + 1,
                               headers=NEWSLETTER_HEADERS), Category.NEWSLETTER)
    save(store, make_email(sender="other@blog.example", subject="Post", headers=NEWSLETTER_HEADERS), Category.NEWSLETTER)
    save(store, make_email(sender="old@blog.example", subject="Ancient", hours_ago=24 * 9), Category.NEWSLETTER)
    save(store, make_email(sender="deals@x.example", subject="Sale"), Category.JUNK)
    d = build_digest(config, store, FakeLLM(config), NOW)
    assert d.total == 5 and d.junk_count == 1
    assert d.groups[0].sender == "news@weekly.example" and len(d.groups[0].messages) == 4
    assert d.highlights and d.overview
    assert any(u["sender"] == "news@weekly.example" for u in d.unsubscribe)
    subject, html, text = render_digest(config, d)
    assert "5 newsletters" in subject
    assert "https://news.example/unsub" in html
    assert "Weekly (4)" in text


def test_digest_without_llm_still_works(config, store):
    save(store, make_email(sender="n@x.example", headers=NEWSLETTER_HEADERS), Category.NEWSLETTER)
    d = build_digest(config, store, None, NOW)
    assert d.total == 1 and d.highlights == []
    render_digest(config, d)


def test_brief_security_support_and_waiting_sections(store, mail):
    from inboxish.pipeline import Pipeline
    from inboxish.waiting import track_waiting

    c = Config.model_validate({"timezone": "America/New_York",
                               "support": [{"name": "Shop", "addresses": ["help@shop.example"]}],
                               "labels": {"prefix": ""}})
    mail.add(make_email(sender="no-reply@accounts.google.com", subject="Security alert: new sign-in", hours_ago=2))
    mail.add(make_email(sender="buyer@x.example", subject="Order question", body="Where is it?",
                        to=["help@shop.example"], hours_ago=30))
    s = make_email(sender=ME, subject="Contract", body="Can you sign it?", hours_ago=24 * 4, to=["jane@acme.example"])
    s.labels = ["SENT"]
    mail.add(s)
    Pipeline(c, store, mail, FakeLLM(c), now=NOW).run_triage()
    track_waiting(mail, store, c, NOW)
    data = build_brief(c, store, mail, None, NOW)
    assert [m.subject for m in data.security] == ["Security alert: new sign-in"]
    assert data.support and data.support[0]["overdue"] is True
    assert data.waiting and data.waiting[0]["subject"] == "Contract"
    subject, html, text = render_brief(c, data)
    for needle in ("SECURITY ALERTS", "SUPPORT INBOX", "OVERDUE", "WAITING ON OTHERS"):
        assert needle in text
    assert "Security alerts" in html and "Waiting on others" in html and "/FYI" not in html
