"""Muting senders and clearing their mail out of the inbox.

Muting is driven by a Gmail label, so it works from anywhere, including the
Gmail phone app: put "Inboxish/Mute" on any email and that sender is muted.
inboxish then keeps their mail out of your inbox (archived, or moved to Trash
if you chose that), and clears what's already there. Take the label off every
email that has it and the sender is unmuted.

Nothing is ever deleted outright: Trash keeps mail for 30 days.

"Keep" works the same way with the "Inboxish/Keep" label: a sender you chose
to keep is left off the unsubscribe suggestions, and comes back marked "Check
again" after ``unsubscribe.recheck_days``.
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


def _read_marks(mail: MailProvider, store: Store, label: str, before: dict[str, str]) -> dict[str, str] | None:
    """{message id: sender} for every email carrying ``label``; None if Gmail can't be asked."""
    try:
        ids = mail.list_ids_with_label(label, 36500, max_results=2000)
    except Exception as e:
        log.warning("could not read a label: %s", type(e).__name__)
        return None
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
                    log.warning("could not read a labeled message: %s", type(e).__name__)
                    continue
        if sender:
            marks[mid] = sender.lower()
    return marks


def sync_mutes(mail: MailProvider, store: Store, config: Config, dry_run: bool = False) -> set[str]:
    """Read which emails carry the Mute label, update the muted senders, and
    return senders muted since last time."""
    before = store.mute_marks()
    marks = _read_marks(mail, store, config.mute_label, before)
    if marks is None:
        return set()
    newly = set(marks.values()) - set(before.values())
    if not dry_run:
        store.set_mute_marks(marks)
    if newly:
        log.info("%d sender(s) newly muted", len(newly))
    return newly


def sync_keeps(mail: MailProvider, store: Store, config: Config, dry_run: bool = False) -> None:
    """Read which emails carry the Keep label: those senders stay off the
    unsubscribe list until it's time to check again."""
    marks = _read_marks(mail, store, config.keep_label, store.keep_marks())
    if marks is not None and not dry_run:
        store.set_keep_marks(marks)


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


def keep_sender(mail: MailProvider, store: Store, config: Config, sender: str) -> None:
    """Keep from the dashboard ("don't suggest unsubscribing"): put the Keep label
    on the sender's newest email that doesn't have it yet, so the time you chose
    is remembered (pressing Keep again later starts the clock over)."""
    addr = safe_address(sender)
    if addr is None:
        raise ValueError("not a plain email address")
    ids = mail.search_ids(f"from:{addr}", 25)
    if not ids:
        raise LookupError("no email from this sender was found in Gmail")
    marked = store.keep_marks()
    target = next((m for m in ids if m not in marked), None)
    mail.ensure_labels([config.keep_label])
    if target is None:  # every recent email is already marked: re-mark the newest
        target = ids[0]
        mail.modify(target, remove=[config.keep_label])
    mail.modify(target, add=[config.keep_label])
    store.add_keep_mark(target, addr)


def unkeep_sender(mail: MailProvider, store: Store, config: Config, sender: str) -> int:
    """Take the Keep label off every email from this sender."""
    addr = safe_address(sender)
    if addr is None:
        raise ValueError("not a plain email address")
    marked = [m for m, s in store.keep_marks().items() if s == addr]
    try:
        marked += [
            mid
            for mid in mail.list_ids_with_label(config.keep_label, 36500, max_results=2000)
            if mid not in marked and mail.get_message(mid).sender == addr
        ]
    except Exception as e:
        log.warning("could not list kept messages: %s", type(e).__name__)
    for mid in marked:
        try:
            mail.modify(mid, remove=[config.keep_label])
        except Exception as e:
            log.warning("could not un-keep a message: %s", type(e).__name__)
    store.remove_keep(addr)
    return len(marked)


WEEKLY_ARCHIVE_LIMIT = 2000  # per label per week; the rest waits a week


