"""Mute, archive-by-tag, label colors, smarter unsubscribe suggestions and
one-click unsubscribe."""

from __future__ import annotations

import re
import urllib.error

import pytest
from conftest import ME, NEWSLETTER_HEADERS, NOW, make_email

from inboxish.cleanup import (
    mute_sender,
    safe_address,
    sweep_sender,
    trash_sender,
    unmute_sender,
)
from inboxish.config import (
    DEFAULT_LABEL_COLORS,
    GMAIL_LABEL_COLORS,
    TAG_COLOR_CYCLE,
    Config,
    ConfigError,
    load_config,
)
from inboxish.digest import build_digest, render_digest
from inboxish.insights import monthly_savings, unsubscribe_candidates
from inboxish.models import Category, Classification
from inboxish.pipeline import Pipeline
from inboxish.providers.fake import FakeMailProvider
from inboxish.store import Store
from inboxish.unsub import UnsubscribeError, one_click_unsubscribe

ONE_CLICK = dict(NEWSLETTER_HEADERS, **{"list-unsubscribe-post": "List-Unsubscribe=One-Click"})
MUTE = "Inboxish/Mute"


def run(cfg, store, mail, dry_run=False):
    return Pipeline(cfg, store, mail, None, dry_run=dry_run, now=NOW).run_triage()


def cfg(**kw) -> Config:
    data = {"timezone": "America/New_York"}
    data.update(kw)
    return Config.model_validate(data)


def news(sender="deals@shop.example", hours_ago=1, **kw):
    return make_email(sender=sender, subject="Big sale", headers=kw.pop("headers", NEWSLETTER_HEADERS), hours_ago=hours_ago, **kw)


# ---------------------------------------------------------------- config
def test_default_colors_are_all_allowed_by_gmail():
    for bg, fg in list(DEFAULT_LABEL_COLORS.values()) + TAG_COLOR_CYCLE:
        assert bg in GMAIL_LABEL_COLORS and fg in GMAIL_LABEL_COLORS


def test_label_colors_cover_every_label_and_custom_wins():
    c = cfg(tags=[{"name": "Pets"}, {"name": "News"}], labels={"custom_colors": {"needs me": "cc3a21", "Pets": "#FFAD47"}})
    colors, forced = c.label_colors()
    assert set(colors) == set(c.all_labels)
    assert colors["Inboxish/Needs me"] == ("#cc3a21", "#ffffff")
    assert colors["Inboxish/Pets"] == ("#ffad47", "#000000")
    assert colors["Inboxish/News"] == TAG_COLOR_CYCLE[0]
    assert forced == {"Inboxish/Needs me", "Inboxish/Pets"}
    assert cfg(labels={"colors": False}).label_colors() == ({}, set())


def test_bad_color_rejected_without_echoing(tmp_path):
    p = tmp_path / "c.yaml"
    p.write_text('labels:\n  custom_colors:\n    Pets: "#123456"\n')
    with pytest.raises(ConfigError) as e:
        load_config(p)
    assert "123456" not in str(e.value) and "palette" in str(e.value)


def test_archive_tags_must_exist_and_mute_is_reserved():
    assert cfg(triage={"archive_tags": "purchases"}).triage.archive_tags == ["purchases"]
    with pytest.raises(ValueError, match="archive_tags"):
        cfg(triage={"archive_tags": ["Nope"]})
    with pytest.raises(ValueError, match="built-in"):
        cfg(tags=[{"name": "Mute"}])


def test_keep_list_matches_addresses_and_domains():
    u = cfg(unsubscribe={"keep": ["@nytimes.com", "news@*.example", "@*.substack.com"]}).unsubscribe
    assert u.keeps("breakingnews@nytimes.com")
    assert u.keeps("news@shop.example")
    assert u.keeps("x@writer.substack.com")
    assert not u.keeps("deals@shop.example")


