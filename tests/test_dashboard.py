"""Tests for the local web dashboard and insights.unsubscribe_candidates."""

from __future__ import annotations

import re
from datetime import datetime, timedelta, timezone

import pytest
import yaml

pytest.importorskip("fastapi")
from fastapi.testclient import TestClient  # noqa: E402

from inboxish.config import Config  # noqa: E402
from inboxish.insights import (  # noqa: E402
    parse_list_unsubscribe,
    unsubscribe_candidates,
)
from inboxish.models import Category, Classification, Email, RunStats  # noqa: E402
from inboxish.providers.fake import FakeMailProvider  # noqa: E402
from inboxish.store import Store  # noqa: E402
from inboxish.web.app import (  # noqa: E402
    READ_ONLY_BANNER,
    _is_loopback,
    create_app,
    daily_chart,
    normalize_rule_key,
    serve,
)

NOW = datetime.now(timezone.utc)
PAGES = ["/", "/messages", "/drafts", "/rules", "/unsubscribe", "/runs"]


def make_email(
    i: int,
    sender: str,
    subject: str,
    days_ago: float = 0.5,
    unread: bool = True,
    unsub: str = "",
    name: str = "",
) -> Email:
    labels = ["INBOX"] + (["UNREAD"] if unread else [])
    headers = {"list-unsubscribe": unsub} if unsub else {}
    return Email(
        id=f"m{i}",
        thread_id=f"t{i}",
        sender=sender,
        sender_name=name,
        subject=subject,
        date=NOW - timedelta(days=days_ago),
        labels=labels,
        headers=headers,
    )


def save(store: Store, email: Email, cat: Category, **kw) -> None:
    store.save_decision(
        email,
        Classification(category=cat, confidence=kw.pop("confidence", 0.9), source=kw.pop("source", "llm"), summary=kw.pop("summary", "")),
        **kw,
    )


def config(**overrides) -> Config:
    data = {"timezone": "Europe/Amsterdam", "unsubscribe": {"min_messages": 3, "window_days": 45}}
    data.update(overrides)
    return Config.model_validate(data)


@pytest.fixture
def seeded() -> Store:
    store = Store(":memory:")
    save(store, make_email(1, "boss@work.example", "Q3 plan - need your input", 0.2, name="Pat Boss"), Category.NEEDS_ME, summary="Asks for feedback by Friday.")
    save(store, make_email(2, "news@letters.example", "Weekly digest #12", 1, unsub="<https://letters.example/u?id=1>, <mailto:unsub@letters.example>"), Category.NEWSLETTER)
    save(store, make_email(3, "news@letters.example", "Weekly digest #13", 3, unsub="<https://letters.example/u?id=1>"), Category.NEWSLETTER)
    save(store, make_email(4, "news@letters.example", "Weekly digest #14", 5, unread=False), Category.NEWSLETTER)
    save(store, make_email(5, "orders@shop.example", "Your receipt", 2), Category.RECEIPT, source="heuristic:receipt")
    save(store, make_email(6, "team@app.example", "New login from Chrome", 4), Category.FYI, source="rule:security")
    save(store, make_email(7, "deals@spam.example", "50% off everything", 6), Category.JUNK, archived=True)
    store.mark_drafted("m1", "draft-1", "claude-opus-5-5")
    rid = store.start_run("triage")
    store.finish_run(rid, RunStats(processed=7, archived=1, drafted=1, llm_calls=2, cost_usd=0.0123, errors=1))
    store.upsert_rule("domain:letters.example", Category.NEWSLETTER, "feedback")
    return store


def csrf_of(client: TestClient, path: str = "/messages") -> str:
    html = client.get(path).text
    m = re.search(r'name="csrf" value="([^"]+)"', html)
    assert m, "no csrf token in page"
    return m.group(1)


# ---------------------------------------------------------------------------
# pages
# ---------------------------------------------------------------------------
@pytest.mark.parametrize("path", PAGES)
def test_pages_render_with_data(seeded: Store, path: str) -> None:
    client = TestClient(create_app(seeded, config(), FakeMailProvider()))
    r = client.get(path)
    assert r.status_code == 200, r.text
    assert "<nav" in r.text
    assert READ_ONLY_BANNER not in r.text


@pytest.mark.parametrize("path", PAGES)
def test_pages_render_with_empty_store(path: str) -> None:
    client = TestClient(create_app(Store(":memory:"), Config(), None))
    r = client.get(path)
    assert r.status_code == 200, r.text


