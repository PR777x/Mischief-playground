import sqlite3

import pytest
from conftest import ME, NEWSLETTER_HEADERS, NOW, make_email
from pydantic import ValidationError

from inboxish.config import Config
from inboxish.llm import FakeLLM
from inboxish.models import Category, Classification
from inboxish.pipeline import Pipeline
from inboxish.store import Store

AUTO = {"auto-submitted": "auto-generated"}


def run(cfg, store, mail, llm=None):
    return Pipeline(cfg, store, mail, llm, now=NOW).run_triage()


def labels(mail, mid):
    return mail.messages[mid].labels


def test_default_tags_and_labels_exist(config):
    names = [t.name for t in config.active_tags]
    assert {"Purchases", "Deliveries", "Tickets & Events", "Travel", "Bills & Payments", "Account Security"} <= set(names)
    assert "Inboxish/Tickets & Events" in config.all_labels
    assert "Inboxish/Needs me" in config.all_labels  # categories are still there


def test_ticket_purchase_gets_category_and_tag(config, store, mail):
    t = mail.add(make_email(sender="orders@ticketmaster.com", subject="Your tickets for The Owls", body="Order confirmed.", headers=AUTO))
    run(config, store, mail)
    got = labels(mail, t.id)
    assert "Inboxish/Tickets & Events" in got
    assert sum(1 for label in got if label in config.category_labels) == 1  # still exactly one category
    assert store.get_message(t.id).tags == ["Tickets & Events"]


def test_shipping_mail_gets_purchases_and_deliveries(config, store, mail):
    e = mail.add(make_email(sender="orders@shop.example", subject="Your order has shipped",
                            body="Shipped via UPS 1Z999AA10123456784", headers=AUTO))
    run(config, store, mail)
    assert {"Inboxish/Purchases", "Inboxish/Deliveries"} <= set(labels(mail, e.id))


def test_package_found_in_body_adds_deliveries(config, store, mail):
    e = mail.add(make_email(sender="notify@parcel.example", subject="An update from us",
                            body="USPS tracking 9400111899223817264512 is out for delivery.", headers=AUTO))
    run(config, store, mail)
    assert "Inboxish/Deliveries" in labels(mail, e.id)


def test_marketing_does_not_get_builtin_tags(config, store, mail):
    ad = mail.add(make_email(sender="deals@ticketmaster.com", subject="Concert tickets on sale now - 20% off", headers=NEWSLETTER_HEADERS))
    run(config, store, mail)
    assert not any(label.startswith("Inboxish/Tickets") for label in labels(mail, ad.id))


def test_needs_me_flag_unchanged_by_tags(config, store, mail):
    e = mail.add(make_email(sender="pal@friend.example", subject="Concert tickets?", to=[ME],
                            body="I got us concert tickets for Saturday, can you confirm by Friday?"))
    run(config, store, mail, FakeLLM(config))
    got = labels(mail, e.id)
    assert "Inboxish/Needs me" in got and "Inboxish/Tickets & Events" in got


def test_custom_tag_from_config(store, mail):
    cfg = Config.model_validate({"tags": [{"name": "Home Projects", "description": "contractors", "from": ["*@roofpros.example"],
                                           "subject_contains": "estimate"}]})
    a = mail.add(make_email(sender="bob@roofpros.example", subject="Re: shingles", to=[ME]))
    b = mail.add(make_email(sender="sam@plumb.example", subject="Your estimate", to=[ME]))
    run(cfg, store, mail)
    assert "Inboxish/Home Projects" in labels(mail, a.id)
    assert "Inboxish/Home Projects" in labels(mail, b.id)


def test_custom_tag_replaces_same_named_default_and_defaults_can_be_off():
    cfg = Config.model_validate({"tags": [{"name": "travel", "subject_contains": "trip"}]})
    travel = [t for t in cfg.active_tags if t.name.lower() == "travel"]
    assert len(travel) == 1 and travel[0].subject_contains == ["trip"]
    assert Config.model_validate({"default_tags": False}).active_tags == []


@pytest.mark.parametrize("bad", [{"name": "FYI"}, {"name": "a/b"}, {"name": " "}, {"name": "x" * 41}])
def test_bad_tag_names_rejected(bad):
    with pytest.raises(ValidationError):
        Config.model_validate({"tags": [bad]})


def test_duplicate_tag_rejected():
    with pytest.raises(ValidationError):
        Config.model_validate({"tags": [{"name": "Kids"}, {"name": "kids"}]})


class _TaggingLLM(FakeLLM):
    def classify(self, emails, hints, today):
        out = super().classify(emails, hints, today)
        for c in out.values():
            c.tags = ["home projects", "Made Up Tag"]
        return out


def test_llm_tags_are_matched_to_config_and_unknown_dropped(store, mail):
    cfg = Config.model_validate({"tags": [{"name": "Home Projects", "description": "contractor work on the house"}]})
    e = mail.add(make_email(sender="joe@gutters.example", subject="quick question", body="Can you send photos of the gutter?", to=[ME]))
    run(cfg, store, mail, _TaggingLLM(cfg))
    got = labels(mail, e.id)
    assert "Inboxish/Home Projects" in got
    assert not any("Made Up" in label for label in got)