# ---------------------------------------------------------------- fake search
def test_fake_search_understands_our_queries(mail):
    a = mail.add(news("a@x.example"))
    b = mail.add(news("a@x.example", hours_ago=24 * 10, labels=[]))
    mail.add(news("b@x.example"))
    assert mail.search_ids("from:a@x.example") == [a.id, b.id]
    assert mail.search_ids("from:a@x.example newer_than:2d") == [a.id]
    assert mail.search_ids("from:a@x.example is:unread") == [a.id]
    assert mail.search_ids("from:a@x.example -is:unread") == [b.id]
    mail.trash(a.id)
    assert mail.search_ids("in:inbox from:a@x.example") == [b.id]


# ---------------------------------------------------------------- colors
def test_run_colors_only_uncolored_labels(store, mail):
    c = cfg(labels={"custom_colors": {"FYI": "#43d692"}})
    mail.user_labels.update({"Inboxish/Needs me", "Inboxish/FYI"})
    mail.label_colors["Inboxish/Needs me"] = ("#000000", "#ffffff")  # you colored it in Gmail
    mail.label_colors["Inboxish/FYI"] = ("#000000", "#ffffff")
    run(c, store, mail)
    assert mail.label_colors["Inboxish/Needs me"] == ("#000000", "#ffffff")  # left alone
    assert mail.label_colors["Inboxish/FYI"] == ("#43d692", "#000000")  # custom_colors wins
    assert mail.label_colors["Inboxish/Receipt"] == DEFAULT_LABEL_COLORS["receipt"]


def test_colors_off_and_dry_run_change_nothing(store, mail):
    run(cfg(labels={"colors": False}), store, mail)
    assert mail.label_colors == {}
    run(cfg(), Store(":memory:"), FakeMailProvider(address=ME, now=NOW), dry_run=True)


# ---------------------------------------------------------------- mute
def test_mute_label_clears_inbox_and_future_mail(store, mail):
    c = cfg()
    old1 = mail.add(news(hours_ago=30))
    old2 = mail.add(news(hours_ago=20))
    other = mail.add(news("other@shop.example"))
    run(c, store, mail)
    assert "INBOX" in mail.messages[old1.id].labels  # nothing muted yet

    mail.modify(old2.id, add=[MUTE])  # you, in the Gmail app
    new = mail.add(news(hours_ago=0.1))
    stats = run(c, store, mail)
    for m in (old1, old2, new):
        assert "INBOX" not in mail.messages[m.id].labels
        assert "UNREAD" not in mail.messages[m.id].labels
    assert set(mail.messages[new.id].labels) & set(c.category_labels)  # still labeled
    assert "INBOX" in mail.messages[other.id].labels
    assert store.muted_senders() == {"deals@shop.example"}
    assert stats.archived >= 3
    assert not mail.trashed


def test_mute_with_trash_keeps_the_marked_email(store, mail):
    c = cfg(mute={"action": "trash"})
    marked = mail.add(news(hours_ago=5))
    other = mail.add(news(hours_ago=4))
    mail.user_labels.add(MUTE)
    mail.modify(marked.id, add=[MUTE])
    run(c, store, mail)
    assert other.id in mail.trashed
    assert marked.id not in mail.trashed  # the email that holds the mute stays (archived)
    assert "INBOX" not in mail.messages[marked.id].labels
    later = mail.add(news(hours_ago=0.1))
    run(c, store, mail)
    assert later.id in mail.trashed
    assert store.muted_senders() == {"deals@shop.example"}  # still muted


def test_removing_the_label_unmutes(store, mail):
    c = cfg()
    marked = mail.add(news(hours_ago=5))
    mail.user_labels.add(MUTE)
    mail.modify(marked.id, add=[MUTE])
    run(c, store, mail)
    mail.modify(marked.id, remove=[MUTE])
    new = mail.add(news(hours_ago=0.1))
    run(c, store, mail)
    assert store.muted_senders() == set()
    assert "INBOX" in mail.messages[new.id].labels


