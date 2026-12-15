import re

from conftest import NOW, make_email

from inboxish.cleanup import mark_handled, reopen_handled
from inboxish.config import Config
from inboxish.llm import FakeLLM
from inboxish.models import Category
from inboxish.pipeline import Pipeline

CFG = {"default_tags": False, "labels": {"prefix": ""}, "vip_senders": ["boss@work.example"], "triage": {"lookback_days": 60}}


def _setup(store, mail, **extra):
    cfg = Config.model_validate({**CFG, **extra})
    a1 = mail.add(make_email(sender="boss@work.example", subject="Can you call me?", thread_id="T1", hours_ago=24 * 40))
    a2 = mail.add(make_email(sender="boss@work.example", subject="Re: Can you call me?", thread_id="T1", hours_ago=5))
    b = mail.add(make_email(sender="boss@work.example", subject="Other thing?", thread_id="T2", hours_ago=3))
    Pipeline(cfg, store, mail, FakeLLM(cfg), now=NOW).run_triage()
    return cfg, a1, a2, b


def test_mark_handled_closes_the_whole_conversation(store, mail):
    cfg, a1, a2, b = _setup(store, mail)
    assert "Historical Action" in mail.messages[a1.id].labels and "Needs me" in mail.messages[a2.id].labels
    assert mark_handled(mail, store, cfg, ["T1", "T1"]) == 1
    for m in (a1, a2):
        labels = mail.messages[m.id].labels
        assert "Handled" in labels and "INBOX" not in labels
        assert "Needs me" not in labels and "Historical Action" not in labels
        assert store.get_message(m.id).effective_category == Category.HANDLED
    assert "Needs me" in mail.messages[b.id].labels  # other conversations untouched
    assert store.learned_rules().get("sender:boss@work.example") is None  # nothing learned about the sender

    assert reopen_handled(mail, store, cfg, ["T1"]) == 1
    assert "Historical Action" in mail.messages[a1.id].labels and "Needs me" in mail.messages[a2.id].labels
    assert all("Handled" not in mail.messages[m.id].labels and "INBOX" in mail.messages[m.id].labels for m in (a1, a2))
    assert store.get_message(a1.id).effective_category == Category.HISTORICAL


def test_archive_can_be_turned_off(store, mail):
    cfg, a1, a2, _ = _setup(store, mail, handled={"archive": False})
    mark_handled(mail, store, cfg, ["T1"])
    assert "INBOX" in mail.messages[a2.id].labels and "Handled" in mail.messages[a2.id].labels


def test_handled_label_put_on_in_gmail_is_picked_up(store, mail):
    cfg, a1, a2, b = _setup(store, mail)
    mail.modify(a1.id, add=["Handled"])  # e.g. from the phone app, old mail
    mail.modify(a2.id, add=["Handled"])
    Pipeline(cfg, store, mail, FakeLLM(cfg), now=NOW).run_triage()
    for m in (a1, a2):
        assert store.get_message(m.id).effective_category == Category.HANDLED
        labels = mail.messages[m.id].labels
        assert "Needs me" not in labels and "Historical Action" not in labels and "INBOX" not in labels
    # And the dashboard's reopen is noticed by the next run too.
    reopen_handled(mail, store, cfg, ["T1"])
    Pipeline(cfg, store, mail, FakeLLM(cfg), now=NOW).run_triage()
    assert store.get_message(a2.id).effective_category == Category.NEEDS_ME


def test_actions_page(store, mail):
    from fastapi.testclient import TestClient

    from inboxish.web.app import create_app

    cfg, a1, a2, b = _setup(store, mail)
    client = TestClient(create_app(store, cfg, mail=mail))
    page = client.get("/actions").text
    token = re.search(r'name="csrf" value="([^"]+)"', page).group(1)
    assert "2 emails in this conversation" in page and "Other thing?" in page
    assert client.post("/actions/handled", data={"thread": "T1"}).status_code == 403
    r = client.post("/actions/handled", data={"csrf": token, "thread": ["T1", "T2"], "one": "T2"}, follow_redirects=False)
    assert "Marked+1" in r.headers["location"]  # a row's own button wins over ticked boxes
    assert "Handled" in mail.messages[b.id].labels and "Handled" not in mail.messages[a2.id].labels
    r = client.post("/actions/handled", data={"csrf": token, "thread": ["T1"], "view": "needs_me"}, follow_redirects=False)
    assert r.headers["location"].startswith("/actions?view=needs_me") and "Handled" in mail.messages[a2.id].labels
    handled_page = client.get("/actions?view=handled").text
    assert "Reopen" in handled_page and "Other thing?" in handled_page
    r = client.post("/actions/handled", data={"csrf": token}, follow_redirects=False)
    assert "kind=error" in r.headers["location"]

    ro = TestClient(create_app(store, cfg, mail=None))
    assert 'action="/actions/handled"' in ro.get("/actions?view=historical").text or "All clear" in ro.get("/actions?view=historical").text
