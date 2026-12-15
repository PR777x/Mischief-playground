from datetime import timedelta

from conftest import ME, NOW, make_email

from inboxish.cleanup import mark_handled
from inboxish.config import Config
from inboxish.llm import FakeLLM
from inboxish.notify import Notifier
from inboxish.pipeline import Pipeline
from inboxish.support import check_support

SITE = {"name": "The Pit Log", "addresses": ["Support@ThePitLog.example"], "faq": "Ships in 2 days.",
        "signature": "The Pit Log team", "reply_within_hours": 24}


def cfg(**extra):
    return Config.model_validate({"timezone": "America/New_York", "drafts": {"enabled": True},
                                  "notify": {"ntfy_topic": "t-123"}, "support": [SITE], **extra})


class Rec:
    def __init__(self):
        self.calls = []

    def __call__(self, url, headers, data):
        self.calls.append(headers["Title"])
        return 200


def customer(mail, hours_ago=1, body="Where is my order? Can you check?"):
    return mail.add(make_email(sender="buyer@gmail.example", subject="Order 1001", body=body,
                               to=["support@thepitlog.example"], hours_ago=hours_ago))


def test_config_lowercases_and_matches():
    c = cfg()
    assert c.support[0].addresses == ["support@thepitlog.example"]
    assert c.support_site(["SUPPORT@thepitlog.example"]).name == "The Pit Log"
    assert c.support_site([], ["the pit log"]) is None  # tags only count when set
    c2 = cfg(support=[{**SITE, "tag": "The Pit Log"}])
    assert c2.support_site([], ["the pit log"]).name == "The Pit Log"
    assert c.support_site(["x@y.example"]) is None


def test_new_support_mail_pushes_and_drafts_with_faq(store, mail):
    c = cfg()
    e = customer(mail)
    rec = Rec()
    llm = FakeLLM(c)
    Pipeline(c, store, mail, llm, now=NOW, notifier=Notifier(c, store, send=rec)).run_triage()
    assert any("New The Pit Log support email" in t for t in rec.calls)
    assert store.support_items()[0]["message_id"] == e.id
    assert llm.draft_support == ["The Pit Log"]


def test_from_address_used_for_draft(store, mail):
    c = cfg(support=[{**SITE, "from_address": "support@thepitlog.example"}])
    customer(mail)
    Pipeline(c, store, mail, FakeLLM(c), now=NOW, notifier=Notifier(c, store, send=Rec())).run_triage()
    assert mail.drafts and mail.drafts[0].from_address == "support@thepitlog.example"


def test_overdue_push_once_then_answered(store, mail):
    c = cfg()
    e = customer(mail, hours_ago=2)
    rec = Rec()
    n = Notifier(c, store, send=rec)
    Pipeline(c, store, mail, FakeLLM(c), now=NOW, notifier=n).run_triage()
    later = NOW + timedelta(hours=30)
    st = check_support(mail, store, c, n, later)
    assert st.overdue == 1 and sum("waiting" in t for t in rec.calls) == 1
    check_support(mail, store, c, n, later)
    assert sum("waiting" in t for t in rec.calls) == 1  # only once
    mail.add(make_email(sender=ME, thread_id=e.thread_id, hours_ago=-29, labels=["SENT"]))
    st = check_support(mail, store, c, n, later)
    assert st.answered == 1 and store.support_items() == []


def test_automated_mail_to_support_is_not_tracked(store, mail):
    c = cfg()
    mail.add(make_email(sender="no-reply@shopify.example", subject="New order #1002", to=["support@thepitlog.example"]))
    Pipeline(c, store, mail, FakeLLM(c), now=NOW, notifier=Notifier(c, store, send=Rec())).run_triage()
    assert store.support_items() == []


def test_handled_closes(store, mail):
    c = cfg()
    e = customer(mail)
    Pipeline(c, store, mail, FakeLLM(c), now=NOW, notifier=Notifier(c, store, send=Rec())).run_triage()
    mark_handled(mail, store, c, [e.thread_id])
    assert check_support(mail, store, c, None, NOW + timedelta(hours=1)).closed == 1