def test_vip_and_self_are_never_muted(store, mail):
    c = cfg(vip_senders=["boss@work.example"])
    vip = mail.add(make_email(sender="boss@work.example", subject="Can you call me?", hours_ago=3))
    mail.user_labels.add(MUTE)
    mail.modify(vip.id, add=[MUTE])
    later = mail.add(make_email(sender="boss@work.example", subject="Following up", hours_ago=0.1))
    run(c, store, mail)
    assert "INBOX" in mail.messages[vip.id].labels and "INBOX" in mail.messages[later.id].labels


def test_dry_run_does_not_mute(store, mail):
    marked = mail.add(news(hours_ago=5))
    mail.user_labels.add(MUTE)
    mail.modify(marked.id, add=[MUTE])
    run(cfg(), store, mail, dry_run=True)
    assert "INBOX" in mail.messages[marked.id].labels
    assert store.muted_senders() == set()


def test_dashboard_helpers_mute_unmute_trash(store, mail):
    c = cfg()
    a = mail.add(news(hours_ago=3))
    b = mail.add(news(hours_ago=2))
    assert mute_sender(mail, store, c, "Deals@Shop.example") == 2
    assert MUTE in mail.messages[b.id].labels  # newest gets the label
    assert store.muted_senders() == {"deals@shop.example"}
    assert unmute_sender(mail, store, c, "deals@shop.example") == 1
    assert MUTE not in mail.messages[b.id].labels and store.muted_senders() == set()
    assert trash_sender(mail, "deals@shop.example") == 2
    assert set(mail.trashed) == {a.id, b.id}
    with pytest.raises(LookupError):
        mute_sender(mail, store, c, "nobody@x.example")


def test_unsafe_addresses_never_reach_a_search(mail):
    assert safe_address("a b@x.example") is None
    assert safe_address("x@y.example OR from:*") is None
    assert safe_address("in:inbox") is None
    assert sweep_sender(mail, cfg(), "x@y.example OR in:inbox") == 0
    assert trash_sender(mail, "(a@b.c)") == 0


def test_muted_mail_is_not_drafted(store, mail):
    from inboxish.llm import FakeLLM

    c = cfg(drafts={"enabled": True})
    mail.user_labels.add(MUTE)
    first = mail.add(make_email(sender="pushy@sales.example", subject="Quick question?", body="Can you reply?", hours_ago=5))
    mail.modify(first.id, add=[MUTE])
    mail.add(make_email(sender="pushy@sales.example", subject="Can you reply today?", body="Please reply.", hours_ago=0.1))
    Pipeline(c, store, mail, FakeLLM(), now=NOW).run_triage()
    assert mail.drafts == []


# ---------------------------------------------------------------- archive by tag
def test_archive_tags(store, mail):
    c = cfg(tags=[{"name": "Fashion", "from": ["*@*shop.example"]}], triage={"archive_tags": ["fashion"]})
    promo = mail.add(news())
    personal = mail.add(make_email(sender="friend@shop.example", subject="Are you free Saturday?", body="Let me know?"))
    run(c, store, mail)
    assert "Inboxish/Fashion" in mail.messages[promo.id].labels
    assert "INBOX" not in mail.messages[promo.id].labels
    assert "INBOX" in mail.messages[personal.id].labels  # never archive Needs me


# ---------------------------------------------------------------- suggestions
def _seed(store, sender, n, one_click=False, tags=(), unread=True):
    for k in range(n):
        e = make_email(sender=sender, subject=f"Sale {k}", hours_ago=24 * k + 1,
                       headers=ONE_CLICK if one_click else NEWSLETTER_HEADERS, labels=["INBOX", "UNREAD"] if unread else ["INBOX"])
        store.save_decision(e, Classification(Category.NEWSLETTER, 0.9, "heuristic", tags=list(tags)))
        yield e


