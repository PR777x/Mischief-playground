from datetime import datetime, timezone

import pytest
from conftest import make_email

from inboxish.cleanup import weekly_archive
from inboxish.config import Config
from inboxish.schedule import mark_weekly_archive_done, weekly_archive_due

CFG = {
    "timezone": "America/New_York",
    "default_tags": False,
    "labels": {"prefix": ""},
    "tags": [{"name": "Deliveries", "from": ["*@ship.example"]}],
    "weekly_archive": {"enabled": True, "day": "sun", "time": "09:00", "labels": ["Newsletter", "deliveries", "Nope", "Needs me"]},
}


def _cfg(**wa):
    d = dict(CFG)
    d["weekly_archive"] = {**CFG["weekly_archive"], **wa}
    return Config.model_validate(d)


def test_archives_only_the_window_and_chosen_labels(mail):
    cfg = _cfg()
    mail.ensure_labels(cfg.all_labels)

    def add(label, days, extra=()):
        return mail.add(make_email(hours_ago=days * 24, labels=["INBOX", label, *extra])).id

    too_new = add("Newsletter", 2)
    in_window = add("Newsletter", 5)
    tag_in_window = add("Deliveries", 9)
    too_old = add("Newsletter", 12)
    other_label = add("FYI", 5)
    starred = add("Newsletter", 5, ["STARRED"])
    needs_me = add("Needs me", 5)
    both = add("Newsletter", 5, ["Needs me"])

    assert weekly_archive(mail, cfg, dry_run=True) == 2
    assert all("INBOX" in m.labels for m in mail.messages.values())

    assert weekly_archive(mail, cfg) == 2
    gone = {i for i, m in mail.messages.items() if "INBOX" not in m.labels}
    assert gone == {in_window, tag_in_window}
    assert "Newsletter" in mail.messages[in_window].labels  # still under its label
    for kept in (too_new, too_old, other_label, starred, needs_me, both):
        assert "INBOX" in mail.messages[kept].labels


def test_due_once_a_week_after_the_set_time(store):
    cfg = _cfg()
    sun_early = datetime(2026, 12, 20, 13, 0, tzinfo=timezone.utc)  # 8:00 in New York
    sun_late = datetime(2026, 12, 20, 15, 0, tzinfo=timezone.utc)  # 10:00
    mon = datetime(2026, 12, 21, 15, 0, tzinfo=timezone.utc)
    assert not weekly_archive_due(cfg, store, sun_early)
    assert weekly_archive_due(cfg, store, sun_late)
    mark_weekly_archive_done(cfg, store, sun_late)
    assert not weekly_archive_due(cfg, store, sun_late)
    assert not weekly_archive_due(cfg, store, mon)
    assert not weekly_archive_due(_cfg(enabled=False), store, datetime(2026, 12, 27, 15, 0, tzinfo=timezone.utc))
    assert weekly_archive_due(cfg, store, datetime(2026, 12, 27, 15, 0, tzinfo=timezone.utc))


def test_window_must_make_sense():
    with pytest.raises(Exception):
        _cfg(older_than_days=10, newer_than_days=3)


def test_bulk_archive_keeps_protected_mail(config, store, mail):
    from conftest import make_email

    from inboxish.cleanup import bulk_archive, label_search_term
    from inboxish.models import Category

    mail.ensure_labels([config.label_for(Category.NEEDS_ME), config.waiting_label])
    old = mail.add(make_email(hours_ago=24 * 40))
    starred = mail.add(make_email(hours_ago=24 * 40, labels=["STARRED"]))
    needs = mail.add(make_email(hours_ago=24 * 40, labels=[config.label_for(Category.NEEDS_ME)]))
    waiting = mail.add(make_email(hours_ago=24 * 40, labels=[config.waiting_label]))
    new = mail.add(make_email(hours_ago=24 * 5))
    assert label_search_term("Inboxish/Needs me") == "label:inboxish-needs-me"
    assert bulk_archive(mail, config, 30, dry_run=True) == 1
    assert "INBOX" in mail.messages[old.id].labels
    assert bulk_archive(mail, config, 30, mark_read=True) == 1
    assert "INBOX" not in mail.messages[old.id].labels and "UNREAD" not in mail.messages[old.id].labels
    for keep in (starred, needs, waiting, new):
        assert "INBOX" in mail.messages[keep.id].labels
    assert mail.batch_calls == 1
