"""In-memory providers used by tests and `inboxish demo`. They behave like
Gmail closely enough that the pipeline can't tell the difference, and they
record every mutation so tests can assert on exactly what happened."""

from __future__ import annotations

import itertools
from dataclasses import dataclass, field, replace
from datetime import datetime, timedelta, timezone

from ..models import CalendarEvent, Email


@dataclass
class SentEmail:
    id: str
    to: str
    subject: str
    html: str
    text: str
    labels: list[str]


@dataclass
class FakeDraft:
    id: str
    message_id: str
    thread_id: str
    body: str
    from_address: str = ""


@dataclass
class FakeMailProvider:
    address: str = "me@example.com"
    messages: dict[str, Email] = field(default_factory=dict)
    user_labels: set[str] = field(default_factory=set)
    sent: list[SentEmail] = field(default_factory=list)
    drafts: list[FakeDraft] = field(default_factory=list)
    modifications: list[tuple[str, tuple[str, ...], tuple[str, ...]]] = field(default_factory=list)
    now: datetime | None = None  # freeze "now" for deterministic tests
    _ids: itertools.count = field(default_factory=lambda: itertools.count(1))
    fail_on: set[str] = field(default_factory=set)  # message ids whose get_message raises
    label_colors: dict[str, tuple[str, str]] = field(default_factory=dict)
    trashed: list[str] = field(default_factory=list)

    # ---- helpers for tests / demo ------------------------------------------
    def add(self, email: Email) -> Email:
        if "INBOX" not in email.labels and "SENT" not in email.labels:
            email.labels = ["INBOX", *email.labels]
        self.messages[email.id] = email
        return email

    def _now(self) -> datetime:
        return self.now or datetime.now(timezone.utc)

    def _within(self, e: Email, days: int) -> bool:
        return e.date >= self._now() - timedelta(days=days)

    # ---- MailProvider -------------------------------------------------------
    def my_address(self) -> str:
        return self.address

    def _live(self) -> list[Email]:
        return [e for e in self.messages.values() if "TRASH" not in e.labels]

    def list_inbox_ids(self, newer_than_days: int, max_results: int = 200) -> list[str]:
        msgs = [e for e in self._live() if "INBOX" in e.labels and self._within(e, newer_than_days)]
        msgs.sort(key=lambda e: e.date, reverse=True)
        return [e.id for e in msgs[:max_results]]

    def list_ids_with_label(
        self, label: str, newer_than_days: int, unread: bool | None = None, max_results: int = 500,
        *, older_than_days: int = 0, inbox_only: bool = False,
    ) -> list[str]:
        out = []
        for e in sorted(self._live(), key=lambda e: e.date, reverse=True):
            if label not in e.labels or not self._within(e, newer_than_days):
                continue
            if older_than_days and self._within(e, older_than_days):
                continue
            if inbox_only and "INBOX" not in e.labels:
                continue
            if unread is True and "UNREAD" not in e.labels:
                continue
            if unread is False and "UNREAD" in e.labels:
                continue
            out.append(e.id)
        return out[:max_results]

    def get_message(self, msg_id: str) -> Email:
        if msg_id in self.fail_on:
            raise RuntimeError(f"simulated fetch failure for {msg_id}")
        e = self.messages[msg_id]
        return replace(e, labels=list(e.labels), headers=dict(e.headers))

    def get_labels(self, msg_ids: list[str]) -> dict[str, list[str]]:
        return {i: list(self.messages[i].labels) for i in msg_ids if i in self.messages}

    def ensure_labels(self, names: list[str]) -> None:
        self.user_labels.update(names)

    def rename_label(self, old: str, new: str) -> bool:
        if old not in self.user_labels or new in self.user_labels:
            return False
        self.user_labels.discard(old)
        self.user_labels.add(new)
        for e in self.messages.values():
            e.labels = [new if x == old else x for x in e.labels]
        return True

    def modify(self, msg_id: str, add: list[str] | None = None, remove: list[str] | None = None) -> None:
        add = list(add or [])
        remove = list(remove or [])
        for name in add:
            if name not in ("INBOX", "UNREAD", "STARRED", "IMPORTANT") and name not in self.user_labels:
                raise KeyError(f"label {name!r} does not exist (call ensure_labels first)")
        e = self.messages[msg_id]
        labels = [label for label in e.labels if label not in remove]
        for name in add:
            if name not in labels:
                labels.append(name)
        e.labels = labels
        self.modifications.append((msg_id, tuple(add), tuple(remove)))

    def modify_thread(self, thread_id: str, add: list[str] | None = None, remove: list[str] | None = None) -> None:
        for e in list(self.messages.values()):
            if e.thread_id == thread_id:
                self.modify(e.id, add, remove)

    def search_ids(self, query: str, max_results: int = 500) -> list[str]:
        """Understands the handful of Gmail search terms inboxish uses:
        from:, in:inbox, in:sent, label:, newer_than:Nd, older_than:Nd, is:unread,
        is:starred, and "-" in front of any of them."""
        tests = []
        for tok in query.split():
            neg = tok.startswith("-")
            key, _, val = tok.lstrip("-").partition(":")
            key, val = key.lower(), val.lower()
            if key == "from":
                t = lambda e, v=val: e.sender == v  # noqa: E731
            elif key == "in" and val == "inbox":
                t = lambda e: "INBOX" in e.labels  # noqa: E731
            elif key == "label":
                t = lambda e, v=val: v in {x.lower().replace("/", "-").replace(" ", "-") for x in e.labels}  # noqa: E731
            elif key == "newer_than" and val.endswith("d"):
                t = lambda e, d=int(val[:-1]): self._within(e, d)  # noqa: E731
            elif key == "in" and val == "sent":
                t = lambda e: "SENT" in e.labels or e.sender == self.address  # noqa: E731
            elif key == "older_than" and val.endswith("d"):
                t = lambda e, d=int(val[:-1]): not self._within(e, d)  # noqa: E731
            elif key == "is" and val == "unread":
                t = lambda e: "UNREAD" in e.labels  # noqa: E731
            elif key == "is" and val == "starred":
                t = lambda e: "STARRED" in e.labels  # noqa: E731
            else:
                raise ValueError(f"fake search doesn't understand {tok!r}")
            tests.append((t, neg))
        msgs = [e for e in self._live() if all(t(e) != neg for t, neg in tests)]
        msgs.sort(key=lambda e: e.date, reverse=True)
        return [e.id for e in msgs[:max_results]]

    def trash(self, msg_id: str) -> None:
        e = self.messages[msg_id]
        e.labels = [x for x in e.labels if x != "INBOX"] + ["TRASH"]
        self.trashed.append(msg_id)

    def set_label_colors(self, colors: dict[str, tuple[str, str]], force: set[str] | None = None) -> int:
        changed = 0
        for name, col in colors.items():
            if name not in self.user_labels:
                continue
            if self.label_colors.get(name) == col or (name in self.label_colors and name not in (force or set())):
                continue
            self.label_colors[name] = col
            changed += 1
        return changed

    def thread_has_reply_from_me(self, thread_id: str, after: datetime) -> bool:
        return any(
            e.thread_id == thread_id and e.sender == self.address and e.date > after for e in self.messages.values()
        )

    def thread_activity(self, thread_id: str) -> list[tuple[str, bool, datetime]]:
        return [(e.id, e.sender == self.address or "SENT" in e.labels, e.date)
                for e in self.get_thread(thread_id) if "TRASH" not in e.labels]

    def batch_modify(self, msg_ids: list[str], add: list[str] | None = None, remove: list[str] | None = None) -> None:
        self.batch_calls = getattr(self, "batch_calls", 0) + 1
        for mid in msg_ids:
            self.modify(mid, add, remove)

    def get_thread(self, thread_id: str) -> list[Email]:
        return sorted((e for e in self.messages.values() if e.thread_id == thread_id), key=lambda e: e.date)

    def create_draft(self, reply_to: Email, body_text: str, from_address: str = "") -> str:
        d = FakeDraft(id=f"draft-{next(self._ids)}", message_id=reply_to.id, thread_id=reply_to.thread_id, body=body_text,
                      from_address=from_address)
        self.drafts.append(d)
        return d.id

    def send_email(self, to: str, subject: str, html: str, text: str, labels: list[str] | None = None) -> str:
        mid = f"sent-{next(self._ids)}"
        self.sent.append(SentEmail(mid, to, subject, html, text, list(labels or [])))
        # Like Gmail, a message to yourself also lands in your inbox.
        if to.lower() == self.address:
            self.messages[mid] = Email(
                id=mid,
                thread_id=mid,
                sender=self.address,
                subject=subject,
                date=self._now(),
                snippet=text[:120],
                body_text=text,
                labels=["INBOX", "SENT", *(labels or [])],
            )
        return mid


@dataclass
class FakeCalendarProvider:
    events: list[CalendarEvent] = field(default_factory=list)

    def events_between(self, start: datetime, end: datetime) -> list[CalendarEvent]:
        return sorted((e for e in self.events if e.start < end and e.end > start), key=lambda e: e.start)
