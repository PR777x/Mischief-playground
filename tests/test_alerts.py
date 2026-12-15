from conftest import NEWSLETTER_HEADERS, NOW, make_email

from inboxish.alerts import security_alert_kind
from inboxish.config import Config
from inboxish.llm import FakeLLM
from inboxish.notify import Notifier, Push
from inboxish.pipeline import Pipeline

TOPIC = "test-topic-abc123"


def cfg(**extra):
    return Config.model_validate({"timezone": "America/New_York", "notify": {"ntfy_topic": TOPIC}, **extra})


class Recorder:
    def __init__(self):
        self.calls = []

    def __call__(self, url, headers, data):
        self.calls.append((url, headers, data.decode()))
        return 200


def test_kinds():
    c = cfg()
    assert security_alert_kind(make_email(sender="no-reply@accounts.google.com", subject="Security alert"), [], c) == "sender"
    assert security_alert_kind(make_email(sender="no-reply@accounts.google.com", subject="Your Google storage"), [], c) == ""
    assert security_alert_kind(make_email(sender="x@bank.example", subject="Your verification code is 123"), [], c) == ""
    assert security_alert_kind(make_email(sender="x@weird.example", subject="Unusual sign-in activity"), [], c) == "subject"
    news = make_email(sender="tips@blog.example", subject="5 suspicious emails to avoid", headers=NEWSLETTER_HEADERS)
    assert security_alert_kind(news, [], c) == ""
    assert security_alert_kind(make_email(sender="x@shop.example", subject="Hi"), ["Account Security"], c) == "tag"
    off = cfg(alerts={"security": False})
    assert security_alert_kind(make_email(sender="x@weird.example", subject="Unusual sign-in activity"), [], off) == ""


def test_notifier_sends_once_and_skips_without_topic(store):
    rec = Recorder()
    n = Notifier(cfg(), store, send=rec)
    p = Push("security", "m1", "Security alert from Google", "Body", click="https://mail.google.com/x", priority=4, tags="lock")
    assert n.push(p, NOW) is True
    assert n.push(p, NOW) is False
    assert len(rec.calls) == 1
    url, headers, body = rec.calls[0]
    assert url == f"https://ntfy.sh/{TOPIC}" and headers["Priority"] == "4" and headers["Click"].startswith("https://")
    rec2 = Recorder()
    assert Notifier(Config.model_validate({}), store, send=rec2).push(Push("security", "m2", "t", "b"), NOW) is False
    assert rec2.calls == []


def test_notifier_failure_is_counted_not_raised(store):
    def boom(url, headers, data):
        raise OSError("network down")
    n = Notifier(cfg(), store, send=boom)
    assert n.push(Push("security", "m1", "t", "b"), NOW) is False
    assert n.failed == 1


def test_header_is_one_latin1_line(store):
    rec = Recorder()
    Notifier(cfg(), store, send=rec).push(Push("vip", "k", "Hi ☃\nthere", "b"), NOW)
    title = rec.calls[0][1]["Title"]
    assert "\n" not in title
    title.encode("latin-1")


def test_pipeline_pushes_fresh_security_alert_and_never_archives(store, mail):
    c = cfg(triage={"archive": {"fyi": True, "newsletter": True, "receipt": True, "junk": True}, "min_confidence_to_archive": 0})
    fresh = mail.add(make_email(sender="no-reply@accounts.google.com", subject="Critical security alert", hours_ago=1))
    old = mail.add(make_email(sender="no-reply@accounts.google.com", subject="New sign-in on Windows", hours_ago=30))
    rec = Recorder()
    p = Pipeline(c, store, mail, FakeLLM(c), now=NOW, notifier=Notifier(c, store, send=rec))
    p.run_triage()
    assert len(rec.calls) == 1 and "Security alert" in rec.calls[0][1]["Title"]
    assert "INBOX" in mail.messages[fresh.id].labels and "INBOX" in mail.messages[old.id].labels
    assert store.was_notified("security_seen", fresh.id) and store.was_notified("security_seen", old.id)


def test_pipeline_flags_unknown_sender_as_check_it(store, mail):
    c = cfg()
    mail.add(make_email(sender="alerts@paypa1-secure.example", subject="Your account has been locked"))
    rec = Recorder()
    Pipeline(c, store, mail, FakeLLM(c), now=NOW, notifier=Notifier(c, store, send=rec)).run_triage()
    assert "check it's genuine" in rec.calls[0][2]


def test_dry_run_pushes_nothing(store, mail):
    c = cfg()
    mail.add(make_email(sender="no-reply@accounts.google.com", subject="Security alert"))
    rec = Recorder()
    Pipeline(c, store, mail, FakeLLM(c), now=NOW, dry_run=True, notifier=Notifier(c, store, send=rec, dry_run=True)).run_triage()
    assert rec.calls == []


def test_vip_push_only_when_enabled(store, mail):
    c = cfg(vip_senders=["boss@corp.example"], alerts={"vip": True})
    mail.add(make_email(sender="boss@corp.example", subject="Can you approve the budget?", body="Can you approve by Friday?"))
    rec = Recorder()
    Pipeline(c, store, mail, FakeLLM(c), now=NOW, notifier=Notifier(c, store, send=rec)).run_triage()
    assert any("needs you" in call[1]["Title"] for call in rec.calls)