def test_dry_run_adds_no_tag_labels(config, store, mail):
    t = mail.add(make_email(sender="orders@ticketmaster.com", subject="Your tickets", headers=AUTO))
    Pipeline(config, store, mail, None, dry_run=True, now=NOW).run_triage()
    assert "Inboxish/Tickets & Events" not in labels(mail, t.id)


def test_tag_filter_and_counts(config, store, mail):
    mail.add(make_email(sender="orders@ticketmaster.com", subject="Your tickets", headers=AUTO))
    mail.add(make_email(sender="a@b.example", subject="hello", to=[ME]))
    run(config, store, mail)
    assert len(store.messages(tag="tickets & events")) == 1
    assert store.tag_counts(NOW.replace(year=2000)) == {"Tickets & Events": 1}


def test_old_state_file_is_migrated(tmp_path):
    db = tmp_path / "old.db"
    con = sqlite3.connect(db)
    con.execute("CREATE TABLE messages (id TEXT PRIMARY KEY, thread_id TEXT NOT NULL, sender TEXT NOT NULL, sender_name TEXT DEFAULT '',"
                " subject TEXT DEFAULT '', date TEXT NOT NULL, category TEXT NOT NULL, confidence REAL NOT NULL, source TEXT NOT NULL,"
                " reason TEXT DEFAULT '', needs_reply INTEGER DEFAULT 0, summary TEXT DEFAULT '', deadlines_json TEXT DEFAULT '[]',"
                " package_json TEXT DEFAULT '', list_unsubscribe TEXT DEFAULT '', unread_at_classify INTEGER DEFAULT 1,"
                " archived INTEGER DEFAULT 0, drafted INTEGER DEFAULT 0, corrected_to TEXT DEFAULT NULL, processed_at TEXT NOT NULL)")
    con.execute("INSERT INTO messages(id,thread_id,sender,date,category,confidence,source,processed_at)"
                " VALUES('m1','t1','a@b.example','2026-12-01T00:00:00+00:00','fyi',0.5,'fallback','2026-12-01T00:00:00+00:00')")
    con.commit()
    con.close()
    s = Store(db)
    assert s.get_message("m1").tags == []
    e = make_email(msg_id="m2")
    s.save_decision(e, Classification(Category.RECEIPT, 0.9, "x", tags=["Purchases"]))
    assert s.get_message("m2").tags == ["Purchases"]
    s.close()


def site_config(**extra):
    return Config.model_validate(
        {
            "timezone": "America/New_York",
            "rules": [
                {"name": "Shop A support", "to": "support@shopa.example", "category": "needs_me"},
                {"name": "Shop B support", "to": "support@shopb.example", "category": "needs_me"},
            ],
            "tags": [
                {"name": "Shop A", "to": ["support@shopa.example"]},
                {"name": "Shop B", "to": "support@shopb.example"},
            ],
            **extra,
        }
    )


def test_site_support_mail_is_needs_me_and_tagged_by_site(store, mail):
    cfg = site_config()
    a = mail.add(make_email(sender="customer@gmail.example", subject="Where is my order?", to=["Support@ShopA.example"]))
    b = mail.add(make_email(sender="buyer@yahoo.example", subject="Sizing", to=["support@shopb.example"], headers=NEWSLETTER_HEADERS))
    other = mail.add(make_email(sender="friend@x.example", subject="hi", to=[ME]))
    run(cfg, store, mail)
    assert "Inboxish/Needs me" in labels(mail, a.id) and "Inboxish/Shop A" in labels(mail, a.id)
    assert "Inboxish/Shop B" not in labels(mail, a.id)
    # your rule wins even over newsletter-looking headers
    assert "Inboxish/Needs me" in labels(mail, b.id) and "Inboxish/Shop B" in labels(mail, b.id)
    assert not any(lbl in labels(mail, other.id) for lbl in ("Inboxish/Shop A", "Inboxish/Shop B"))


def test_site_mail_forwarded_to_you_matches_delivery_headers(store, mail):
    cfg = site_config()
    # Bcc'd or forwarded: the site address is only in the delivery headers.
    e = mail.add(make_email(sender="c@gmail.example", subject="Refund", to=[ME], headers={"x-forwarded-to": "support@shopa.example"}))
    f = mail.add(make_email(sender="c2@gmail.example", subject="Q", to=["undisclosed-recipients:;"], headers={"delivered-to": "Support@ShopB.example"}))
    run(cfg, store, mail)
    assert {"Inboxish/Needs me", "Inboxish/Shop A"} <= set(labels(mail, e.id))
    assert {"Inboxish/Needs me", "Inboxish/Shop B"} <= set(labels(mail, f.id))


def test_tag_to_matches_cc_and_globs():
    cfg = Config.model_validate({"tags": [{"name": "Shop", "to": "*@shopa.example"}]})
    tag = cfg.tag_named("Shop")
    assert tag.matches("x@y.example", "s", "b", ["me@me.example", "orders@shopa.example"])
    assert not tag.matches("x@y.example", "s", "b", ["me@me.example"])
    assert not tag.matches("x@y.example", "s", "b")