def test_healthz() -> None:
    client = TestClient(create_app(Store(":memory:"), Config()))
    assert client.get("/healthz").json() == {"ok": True}


def test_static_css_served() -> None:
    client = TestClient(create_app(Store(":memory:"), Config()))
    r = client.get("/static/style.css")
    assert r.status_code == 200
    assert "prefers-color-scheme" in r.text


def test_overview_content(seeded: Store) -> None:
    html = TestClient(create_app(seeded, config(), FakeMailProvider())).get("/").text
    for cat in Category:
        assert cat.title in html
    assert "<svg" in html and 'class="seg cat-newsletter"' in html
    assert "$0.01" in html  # spend
    assert "Finished with 1 error" in html
    assert "Auto-archive" in html


def test_demo_pill() -> None:
    html = TestClient(create_app(Store(":memory:"), Config(), demo=True)).get("/").text
    assert "Demo data" in html
    html = TestClient(create_app(Store(":memory:"), Config(), demo=False)).get("/").text
    assert "Demo data" not in html


def test_messages_filter_search_and_pagination(seeded: Store) -> None:
    client = TestClient(create_app(seeded, config(), FakeMailProvider()))
    html = client.get("/messages?category=newsletter").text
    assert "Weekly digest #12" in html and "Q3 plan" not in html
    html = client.get("/messages?q=receipt").text
    assert "Your receipt" in html and "Weekly digest" not in html
    html = client.get("/messages").text
    assert "https://mail.google.com/mail/u/0/#all/t1" in html
    assert 'rel="noopener noreferrer"' in html
    assert "heuristic:receipt" in html and "rule:security" in html

    big = Store(":memory:")
    for i in range(60):
        save(big, make_email(i, f"s{i}@x.example", f"Subject {i:02d}", days_ago=i / 10), Category.FYI)
    client = TestClient(create_app(big, config()))
    page1 = client.get("/messages").text
    assert "Subject 00" in page1 and "Subject 59" not in page1 and "offset=50" in page1
    page2 = client.get("/messages?offset=50").text
    assert "Subject 59" in page2 and "Subject 00" not in page2


def test_store_messages_offset_backward_compatible(seeded: Store) -> None:
    all_ = seeded.messages()
    assert [m.id for m in seeded.messages(limit=2, offset=1)] == [m.id for m in all_[1:3]]


def test_dates_shown_in_configured_timezone() -> None:
    store = Store(":memory:")
    when = datetime(2024, 3, 5, 23, 30, tzinfo=timezone.utc)  # 00:30 on 6 Mar in Amsterdam
    e = make_email(1, "a@b.example", "tz test")
    e.date = when
    save(store, e, Category.FYI)
    html = TestClient(create_app(store, config())).get("/messages").text
    assert "6 Mar 2024, 00:30" in html


# ---------------------------------------------------------------------------
# corrections
# ---------------------------------------------------------------------------
def _fake_with_labels(cfg: Config) -> FakeMailProvider:
    fake = FakeMailProvider()
    fake.ensure_labels(cfg.all_labels)
    return fake


def test_correction_relabels_gmail_and_learns(seeded: Store) -> None:
    cfg = config()
    fake = _fake_with_labels(cfg)
    e = make_email(6, "team@app.example", "New login from Chrome", 4)
    e.labels.append(cfg.label_for(Category.FYI))
    fake.add(e)
    client = TestClient(create_app(seeded, cfg, fake))
    token = csrf_of(client)
    r = client.post(
        "/messages/m6/correct",
        data={"csrf": token, "category": "newsletter", "back": "category=fyi&q=login"},
        follow_redirects=False,
    )
    assert r.status_code == 303
    loc = r.headers["location"]
    assert loc.startswith("/messages?") and "category=fyi" in loc and "q=login" in loc and "flash=" in loc
    labels = fake.messages["m6"].labels
    assert cfg.label_for(Category.NEWSLETTER) in labels
    assert cfg.label_for(Category.FYI) not in labels
    assert seeded.get_message("m6").corrected_to == Category.NEWSLETTER
    corr = seeded.corrections()
    assert corr and corr[0]["source"] == "dashboard" and corr[0]["to_category"] == "newsletter"
    assert seeded.learned_rules()["sender:team@app.example"] == Category.NEWSLETTER
    html = client.get(loc).text
    assert "Saved — future mail from team@app.example will go to Newsletter" in html