def test_suggestions_rank_skip_and_tag(store):
    c = cfg(unsubscribe={"keep": ["@keep.example"]}, tags=[{"name": "Fashion"}])
    list(_seed(store, "big@shop.example", 10, one_click=True, tags=["Fashion"]))
    list(_seed(store, "small@shop.example", 3))
    list(_seed(store, "kept@keep.example", 12))
    list(_seed(store, "muted@shop.example", 12))
    store.add_mute_mark("x1", "muted@shop.example")
    out = unsubscribe_candidates(store, c, now=NOW)
    assert [g["sender"] for g in out] == ["big@shop.example", "small@shop.example"]
    big = out[0]
    assert big["tag"] == "Fashion" and big["one_click"] is True
    assert big["per_month"] == round(10 * 30 / 45)
    assert monthly_savings(out) == big["per_month"] + out[1]["per_month"]


def test_open_check_reorders_by_what_you_actually_read(store, mail):
    c = cfg()
    # "loved" sends more, but you read everything; "ignored" you never open.
    for e in _seed(store, "loved@news.example", 8, unread=False):
        mail.add(e)
    for e in _seed(store, "ignored@news.example", 5):
        mail.add(e)
    for mid in mail.search_ids("from:loved@news.example"):
        mail.messages[mid].labels = [x for x in mail.messages[mid].labels if x != "UNREAD"]
    out = unsubscribe_candidates(store, c, now=NOW, mail=mail)
    assert out[0]["sender"] == "ignored@news.example"
    assert out[0]["opened"] == 0 and out[0]["checked_total"] == 5
    loved = out[1]
    assert loved["opened"] == 8 and loved["checked_total"] == 8
    # Without Gmail the hint is used instead and nothing is checked.
    assert all(g["checked_total"] is None for g in unsubscribe_candidates(store, c, now=NOW))


def test_digest_shows_savings_and_mute_tip(store, mail):
    c = cfg(unsubscribe={"max_suggestions": 1})
    list(_seed(store, "big@shop.example", 10, tags=[]))
    list(_seed(store, "small@shop.example", 3))
    data = build_digest(c, store, None, NOW, mail=mail)
    assert len(data.unsubscribe) == 1 and data.unsubscribe_savings == data.unsubscribe[0]["per_month"]
    _, html, text = render_digest(c, data)
    assert f"Cut your inbox by ~{data.unsubscribe_savings} emails a month" in html
    assert "Inboxish/Mute" in html and "Inboxish/Mute" in text
    assert "#search/from%3Abig%40shop.example" in html
    assert html.index("Cut your inbox") < html.index("Everything, by sender")


# ---------------------------------------------------------------- one-click
class _Resp:
    def __init__(self, status):
        self.status = status

    def __enter__(self):
        return self

    def __exit__(self, *a):
        return False


class _Opener:
    def __init__(self, status=200, exc=None):
        self.status, self.exc, self.requests = status, exc, []

    def open(self, req, timeout):
        self.requests.append(req)
        if self.exc:
            raise self.exc
        return _Resp(self.status)


def test_one_click_posts_the_rfc_body():
    op = _Opener(200)
    assert one_click_unsubscribe("https://shop.example/u?id=1", opener=op, check_host=lambda h: True) == 200
    req = op.requests[0]
    assert req.get_method() == "POST" and req.data == b"List-Unsubscribe=One-Click"


def test_one_click_refuses_unsafe_links():
    ok = lambda h: True  # noqa: E731
    with pytest.raises(UnsubscribeError, match="https"):
        one_click_unsubscribe("http://shop.example/u", opener=_Opener(), check_host=ok)
    with pytest.raises(UnsubscribeError, match="public"):
        one_click_unsubscribe("https://192.168.1.1/u", opener=_Opener(), check_host=lambda h: False)
    with pytest.raises(UnsubscribeError, match="public"):
        one_click_unsubscribe("https://localhost/u", opener=_Opener())  # real check: loopback refused


def test_one_click_errors_and_redirects():
    ok = lambda h: True  # noqa: E731
    redirect = urllib.error.HTTPError("https://x", 302, "Found", {}, None)
    assert one_click_unsubscribe("https://x.example/u", opener=_Opener(exc=redirect), check_host=ok) == 302
    gone = urllib.error.HTTPError("https://x", 404, "Not Found", {}, None)
    with pytest.raises(UnsubscribeError, match="404"):
        one_click_unsubscribe("https://x.example/u", opener=_Opener(exc=gone), check_host=ok)
    with pytest.raises(UnsubscribeError, match="reach"):
        one_click_unsubscribe("https://x.example/u", opener=_Opener(exc=urllib.error.URLError("down")), check_host=ok)