def weekly_archive(mail: MailProvider, config: Config, dry_run: bool = False) -> int:
    """Archive mail with the chosen labels that arrived in the configured window
    (3 to 10 days ago by default). It stays under its label. Mail labeled Needs
    me or Historical Action, or starred, stays in the Inbox. Returns how many
    were archived (or would be, in a dry run)."""
    from .models import Category

    wa = config.weekly_archive
    protected = {config.label_for(Category.NEEDS_ME), config.label_for(Category.HISTORICAL), "STARRED"}
    archived = unknown = 0
    seen: set[str] = set()
    for name in wa.labels:
        label = config.label_by_name(name)
        if label is None or label in protected:
            unknown += 1
            continue
        ids = mail.list_ids_with_label(
            label, newer_than_days=wa.newer_than_days, max_results=WEEKLY_ARCHIVE_LIMIT,
            older_than_days=wa.older_than_days, inbox_only=True,
        )
        ids = [i for i in ids if i not in seen]
        seen.update(ids)
        current = mail.get_labels(ids) if ids else {}
        for mid in ids:
            if protected & set(current.get(mid, [])):
                continue
            if not dry_run:
                mail.modify(mid, remove=["INBOX"])
            archived += 1
    if unknown:
        log.warning("weekly archive: %d label name(s) in the config don't match a category or tag", unknown)
    log.info("weekly archive: %s %d email(s)", "would archive" if dry_run else "archived", archived)
    return archived


def mark_handled(mail: MailProvider, store: Store, config: Config, thread_ids: list[str]) -> int:
    """Close out whole conversations: every message gets the Handled label
    instead of Needs me / Historical Action (and leaves the Inbox, unless
    ``handled.archive`` is off). Returns how many conversations."""
    from .models import Category

    handled = config.label_for(Category.HANDLED)
    remove = [config.label_for(Category.NEEDS_ME), config.label_for(Category.HISTORICAL)]
    if config.handled.archive:
        remove.append("INBOX")
    mail.ensure_labels([handled])
    done = 0
    for tid in dict.fromkeys(thread_ids):
        mail.modify_thread(tid, add=[handled], remove=remove)
        for m in store.thread_messages(tid):
            if m.effective_category in (Category.NEEDS_ME, Category.HISTORICAL):
                store.record_correction(m.id, Category.HANDLED, source="dashboard")
        done += 1
    return done


def reopen_handled(mail: MailProvider, store: Store, config: Config, thread_ids: list[str]) -> int:
    """Undo Handled: the conversation goes back to the Inbox and each message
    back to Needs me or Historical Action, whichever it was."""
    from .models import Category

    handled = config.label_for(Category.HANDLED)
    done = 0
    for tid in dict.fromkeys(thread_ids):
        mail.modify_thread(tid, add=["INBOX"], remove=[handled])
        for m in store.thread_messages(tid):
            if m.effective_category != Category.HANDLED:
                continue
            back = m.category if m.category in (Category.NEEDS_ME, Category.HISTORICAL) else Category.NEEDS_ME
            mail.modify(m.id, add=[config.label_for(back)])
            store.record_correction(m.id, back, source="dashboard")
        done += 1
    return done


BULK_ARCHIVE_LIMIT = 100_000


def label_search_term(label: str) -> str:
    """A label name as Gmail search writes it: ``Needs me`` -> ``label:needs-me``."""
    return "label:" + re.sub(r"[\s/]+", "-", label.strip().lower())


def bulk_archive(
    mail: MailProvider, config: Config, older_than_days: int, *, dry_run: bool = False,
    mark_read: bool = False, limit: int = BULK_ARCHIVE_LIMIT,
) -> int:
    """One-off backlog cleanup: archive everything in the Inbox older than N
    days, except starred mail and mail labeled Needs me, Historical Action or
    Waiting on. Archived mail keeps its labels and stays searchable; nothing is
    deleted. Returns how many were archived (or would be, in a dry run)."""
    from .models import Category

    if older_than_days < 1:
        raise ValueError("bulk archive needs older_than_days of at least 1")
    keep = [config.label_for(Category.NEEDS_ME), config.label_for(Category.HISTORICAL), config.waiting_label]
    query = " ".join(
        [f"in:inbox older_than:{int(older_than_days)}d", "-is:starred", *(f"-{label_search_term(k)}" for k in keep)]
    )
    ids = mail.search_ids(query, max_results=limit)
    if not dry_run and ids:
        mail.batch_modify(ids, remove=["INBOX", *(["UNREAD"] if mark_read else [])])
    log.info("bulk archive (older than %d days): %s %d email(s)%s", older_than_days,
             "would archive" if dry_run else "archived", len(ids), " (limit reached)" if len(ids) >= limit else "")
    return len(ids)