def test_correction_of_archived_message_moves_it_back_to_inbox(seeded: Store) -> None:
    cfg = config()
    fake = _fake_with_labels(cfg)
    e = make_email(7, "deals@spam.example", "50% off everything", 6)
    e.labels = [cfg.label_for(Category.JUNK)]  # archived: no INBOX
    fake.messages["m7"] = e
    client = TestClient(create_app(seeded, cfg, fake))
    r = client.post("/messages/m7/correct", data={"csrf": csrf_of(client), "category": "needs_me"}, follow_redirects=False)
    assert r.status_code == 303
    assert "INBOX" in fake.messages["m7"].labels
    assert cfg.label_for(Category.NEEDS_ME) in fake.messages["m7"].labels


def test_correction_gmail_error_is_friendly(seeded: Store) -> None:
    class Broken(FakeMailProvider):
        def modify(self, msg_id, add=None, remove=None):
            raise RuntimeError("HttpError 503 backend unavailable")

    client = TestClient(create_app(seeded, config(), Broken()))
    r = client.post("/messages/m6/correct", data={"csrf": csrf_of(client), "category": "junk"})
    assert r.status_code == 200
    assert "Couldn&#39;t update Gmail" in r.text or "Couldn't update Gmail" in r.text
    assert seeded.get_message("m6").corrected_to is None  # nothing half-done


def test_read_only_mode_banner_and_local_correction(seeded: Store) -> None:
    client = TestClient(create_app(seeded, config(), mail=None))
    html = client.get("/").text
    assert "Read-only copy: corrections are saved locally but won&#39;t reach Gmail" in html
    r = client.post("/messages/m6/correct", data={"csrf": csrf_of(client), "category": "junk"})
    assert r.status_code == 200
    assert seeded.get_message("m6").corrected_to == Category.JUNK
    assert "Gmail wasn&#39;t changed" in r.text


def test_correction_unknown_message_and_same_category(seeded: Store) -> None:
    client = TestClient(create_app(seeded, config(), FakeMailProvider()))
    token = csrf_of(client)
    r = client.post("/messages/nope/correct", data={"csrf": token, "category": "junk"})
    assert r.status_code == 200 and "isn&#39;t in the local database" in r.text
    r = client.post("/messages/m6/correct", data={"csrf": token, "category": "fyi"})
    assert "nothing changed" in r.text
    assert seeded.corrections() == []


# ---------------------------------------------------------------------------
# CSRF / host checks
# ---------------------------------------------------------------------------
@pytest.mark.parametrize(
    "path,data",
    [
        ("/messages/m6/correct", {"category": "junk"}),
        ("/rules/add", {"pattern": "x@y.example", "category": "junk"}),
        ("/rules/delete", {"key": "domain:letters.example"}),
    ],
)
def test_csrf_rejected(seeded: Store, path: str, data: dict) -> None:
    client = TestClient(create_app(seeded, config(), FakeMailProvider()))
    assert client.post(path, data=data).status_code == 403
    assert client.post(path, data={**data, "csrf": "wrong"}).status_code == 403
    assert seeded.get_message("m6").corrected_to is None
    assert "domain:letters.example" in seeded.learned_rules()
    assert "sender:x@y.example" not in seeded.learned_rules()


def test_csrf_token_differs_per_app() -> None:
    a = TestClient(create_app(Store(":memory:"), Config()))
    b = TestClient(create_app(Store(":memory:"), Config()))
    assert csrf_of(a, "/rules") != csrf_of(b, "/rules")


def test_foreign_host_header_rejected() -> None:
    client = TestClient(create_app(Store(":memory:"), Config()))
    assert client.get("/", headers={"host": "evil.example"}).status_code == 400
    assert client.get("/", headers={"host": "127.0.0.1:8765"}).status_code == 200


# ---------------------------------------------------------------------------
# rules
# ---------------------------------------------------------------------------
@pytest.mark.parametrize(
    "text,key",
    [
        ("Jane@Example.com", "sender:jane@example.com"),
        ("@example.com", "domain:example.com"),
        ("*@example.com", "domain:example.com"),
        ("example.com", "domain:example.com"),
        (" sub.example.co.uk ", "domain:sub.example.co.uk"),
        ("domain:example.com", "domain:example.com"),
        ("sender:a@b.example", "sender:a@b.example"),
        ("not a domain", None),
        ("", None),
        ("@", None),
        ("<script>@x.com", None),
    ],
)
def test_normalize_rule_key(text: str, key: str | None) -> None:
    assert normalize_rule_key(text) == key