# ---------------------------------------------------------------- dashboard
def _client(store, mail, c):
    from fastapi.testclient import TestClient

    from inboxish.web.app import create_app

    app = create_app(store, c, mail=mail)
    calls = []
    app.state.one_click = lambda url: calls.append(url) or 200
    client = TestClient(app)
    token = re.search(r'name="csrf" value="([^"]+)"', client.get("/rules").text)
    return client, token.group(1) if token else "", calls


def test_dashboard_one_click_unsubscribes_and_mutes(store, mail):
    c = cfg()
    for e in _seed(store, "big@shop.example", 4, one_click=True):
        mail.add(e)
    client, token, calls = _client(store, mail, c)
    page = client.get("/unsubscribe").text
    assert 'action="/unsubscribe/one-click"' in page and "Mute" in page and "Delete all" in page
    r = client.post("/unsubscribe/one-click", data={"csrf": token, "sender": "big@shop.example"}, follow_redirects=False)
    assert r.status_code == 303 and "Unsubscribed" in r.headers["location"]
    assert calls == ["https://news.example/unsub"]  # from the stored header, not the form
    assert store.muted_senders() == {"big@shop.example"}
    assert all("INBOX" not in m.labels for m in mail.messages.values())
    assert "big@shop.example" in client.get("/unsubscribe").text  # now under Muted senders


def test_dashboard_actions_need_csrf_and_gmail(store, mail):
    c = cfg()
    for e in _seed(store, "big@shop.example", 4):
        mail.add(e)
    client, token, _ = _client(store, mail, c)
    assert client.post("/senders/trash", data={"sender": "big@shop.example"}).status_code == 403
    r = client.post("/senders/trash", data={"csrf": token, "sender": "big@shop.example"}, follow_redirects=False)
    assert "Moved+4" in r.headers["location"] and len(mail.trashed) == 4
    r = client.post("/unsubscribe/one-click", data={"csrf": token, "sender": "big@shop.example"}, follow_redirects=False)
    assert "kind=error" in r.headers["location"]  # no one-click header on these

    ro, ro_token, _ = _client(store, None, c)
    r = ro.post("/senders/mute", data={"csrf": ro_token, "sender": "big@shop.example"}, follow_redirects=False)
    assert "kind=error" in r.headers["location"]
    assert 'action="/senders/trash"' not in ro.get("/unsubscribe").text


def test_dashboard_check_opens_button(store, mail):
    c = cfg()
    for e in _seed(store, "big@shop.example", 4):
        mail.add(e)
    client, _, _ = _client(store, mail, c)
    assert "Check what I open" in client.get("/unsubscribe").text
    checked = client.get("/unsubscribe?check=1").text
    assert "0 of 4" in checked and "Opened" in checked


# ---------------------------------------------------------------- keep / top senders
KEEP = "Inboxish/Keep"


def test_keep_hides_sender_until_recheck(store):
    from datetime import timedelta

    from inboxish.insights import kept_senders

    c = cfg(unsubscribe={"recheck_days": 180})
    list(_seed(store, "big@shop.example", 10))
    list(_seed(store, "other@shop.example", 5))
    store.add_keep_mark("k1", "big@shop.example", when=NOW - timedelta(days=10))
    assert [g["sender"] for g in unsubscribe_candidates(store, c, now=NOW)] == ["other@shop.example"]
    assert kept_senders(store, c, now=NOW)[0]["due"] is False
    # 6 months later it comes back first, marked "check again"
    store.add_keep_mark("k1", "big@shop.example", when=NOW - timedelta(days=181))
    out = unsubscribe_candidates(store, c, now=NOW)
    assert [g["sender"] for g in out] == ["big@shop.example", "other@shop.example"]
    assert out[0]["recheck"] is True and out[1]["recheck"] is False
    assert kept_senders(store, c, now=NOW)[0]["due"] is True
    # keeping it again (a newer mark) starts the clock over
    store.add_keep_mark("k2", "big@shop.example", when=NOW - timedelta(days=1))
    assert [g["sender"] for g in unsubscribe_candidates(store, c, now=NOW)] == ["other@shop.example"]


