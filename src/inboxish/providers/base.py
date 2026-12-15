"""Provider interfaces. Gmail/Google Calendar implement these for real;
FakeMailProvider/FakeCalendarProvider implement them in memory for tests
and the demo. The pipeline only ever talks to these interfaces."""

from __future__ import annotations

from datetime import datetime
from typing import Protocol, runtime_checkable

from ..models import CalendarEvent, Email


@runtime_checkable
class MailProvider(Protocol):
    def my_address(self) -> str:
        """The authenticated user's own email address (lower-case)."""

    def list_inbox_ids(self, newer_than_days: int, max_results: int = 200) -> list[str]:
        """IDs of messages currently in the INBOX received in the last N days, newest first."""

    def list_ids_with_label(
        self, label: str, newer_than_days: int, unread: bool | None = None, max_results: int = 500,
        *, older_than_days: int = 0, inbox_only: bool = False,
    ) -> list[str]:
        """IDs of messages carrying `label` (a label NAME), received in the last N days
        (and, with older_than_days, at least that many days ago).
        unread=True -> only unread; unread=False -> only read; None -> both.
        inbox_only -> only messages still in the Inbox."""

    def get_message(self, msg_id: str) -> Email:
        """Fetch one message, including headers, plain-text body and label names."""

    def get_labels(self, msg_ids: list[str]) -> dict[str, list[str]]:
        """Current label NAMES for each message id (missing ids are omitted)."""

    def ensure_labels(self, names: list[str]) -> None:
        """Create any of these user labels that don't exist yet."""

    def rename_label(self, old: str, new: str) -> bool:
        """Rename a user label; the messages carrying it keep it. False if
        ``old`` doesn't exist or ``new`` already does (nothing is changed)."""

    def modify(self, msg_id: str, add: list[str] | None = None, remove: list[str] | None = None) -> None:
        """Add/remove labels by NAME. 'INBOX' and 'UNREAD' are valid system label names."""

    def modify_thread(self, thread_id: str, add: list[str] | None = None, remove: list[str] | None = None) -> None:
        """Add/remove labels by NAME on every message of a conversation."""

    def search_ids(self, query: str, max_results: int = 500) -> list[str]:
        """IDs matching a Gmail search such as ``in:inbox from:x@y.com``, newest first (Trash and Spam excluded)."""

    def trash(self, msg_id: str) -> None:
        """Move a message to Trash (Gmail empties it after 30 days; nothing is deleted outright)."""

    def set_label_colors(self, colors: dict[str, tuple[str, str]], force: set[str] | None = None) -> int:
        """Color existing labels: {name: (background, text)}. Labels that already have a
        color are left alone unless named in ``force``. Returns how many were changed."""

    def thread_has_reply_from_me(self, thread_id: str, after: datetime) -> bool:
        """True if the user sent a message in this thread after `after`."""

    def thread_activity(self, thread_id: str) -> list[tuple[str, bool, datetime]]:
        """Every message of a conversation as (message id, sent by me, date), oldest first."""

    def batch_modify(self, msg_ids: list[str], add: list[str] | None = None, remove: list[str] | None = None) -> None:
        """Add/remove labels by NAME on many messages at once (large batches are split)."""

    def get_thread(self, thread_id: str) -> list[Email]:
        """All messages in a thread, oldest first (used as context for drafting replies)."""

    def create_draft(self, reply_to: Email, body_text: str, from_address: str = "") -> str:
        """Create a reply draft in the same thread. Never sends. Returns the draft id.
        ``from_address``: send-as address to put in From (e.g. a support alias)."""

    def send_email(self, to: str, subject: str, html: str, text: str, labels: list[str] | None = None) -> str:
        """Send an email (used ONLY for the brief/digest to the user's own address). Returns message id."""


@runtime_checkable
class CalendarProvider(Protocol):
    def events_between(self, start: datetime, end: datetime) -> list[CalendarEvent]:
        """Events on the user's primary calendar overlapping [start, end)."""