def test_rule_add_and_delete(seeded: Store) -> None:
    client = TestClient(create_app(seeded, config(), FakeMailProvider()))
    token = csrf_of(client, "/rules")
    r = client.post("/rules/add", data={"csrf": token, "pattern": "@Shop.example", "category": "receipt"})
    assert r.status_code == 200
    assert seeded.learned_rules()["domain:shop.example"] == Category.RECEIPT
    assert "Rule added" in r.text
    client.post("/rules/add", data={"csrf": token, "pattern": "jane@friends.example", "category": "needs_me"})
    assert seeded.learned_rules()["sender:jane@friends.example"] == Category.NEEDS_ME
    detail = {r["key"]: r for r in seeded.learned_rules_detail()}
    assert detail["sender:jane@friends.example"]["source"] == "manual"

    r = client.post("/rules/add", data={"csrf": token, "pattern": "nonsense", "category": "junk"})
    assert "Enter a sender address" in r.text

    r = client.post("/rules/delete", data={"csrf": token, "key": "domain:shop.example"}, follow_redirects=False)
    assert r.status_code == 303
    assert "domain:shop.example" not in seeded.learned_rules()


def test_rules_page_shows_config_rules_and_vips(seeded: Store) -> None:
    cfg = config(
        rules=[{"name": "github", "from": "*@github.com", "category": "fyi"}],
        vip_senders=["boss@work.example"],
    )
    html = TestClient(create_app(seeded, cfg)).get("/rules").text
    assert "*@github.com" in html and "boss@work.example" in html and "letters.example" in html


def test_export_yaml(seeded: Store) -> None:
    seeded.upsert_rule("sender:jane@friends.example", Category.NEEDS_ME)
    client = TestClient(create_app(seeded, config()))
    r = client.get("/rules/export.yaml")
    assert r.status_code == 200
    data = yaml.safe_load(r.text)
    assert {"from": "*@letters.example", "category": "newsletter"} in data["rules"]
    assert {"from": "jane@friends.example", "category": "needs_me"} in data["rules"]
    # the snippet is valid config
    cfg = Config.model_validate({"rules": data["rules"]})
    assert cfg.rules[0].from_
    empty = yaml.safe_load(TestClient(create_app(Store(":memory:"), Config())).get("/rules/export.yaml").text)
    assert empty == {"rules": []}


# ---------------------------------------------------------------------------
# unsubscribe insights
# ---------------------------------------------------------------------------
def test_parse_list_unsubscribe() -> None:
    assert parse_list_unsubscribe("<https://a.example/u>, <mailto:u@a.example>") == (
        "https://a.example/u",
        "mailto:u@a.example",
    )
    assert parse_list_unsubscribe("<mailto:u@a.example?subject=unsub>") == ("", "mailto:u@a.example?subject=unsub")
    assert parse_list_unsubscribe("<javascript:alert(1)>") == ("", "")
    assert parse_list_unsubscribe("") == ("", "")
    assert parse_list_unsubscribe("https://bare.example/u") == ("https://bare.example/u", "")


def test_unsubscribe_candidates() -> None:
    store = Store(":memory:")
    cfg = config(unsubscribe={"min_messages": 3, "window_days": 30})
    i = 0

    def add(sender, cat, days_ago, unread=True, unsub="", name=""):
        nonlocal i
        i += 1
        save(store, make_email(i, sender, f"msg {i}", days_ago, unread=unread, unsub=unsub, name=name), cat)

    for d in (1, 2, 3, 4):
        add("big@news.example", Category.NEWSLETTER, d, unread=d != 2, unsub="<https://news.example/u>, <mailto:u@news.example>", name="Big News")
    for d in (1, 5, 9):
        add("promo@deals.example", Category.JUNK, d, unsub="<mailto:stop@deals.example>")
    for d in (1, 2):
        add("small@news.example", Category.NEWSLETTER, d)  # below min_messages
    for d in (1, 2, 3):
        add("boss@work.example", Category.NEEDS_ME, d)  # wrong category
    for d in (40, 41, 42):
        add("old@news.example", Category.NEWSLETTER, d)  # outside window
    # A correction moves a message into newsletter -> counted for that sender.
    for d in (1, 2):
        add("blog@corp.example", Category.NEWSLETTER, d)
    add("blog@corp.example", Category.FYI, 3)
    store.record_correction(f"m{i}", Category.NEWSLETTER, source="dashboard")

    out = unsubscribe_candidates(store, cfg, now=NOW)
    senders = [c["sender"] for c in out]
    assert senders[0] == "big@news.example"
    assert set(senders) == {"big@news.example", "promo@deals.example", "blog@corp.example"}
    big = out[0]
    assert big["count"] == 4 and big["unread_count"] == 3
    assert big["sender_name"] == "Big News"
    assert big["unsubscribe_url"] == "https://news.example/u"
    assert big["unsubscribe_mailto"] == "mailto:u@news.example"
    assert big["last_date"] == max(m.date for m in store.messages(sender="big@news.example"))
    promo = next(c for c in out if c["sender"] == "promo@deals.example")
    assert promo["unsubscribe_url"] == "" and promo["unsubscribe_mailto"] == "mailto:stop@deals.example"
    assert set(big) == {
        "sender", "sender_name", "count", "unread_count", "unsubscribe_url", "unsubscribe_mailto", "last_date",
        "per_month", "opened", "checked_total", "tag", "one_click", "score", "kept_at", "recheck",
    }
    assert big["per_month"] == 4 and big["opened"] is None and big["checked_total"] is None


