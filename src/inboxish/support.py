"""Support mode: mail to your sites' support addresses (``support:`` in config).

Triage records each support email (and can push it to your phone); reply
drafts for it use the site's FAQ and signature. Each run, this checks the open
ones: answered once you reply in the conversation, closed when marked Handled
or after two weeks. One that's past the site's ``reply_within_hours`` with no
answer gets one "overdue" push. Only counts are logged.
"""

from __future__ import annotations

import logging
from dataclasses import dataclass
from datetime import datetime, timedelta

from .config import Config
from .models import Category
from .notify import Notifier, Push, sender_label
from .providers.base import MailProvider
from .store import Store

log = logging.getLogger(__name__)

FOLLOW_UP_DAYS = 14  # support mail older than this drops off the list
MAX_OVERDUE_PUSHES = 3  # per run, so a first run on old mail can't flood your phone


@dataclass
class SupportStats:
    open: int = 0
    overdue: int = 0
    answered: int = 0
    closed: int = 0
    errors: int = 0


def is_overdue(item: dict, config: Config, now: datetime) -> bool:
    site = next((s for s in config.support if s.name == item["site"]), None)
    hours = site.reply_within_hours if site else 24
    return item["received_at"] <= now - timedelta(hours=hours)


def check_support(
    mail: MailProvider, store: Store, config: Config, notifier: Notifier | None, now: datetime, *, dry_run: bool = False
) -> SupportStats:
    stats = SupportStats()
    if not config.support or dry_run:
        return stats
    pushes = 0
    for item in store.support_items(("open",)):
        mid = item["message_id"]
        if item["cat"] == Category.HANDLED.value or item["received_at"] < now - timedelta(days=FOLLOW_UP_DAYS):
            store.set_support_state(mid, "closed", now)
            stats.closed += 1
            continue
        if item["received_at"] > now - timedelta(minutes=20):
            stats.open += 1
            continue
        try:
            replied = mail.thread_has_reply_from_me(item["thread_id"], item["received_at"])
        except Exception as e:  # noqa: BLE001
            stats.errors += 1
            log.warning("support: reading a conversation failed: %s", type(e).__name__)
            continue
        if replied:
            store.set_support_state(mid, "answered", now)
            stats.answered += 1
            continue
        stats.open += 1
        if not is_overdue(item, config, now):
            continue
        stats.overdue += 1
        recent = item["received_at"] >= now - timedelta(days=3)
        if notifier is not None and config.alerts.support_overdue and recent and pushes < MAX_OVERDUE_PUSHES:
            who = sender_label(item.get("sender_name") or "", item.get("sender") or "")
            hours = int((now - item["received_at"]).total_seconds() // 3600)
            subject = (item.get("subject") or "") if config.notify.include_subject else ""
            if notifier.push(Push("support_overdue", mid, f"{item['site']}: waiting {hours}h for a reply",
                                  f"From {who}" + (f": {subject}" if subject else ""),
                                  click=f"https://mail.google.com/mail/u/0/#all/{item['thread_id']}",
                                  priority=4, tags="hourglass"), now):
                pushes += 1
    if stats.open or stats.answered:
        log.info("support: %d open (%d overdue), %d answered, %d closed", stats.open, stats.overdue, stats.answered, stats.closed)
    return stats
