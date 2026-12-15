"""Waiting on reply: mail you sent that nobody has answered yet.

Each run looks at your recent sent mail. A message that asks something (a
question, "let me know", "can you...") is tracked; if nobody has replied after
``waiting.after_days`` days it gets the "Waiting on" label, and shows in the
brief and on the dashboard. A reply, or a newer message from you in the same
conversation, ends the wait and takes the label off. Removing the label in
Gmail (or "Stop waiting" on the dashboard) stops tracking that message.

No Claude call: it's all headers and a few phrases. Nothing about the mail is
logged, only counts.
"""

from __future__ import annotations

import logging
import re
from dataclasses import dataclass
from datetime import datetime, timedelta

from .config import Config
from .models import Email
from .providers.base import MailProvider
from .store import Store

log = logging.getLogger(__name__)

# Where the quoted earlier message starts in a reply.
_QUOTE_START = re.compile(
    r"^(>|On .{4,200} wrote:\s*$|-{2,} ?Original Message ?-{2,}|From: .+|Sent from my )", re.I | re.M
)
_ASKS = re.compile(
    r"(\?|\blet me know\b|\bplease (confirm|advise|send|share|review|reply|respond|let|get back|call|update)"
    r"|\b(can|could|would|will) you\b|\bget back to me\b|\blooking forward to (hearing|your)"
    r"|\bany (update|news|thoughts)\b|\byour thoughts\b|\bwhen (can|could|will) (you|we)\b|\bawaiting\b)",
    re.I,
)
_NO_REPLY_ADDR = re.compile(r"^(no-?reply|do-?not-?reply|donotreply|notifications?|mailer-daemon|bounce)", re.I)
_CALENDAR_REPLY = re.compile(r"^(accepted|declined|tentative|tentatively accepted|updated invitation|invitation):", re.I)

STATES_OPEN = ("pending", "waiting")


@dataclass
class WaitingStats:
    tracked: int = 0  # new sent messages that ask something
    now_waiting: int = 0  # newly labeled "Waiting on"
    replied: int = 0
    superseded: int = 0
    dismissed: int = 0
    errors: int = 0


def new_text(body: str) -> str:
    """The part of an email you wrote: everything before the quoted message."""
    m = _QUOTE_START.search(body or "")
    return (body or "")[: m.start()] if m else (body or "")


def expects_reply(email: Email) -> bool:
    if _CALENDAR_REPLY.match(email.subject or "") or email.header("auto-submitted").lower() not in ("", "no"):
        return False
    return bool(_ASKS.search(new_text(email.body_text or email.snippet)))


def _recipients(email: Email, mine: set[str]) -> list[str]:
    return [a for a in [*email.to, *email.cc] if a and a.lower() not in mine and not _NO_REPLY_ADDR.match(a)]


def track_waiting(
    mail: MailProvider, store: Store, config: Config, now: datetime, *, dry_run: bool = False, max_new: int = 200
) -> WaitingStats:
    stats = WaitingStats()
    w = config.waiting
    if not w.enabled:
        return stats
    label = config.waiting_label
    me = mail.my_address().lower()
    mine = {me, *(a for s in config.support for a in s.addresses)}

    # 1. Record new sent mail.
    known = store.sent_known()
    for mid in mail.search_ids(f"in:sent newer_than:{w.window_days}d", max_results=max_new):
        if mid in known:
            continue
        try:
            e = mail.get_message(mid)
        except Exception as exc:  # noqa: BLE001
            stats.errors += 1
            log.warning("waiting: fetching a sent message failed: %s", type(exc).__name__)
            continue
        rcpts = _recipients(e, mine)
        asks = bool(rcpts) and (expects_reply(e) or not w.only_questions)
        if dry_run:
            stats.tracked += asks
            continue
        store.add_sent(mid, e.thread_id, rcpts[0] if rcpts else "", "", e.subject or "", e.date,
                       "pending" if asks else "ignored", now)
        stats.tracked += asks

    if dry_run:
        return stats

    # 2. You took the label off in Gmail: stop tracking.
    waiting = store.sent_items(("waiting",))
    if waiting:
        try:
            current = mail.get_labels([i["message_id"] for i in waiting])
        except Exception as exc:  # noqa: BLE001
            stats.errors += 1
            log.warning("waiting: reading labels failed: %s", type(exc).__name__)
            current = {}
        for i in waiting:
            labels = current.get(i["message_id"])
            if labels is not None and label not in labels:
                store.set_sent_state(i["message_id"], "dismissed", now)
                stats.dismissed += 1

    # 3. Check each due conversation for a reply.
    due = now - timedelta(days=w.after_days)
    stale = now - timedelta(days=w.window_days)
    labeled = False
    for i in store.sent_items(STATES_OPEN, sent_before=due):
        mid, state = i["message_id"], i["state"]
        if state == "pending" and i["sent_at"] < stale:
            store.set_sent_state(mid, "ignored", now)  # older than the window when first seen
            continue
        try:
            activity = mail.thread_activity(i["thread_id"])
        except Exception as exc:  # noqa: BLE001
            stats.errors += 1
            log.warning("waiting: reading a conversation failed: %s", type(exc).__name__)
            continue
        later = [(oid, from_me) for oid, from_me, at in activity if at > i["sent_at"] and oid != mid]
        if not any(oid == mid for oid, _, _ in activity) and activity:
            new_state = "dismissed"  # you deleted the sent message
        elif any(not from_me for _, from_me in later):
            new_state = "replied"
        elif later:
            new_state = "superseded"  # you followed up; the newer message is tracked instead
        else:
            new_state = "waiting"
        try:
            if new_state == "waiting" and state == "pending":
                if not labeled:
                    mail.ensure_labels([label])
                    labeled = True
                mail.modify(mid, add=[label])
                stats.now_waiting += 1
            elif new_state != "waiting" and state == "waiting":
                mail.modify(mid, remove=[label])
        except Exception as exc:  # noqa: BLE001
            stats.errors += 1
            log.warning("waiting: labeling failed: %s", type(exc).__name__)
            continue
        if new_state != state:
            store.set_sent_state(mid, new_state, now)
            if new_state in ("replied", "superseded", "dismissed"):
                setattr(stats, new_state, getattr(stats, new_state) + 1)
    if stats.tracked or stats.now_waiting or stats.replied or stats.dismissed:
        log.info("waiting on reply: %d new tracked, %d now waiting, %d replied, %d followed up, %d stopped",
                 stats.tracked, stats.now_waiting, stats.replied, stats.superseded, stats.dismissed)
    return stats


def stop_waiting(mail: MailProvider | None, store: Store, config: Config, msg_id: str, now: datetime) -> bool:
    """Dashboard "Stop waiting": take the label off and stop tracking."""
    item = store.sent_item(msg_id)
    if item is None or item["state"] not in STATES_OPEN:
        return False
    if mail is not None and item["state"] == "waiting":
        mail.modify(msg_id, remove=[config.waiting_label])
    store.set_sent_state(msg_id, "dismissed", now)
    return True