def test_unsubscribe_page_links(seeded: Store) -> None:
    html = TestClient(create_app(seeded, config())).get("/unsubscribe").text
    assert 'href="https://letters.example/u?id=1"' in html
    assert "Arrived unread" in html


# ---------------------------------------------------------------------------
# escaping, chart, serve
# ---------------------------------------------------------------------------
def test_html_escaping_of_malicious_content() -> None:
    store = Store(":memory:")
    evil = "<script>alert(1)</script>"
    e = make_email(1, "x@evil.example", evil, name='"><img src=x onerror=alert(2)>', unsub="<javascript:alert(3)>")
    for k in range(3):
        e2 = make_email(10 + k, "x@evil.example", evil, name='"><img src=x onerror=alert(2)>', unsub="<javascript:alert(3)>")
        save(store, e2, Category.NEWSLETTER, summary=evil)
    save(store, e, Category.NEWSLETTER, summary=evil)
    store.upsert_rule("sender:x@evil.example", Category.JUNK)
    client = TestClient(create_app(store, config(), demo=True))
    for path in PAGES + ["/messages?q=" + evil, "/?flash=" + evil]:
        html = client.get(path).text
        assert "<script>" not in html, path
        assert "<img src=x" not in html, path
        assert "javascript:" not in html, path
    assert "&lt;script&gt;alert(1)&lt;/script&gt;" in client.get("/messages").text


def test_daily_chart_buckets(seeded: Store) -> None:
    chart = daily_chart(seeded, config(), now=NOW)
    assert len(chart["bars"]) == 14
    assert chart["grand_total"] == 7
    assert chart["bars"][-1]["label"] == "Today"
    assert sum(chart["totals"].values()) == 7
    for b in chart["bars"]:
        for s in b["segs"]:
            assert s["y"] >= 0 and s["y"] + s["h"] <= chart["baseline"] + 0.01


def test_serve_refuses_non_loopback(monkeypatch) -> None:
    assert _is_loopback("127.0.0.1") and _is_loopback("localhost") and _is_loopback("::1")
    assert not _is_loopback("0.0.0.0") and not _is_loopback("192.168.1.5")
    with pytest.raises(ValueError):
        serve(Store(":memory:"), Config(), host="0.0.0.0")

    calls = {}
    import uvicorn

    monkeypatch.setattr(uvicorn, "run", lambda app, host, port, **kw: calls.update(host=host, port=port))
    serve(Store(":memory:"), Config(), host="0.0.0.0", port=9999, allow_remote=True)
    assert calls == {"host": "0.0.0.0", "port": 9999}
    serve(Store(":memory:"), Config())
    assert calls == {"host": "127.0.0.1", "port": 8765}


def test_messages_tag_pills_and_filter() -> None:
    store = Store(":memory:")
    store.save_decision(make_email(1, "orders@tix.example", "Your tickets", 1),
                        Classification(Category.RECEIPT, 0.9, "heuristic:receipt", tags=["Tickets & Events", "Purchases"]))
    store.save_decision(make_email(2, "a@b.example", "Lunch?", 2), Classification(Category.NEEDS_ME, 0.9, "llm"))
    client = TestClient(create_app(store, config()))
    html = client.get("/messages").text
    assert "Tickets &amp; Events" in html and "tag=Tickets+%26+Events" in html
    html = client.get("/messages?tag=tickets+%26+events").text
    assert "Your tickets" in html and "Lunch?" not in html
    html = client.get("/messages?tag=%3Cscript%3E").text  # unknown tag: empty, escaped
    assert "<script>" not in html and "Nothing matches" in html