def test_keep_label_set_in_gmail_is_picked_up_by_a_run(store, mail):
    c = cfg()
    msgs = [mail.add(e) for e in _seed(store, "big@shop.example", 4)]
    mail.ensure_labels([KEEP])
    mail.modify(msgs[0].id, add=[KEEP])
    run(c, store, mail)
    assert set(store.kept_senders()) == {"big@shop.example"}
    assert unsubscribe_candidates(store, c, now=NOW) == []
    mail.modify(msgs[0].id, remove=[KEEP])
    run(c, store, mail)
    assert store.kept_senders() == {}


def test_dashboard_keep_and_undo(store, mail):
    c = cfg()
    for e in _seed(store, "big@shop.example", 4):
        mail.add(e)
    client, token, _ = _client(store, mail, c)
    assert 'action="/senders/keep"' in client.get("/unsubscribe").text
    r = client.post("/senders/keep", data={"csrf": token, "sender": "big@shop.example"}, follow_redirects=False)
    assert r.status_code == 303 and "Keeping" in r.headers["location"]
    assert sum(KEEP in m.labels for m in mail.messages.values()) == 1  # remembered in Gmail
    page = client.get("/unsubscribe").text
    assert "Kept senders" in page and 'action="/senders/unkeep"' in page
    r = client.post("/senders/unkeep", data={"csrf": token, "sender": "big@shop.example"}, follow_redirects=False)
    assert "suggested" in r.headers["location"]
    assert not any(KEEP in m.labels for m in mail.messages.values()) and store.kept_senders() == {}
    ro, ro_token, _ = _client(store, None, c)
    r = ro.post("/senders/keep", data={"csrf": ro_token, "sender": "big@shop.example"}, follow_redirects=False)
    assert "kind=error" in r.headers["location"]


def test_top_senders_ranking_and_domains(store):
    from inboxish.insights import top_senders

    c = cfg(vip_senders=["mom@family.example"])
    list(_seed(store, "a@shop.example", 6))
    list(_seed(store, "b@shop.example", 3))
    list(_seed(store, "mom@family.example", 4))
    rows = top_senders(store, c, days=90, now=NOW)
    assert [r["key"] for r in rows] == ["a@shop.example", "mom@family.example", "b@shop.example"]
    assert rows[0]["count"] == 6 and rows[0]["per_month"] == 2.0 and rows[1]["vip"] is True
    by_domain = top_senders(store, c, days=90, by="domain", now=NOW)
    assert by_domain[0]["key"] == "shop.example" and by_domain[0]["count"] == 9
    assert by_domain[0]["senders"] == ["a@shop.example", "b@shop.example"]


def test_dashboard_top_senders_page_and_back_redirect(store, mail):
    c = cfg()
    for e in _seed(store, "big@shop.example", 4):
        mail.add(e)
    client, token, _ = _client(store, mail, c)
    page = client.get("/senders?days=90&by=sender").text
    assert "Top senders" in page and "big@shop.example" in page and 'name="back" value="/senders?days=90&amp;by=sender"' in page
    assert "shop.example" in client.get("/senders?by=domain").text
    assert client.get("/senders?days=abc").status_code == 200
    r = client.post("/senders/mute", data={"csrf": token, "sender": "big@shop.example", "back": "/senders?days=90&by=sender"}, follow_redirects=False)
    assert r.headers["location"].startswith("/senders?days=90&by=sender&flash=")
    # anything else falls back to the unsubscribe page (no open redirect)
    r = client.post("/senders/unmute", data={"csrf": token, "sender": "big@shop.example", "back": "https://evil.example/"}, follow_redirects=False)
    assert r.headers["location"].startswith("/unsubscribe?")
