import pytest
from conftest import ME, NEWSLETTER_HEADERS, make_email

from inboxish.classify.rules import classify_by_rules
from inboxish.config import Config, Rule
from inboxish.models import Category


def cls(email, config=None, learned=None):
    return classify_by_rules(email, config or Config(), learned or {}, ME)


def test_learned_sender_rule_wins():
    e = make_email(sender="bob@shop.example", subject="Your order has shipped")
    c = cls(e, learned={"sender:bob@shop.example": Category.JUNK})
    assert c.category == Category.JUNK and c.source == "learned" and c.confidence > 0.9


def test_learned_domain_rule():
    e = make_email(sender="anyone@corp.example")
    c = cls(e, learned={"domain:corp.example": Category.NEEDS_ME})
    assert c.category == Category.NEEDS_ME and c.source == "learned"


def test_config_rule_beats_heuristics():
    cfg = Config.model_validate({"rules": [{"name": "gh", "from": "*@github.com", "category": "fyi"}]})
    e = make_email(sender="notifications@github.com", subject="50% off sale", headers=NEWSLETTER_HEADERS)
    c = cls(e, cfg)
    assert c.category == Category.FYI and c.source == "rule:gh"


def test_rule_requires_all_conditions():
    r = Rule.model_validate({"from": "*@a.example", "subject_contains": "invoice", "category": "receipt"})
    assert r.matches("x@a.example", "Your INVOICE", [], "")
    assert not r.matches("x@a.example", "hello", [], "")
    assert not r.matches("x@b.example", "invoice", [], "")


def test_rule_with_no_conditions_never_matches():
    assert not Rule.model_validate({"category": "junk"}).matches("x@y", "s", [], "b")


def test_rule_to_glob():
    r = Rule.model_validate({"to": "finance@*", "category": "needs_me"})
    assert r.matches("x@y", "s", ["finance@me.example"], "")


def test_vip_is_needs_me_with_question_detection():
    cfg = Config.model_validate({"vip_senders": ["*@family.example"]})
    c = cls(make_email(sender="mom@family.example", subject="Sunday", body="Are you free for lunch?"), cfg)
    assert c.category == Category.NEEDS_ME and c.needs_reply and c.source == "rule:vip"


@pytest.mark.parametrize(
    "kwargs,expected,source",
    [
        (dict(sender="no-reply@accounts.example", subject="Security alert: new sign-in"), Category.FYI, "heuristic:security"),
        (dict(sender="calendar@x.example", subject="Invitation: Sync @ Thu 3pm"), Category.FYI, "heuristic:calendar"),
        (dict(sender="orders@shop.example", subject="Your order has shipped", headers={"auto-submitted": "auto-generated"}), Category.RECEIPT, "heuristic:receipt"),
        (dict(sender="billing@saas.example", subject="Receipt for your payment"), Category.RECEIPT, "heuristic:receipt"),
        (dict(sender="deals@store.example", subject="Flash sale: 40% off everything", headers=NEWSLETTER_HEADERS), Category.JUNK, "heuristic:promo"),
        (dict(sender="writer@blog.substack.com", subject="Thoughts on tools", headers=NEWSLETTER_HEADERS), Category.NEWSLETTER, "heuristic:newsletter"),
        (dict(sender="hi@app.example", subject="What's new", headers={"list-unsubscribe": "<https://app.example/u>"}), Category.NEWSLETTER, "heuristic:bulk"),
        (dict(sender="noreply@service.example", subject="Status update"), Category.FYI, "heuristic:automated"),
    ],
)
def test_heuristics(kwargs, expected, source):
    c = cls(make_email(**kwargs))
    assert (c.category, c.source) == (expected, source)


def test_personal_question_is_needs_me_but_unsure():
    c = cls(make_email(sender="pat@friend.example", subject="Quick q", body="Could you send me the doc?"))
    assert c.category == Category.NEEDS_ME and c.needs_reply and c.confidence < 0.9


def test_personal_no_question_is_fyi():
    c = cls(make_email(sender="pat@friend.example", subject="Photos", body="Here are the photos from the trip."))
    assert c.category == Category.FYI


def test_cc_only_unknown_is_fallback():
    c = cls(make_email(sender="pat@friend.example", to=["team@corp.example"], body="ok"))
    assert c.source == "fallback" and c.confidence < 0.5


def test_category_parse_aliases():
    assert Category.parse("Needs-Me") == Category.NEEDS_ME
    assert Category.parse("promotions") == Category.JUNK
    assert Category.parse("Receipts") == Category.RECEIPT
    with pytest.raises(ValueError):
        Category.parse("nonsense")


def test_config_refuses_archiving_needs_me():
    with pytest.raises(Exception):
        Config.model_validate({"triage": {"archive": {"needs_me": True}}})


def test_config_labels_roundtrip():
    cfg = Config()
    for c in Category:
        assert cfg.category_for_label(cfg.label_for(c)) == c
    assert cfg.label_for(Category.NEEDS_ME) == "Inboxish/Needs me"
    assert cfg.category_for_label("Other") is None
