"""Muting senders and clearing their mail out of the inbox.

Muting is driven by a Gmail label, so it works from anywhere, including the
Gmail phone app: put "Inboxish/Mute" on any email and that sender is muted.
inboxish then keeps their mail out of your inbox (archived, or moved to Trash
if you chose that), and clears what's already there. Take the label off every
email that has it and the sender is unmuted.

Nothing is ever deleted outright: Trash keeps mail for 30 days.
"""

from __future__ import annotations

import logging
import re

from .config import Config
from .providers.base import MailProvider
from .store import Store

log = logging.getLogger(__name__)

# Only plain addresses go into a Gmail search, so a strange From header can't
# change the query.
_SAFE_ADDRESS = re.compile(r"^[a-z0-9._%+\-=]+@[a-z0-9.\-]+\.[a-z]{2,}$")
SWEEP_LIMIT = 500


def safe_address(sender: str) -> str | None:
    s = (sender or "").strip().lower()
    return s if _SAFE_ADDRESS.match(s) else None


def can_mute(config: Config, sender: str, me: str = "") -> bool:
    """Never mute yourself or a VIP."""
    s = (sender or "").lower()
    return bool(safe_address(s)) and s != (me or "").lower() and not config.is_vip(s)


def apply_mute(mail: MailProvider, config: Config, msg_id: str, keep_ids: set[str] | None = None) -> None:
    """Archive (or trash) one message from a muted sender. Messages in ``keep_ids``
    (the ones carrying the Mute label, which define the mute) are only archived."""
    remove = ["INBOX"] + (["UNREAD"] if config.mute.mark_read else [])
    if config.mute.action == "trash" and msg_id not in (keep_ids or set()):
        if config.mute.mark_read:
            mail.modify(msg_id, remove=["UNREAD"])
        mail.trash(msg_id)
    else:
        mail.modify(msg_id, remove=remove)


def sweep_sender(mail: MailProvider, config: Config, sender: str, keep_ids: set[str] | None = None) -> int:
    """Clear everything from ``sender`` out of the inbox. Returns how many."""
    addr = safe_address(sender)
    if addr is None:
        return 0
    done = 0
    for mid in mail.search_ids(f"in:inbox from:{addr}", SWEEP_LIMIT):
        try:
            apply_mute(mail, config, mid, keep_ids)
            done += 1
        except Exception as e:  # keep going; one failure must not stop the rest
            log.warning("could not clear a message: %s", type(e).__name__)
    return done


def trash_sender(mail: MailProvider, sender: str, limit: int = SWEEP_LIMIT) -> int:
    """Move up to ``limit`` of a sender's emails (anywhere, not just the inbox) to Trash."""
    addr = safe_address(sender)
    if addr is None:
        return 0
    done = 0
    for mid in mail.search_ids(f"from:{addr}", limit):
        try:
            mail.trash(mid)
            done += 1
        except Exception as e:
            log.warning("could not trash a message: %s", type(e).__name__)
    return done


def sync_mutes(mail: MailProvider, store: Store, config: Config, dry_run: bool = False) -> set[str]:
    """Read which emails carry the Mute label, update the muted senders, and
    return senders muted since last time."""
    try:
        ids = mail.list_ids_with_label(config.mute_label, 36500, max_results=2000)
    except Exception as e:
        log.warning("could not read the Mute label: %s", type(e).__name__)
        return set()
    before = store.mute_marks()
    marks: dict[str, str] = {}
    for mid in ids:
        sender = before.get(mid)
        if sender is None:
            stored = store.get_message(mid)
            if stored is not None:
                sender = stored.sender
            else:
                try:
                    sender = mail.get_message(mid).sender
                except Exception as e:
                    log.warning("could not read a muted message: %s", type(e).__name__)
                    continue
        if sender:
            marks[mid] = sender.lower()
    newly = set(marks.values()) - set(before.values())
    if not dry_run:
        store.set_mute_marks(marks)
    if newly:
        log.info("%d sender(s) newly muted", len(newly))
    return newly


def mute_sender(mail: MailProvider, store: Store, config: Config, sender: str) -> int:
    """Mute from the dashboard: put the Mute label on the sender's newest email,
    then clear their mail out of the inbox. Returns how many were cleared."""
    addr = safe_address(sender)
    if addr is None:
        raise ValueError("not a plain email address")
    ids = mail.search_ids(f"from:{addr}", 1)
    if not ids:
        raise LookupError("no email from this sender was found in Gmail")
    mail.ensure_labels([config.mute_label])
    mail.modify(ids[0], add=[config.mute_label])
    store.add_mute_mark(ids[0], addr)
    if not config.mute.clear_inbox:
        return 0
    return sweep_sender(mail, config, addr, keep_ids={ids[0]})


def unmute_sender(mail: MailProvider, store: Store, config: Config, sender: str) -> int:
    """Take the Mute label off every email from this sender."""
    addr = safe_address(sender)
    if addr is None:
        raise ValueError("not a plain email address")
    marked = [m for m, s in store.mute_marks().items() if s == addr]
    try:
        marked += [
            mid
            for mid in mail.list_ids_with_label(config.mute_label, 36500, max_results=2000)
            if mid not in marked and mail.get_message(mid).sender == addr
        ]
    except Exception as e:
        log.warning("could not list muted messages: %s", type(e).__name__)
    for mid in marked:
        try:
            mail.modify(mid, remove=[config.mute_label])
        except Exception as e:
            log.warning("could not unmute a message: %s", type(e).__name__)
    store.remove_mute(addr)
    return len(marked)
