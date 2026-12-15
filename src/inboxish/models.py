"""Core data types shared by every part of inboxish.

Nothing in here talks to Gmail, Claude or the database; these are plain
dataclasses so that providers, classifiers, the pipeline and the dashboard
can all be tested against each other without network access.
"""

from __future__ import annotations

import json
from dataclasses import asdict, dataclass, field
from datetime import date, datetime
from email.utils import getaddresses
from enum import Enum
from typing import Any


class Category(str, Enum):
    """The buckets every inbox message ends up in. HISTORICAL is "needs me"
    mail that's too old to still be urgent; Claude never picks it."""

    NEEDS_ME = "needs_me"
    HISTORICAL = "historical"
    FYI = "fyi"
    NEWSLETTER = "newsletter"
    RECEIPT = "receipt"
    JUNK = "junk"
    HANDLED = "handled"  # Needs me / Historical Action mail you marked done

    @property
    def title(self) -> str:
        return CATEGORY_TITLES[self]

    @classmethod
    def parse(cls, value: str | "Category") -> "Category":
        if isinstance(value, Category):
            return value
        v = str(value).strip().lower().replace("-", "_").replace(" ", "_")
        aliases = {
            "needs_reply": "needs_me",
            "action": "needs_me",
            "important": "needs_me",
            "info": "fyi",
            "newsletters": "newsletter",
            "receipts": "receipt",
            "junk_ish": "junk",
            "promo": "junk",
            "promotions": "junk",
            "spam": "junk",
            "historical_action": "historical",
            "old": "historical",
            "done": "handled",
            "closed": "handled",
        }
        v = aliases.get(v, v)
        return cls(v)


CATEGORY_TITLES: dict[Category, str] = {
    Category.NEEDS_ME: "Needs me",
    Category.HISTORICAL: "Historical Action",
    Category.FYI: "FYI",
    Category.NEWSLETTER: "Newsletter",
    Category.RECEIPT: "Receipt",
    Category.JUNK: "Junk-ish",
    Category.HANDLED: "Handled",
}

# Order used when displaying categories (most important first).
CATEGORY_ORDER: list[Category] = [
    Category.NEEDS_ME,
    Category.HISTORICAL,
    Category.FYI,
    Category.RECEIPT,
    Category.NEWSLETTER,
    Category.JUNK,
    Category.HANDLED,
]


def _plain_addresses(value: str) -> list[str]:
    return [a for _, a in getaddresses([value]) if "@" in a] if value else []


@dataclass
class Email:
    """A single message as inboxish sees it (provider-independent)."""

    id: str
    thread_id: str
    sender: str  # bare, lower-cased address: "jane@example.com"
    subject: str
    date: datetime  # timezone-aware
    sender_name: str = ""
    to: list[str] = field(default_factory=list)
    cc: list[str] = field(default_factory=list)
    snippet: str = ""
    body_text: str = ""
    labels: list[str] = field(default_factory=list)  # label NAMES, incl. system labels like INBOX/UNREAD
    headers: dict[str, str] = field(default_factory=dict)  # lower-cased header name -> value
    has_attachments: bool = False

    @property
    def is_unread(self) -> bool:
        return "UNREAD" in self.labels

    @property
    def in_inbox(self) -> bool:
        return "INBOX" in self.labels

    @property
    def sender_domain(self) -> str:
        return self.sender.rsplit("@", 1)[-1] if "@" in self.sender else ""

    @property
    def list_unsubscribe(self) -> str:
        return self.headers.get("list-unsubscribe", "")

    @property
    def one_click_unsubscribe(self) -> bool:
        """RFC 8058: the sender accepts a one-click unsubscribe POST to its https link."""
        return "list-unsubscribe=one-click" in self.headers.get("list-unsubscribe-post", "").lower().replace(" ", "")

    def header(self, name: str) -> str:
        return self.headers.get(name.lower(), "")

    @property
    def recipients(self) -> list[str]:
        """Every address this message was sent to: To, Cc, and the delivery headers
        that show which of your addresses received it (e.g. a forwarding alias or Bcc)."""
        out: list[str] = []
        extra = (self.headers.get(h, "") for h in ("delivered-to", "x-original-to", "x-forwarded-to", "envelope-to"))
        for addr in [*self.to, *self.cc, *(a for v in extra for a in _plain_addresses(v))]:
            a = addr.strip().lower()
            if a and a not in out:
                out.append(a)
        return out


@dataclass
class Deadline:
    description: str
    due: str  # ISO date "YYYY-MM-DD" (or datetime string); kept as text so LLM output round-trips safely

    def due_date(self) -> date | None:
        try:
            return date.fromisoformat(self.due[:10])
        except (ValueError, TypeError):
            return None


@dataclass
class PackageInfo:
    carrier: str = ""
    tracking_number: str = ""
    status: str = ""  # e.g. "shipped", "out for delivery", "delivered"
    eta: str = ""  # ISO date if known

    def is_delivered(self) -> bool:
        return "deliver" in self.status.lower() and "out for" not in self.status.lower()


@dataclass
class Classification:
    category: Category
    confidence: float
    source: str  # "learned", "rule:<name>", "heuristic:<name>", "llm", "fallback"
    reason: str = ""
    needs_reply: bool = False
    summary: str = ""
    deadlines: list[Deadline] = field(default_factory=list)
    package: PackageInfo | None = None
    tags: list[str] = field(default_factory=list)  # extra topic labels, e.g. "Deliveries"

    def to_json_fields(self) -> dict[str, Any]:
        return {
            "deadlines_json": json.dumps([asdict(d) for d in self.deadlines]),
            "package_json": json.dumps(asdict(self.package)) if self.package else "",
            "tags_json": json.dumps(self.tags),
        }


@dataclass
class CalendarEvent:
    title: str
    start: datetime
    end: datetime
    all_day: bool = False
    location: str = ""
    link: str = ""


@dataclass
class Decision:
    """What the pipeline did (or would do, in dry-run) with one message."""

    email: Email
    classification: Classification
    labels_added: list[str] = field(default_factory=list)
    archived: bool = False
    drafted: bool = False
    skipped_reason: str = ""


@dataclass
class RunStats:
    kind: str = "triage"
    processed: int = 0
    skipped: int = 0
    archived: int = 0
    drafted: int = 0
    corrections_learned: int = 0
    llm_calls: int = 0
    input_tokens: int = 0
    output_tokens: int = 0
    cost_usd: float = 0.0
    errors: int = 0
    by_category: dict[str, int] = field(default_factory=dict)
    dry_run: bool = False

    def count(self, category: Category) -> None:
        self.by_category[category.value] = self.by_category.get(category.value, 0) + 1

    def add_usage(self, calls: int, input_tokens: int, output_tokens: int, cost: float) -> None:
        self.llm_calls += calls
        self.input_tokens += input_tokens
        self.output_tokens += output_tokens
        self.cost_usd += cost
