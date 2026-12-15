"""Configuration: one YAML file (or the INBOXISH_CONFIG env var / secret).

Every field has a safe default, so an empty config works. The defaults are
deliberately conservative: label only, never archive, never send anything
except the brief/digest to yourself.
"""

from __future__ import annotations

import fnmatch
import os
import re
from collections.abc import Iterable
from pathlib import Path
from typing import Literal

import yaml
from pydantic import BaseModel, Field, ValidationError, field_validator, model_validator

from .models import CATEGORY_TITLES, Category

CATEGORY_TITLE_SET = set(CATEGORY_TITLES.values())

DEFAULT_CONFIG_PATHS = [
    Path("config.yaml"),
    Path("inboxish.yaml"),
    Path.home() / ".config" / "inboxish" / "config.yaml",
]

# $ per million tokens (input, output). Override in config if prices change.
DEFAULT_PRICES: dict[str, tuple[float, float]] = {
    "claude-haiku-5-5": (0.10, 0.50),
    "claude-sonnet-5-5": (2.00, 10.00),
    "claude-opus-5-5": (4.00, 20.00),
    "claude-fable-5-2": (8.00, 40.00),
}


# Gmail only accepts label colors from this fixed palette (Gmail API, LabelColor).
GMAIL_LABEL_COLORS = frozenset(
    """
    #000000 #434343 #666666 #999999 #cccccc #efefef #f3f3f3 #ffffff #fb4c2f #ffad47 #fad165 #16a766 #43d692
    #4a86e8 #a479e2 #f691b3 #f6c5be #ffe6c7 #fef1d1 #b9e4d0 #c6f3de #c9daf8 #e4d7f5 #fcdee8 #efa093 #ffd6a2
    #fce8b3 #89d3b2 #a0eac9 #a4c2f4 #d0bcf1 #fbc8d9 #e66550 #ffbc6b #fcda83 #44b984 #68dfa9 #6d9eeb #b694e8
    #f7a7c0 #cc3a21 #eaa041 #f2c960 #149e60 #3dc789 #3c78d8 #8e63ce #e07798 #ac2b16 #cf8933 #d5ae49 #0b804b
    #2a9c68 #285bac #653e9b #b65775 #822111 #a46a21 #aa8831 #076239 #1a764d #1c4587 #41236d #83334c #464646
    #e7e7e7 #0d3472 #b6cff5 #0d3b44 #98d7e4 #3d188e #e3d7ff #711a36 #fbd3e0 #8a1c0a #f2b2a8 #7a2e0b #ffc8af
    #7a4706 #ffdeb5 #594c05 #fbe983 #684e07 #fdedc1 #0b4f30 #b3efd3 #04502e #a2dcc1 #c2c2c2 #4986e7 #2da2bb
    #b99aff #994a64 #f691b2 #ff7537 #ffad46 #662e37 #ebdbde #cca6ac #094228 #42d692 #16a765 #757575 #1e53b8
    #007286 #7858c3 #c2185b #d93025 #54240e #633e04 #521d28 #202124 #083018
    """.split()
)

# (background, text). Categories are strong colors; topic tags are light tints
# so the category still stands out in a message list.
DEFAULT_LABEL_COLORS: dict[str, tuple[str, str]] = {
    "needs me": ("#fb4c2f", "#ffffff"),
    "historical action": ("#cc3a21", "#ffffff"),
    "handled": ("#0b804b", "#ffffff"),
    "waiting on": ("#ffbc6b", "#000000"),
    "fyi": ("#4a86e8", "#ffffff"),
    "newsletter": ("#fad165", "#000000"),
    "receipt": ("#16a766", "#ffffff"),
    "junk-ish": ("#cccccc", "#434343"),
    "brief": ("#8e63ce", "#ffffff"),
    "drafted": ("#ffad47", "#ffffff"),
    "mute": ("#666666", "#ffffff"),
    "keep": ("#43d692", "#ffffff"),
    "purchases": ("#a0eac9", "#0b804b"),
    "deliveries": ("#ffd6a2", "#a46a21"),
    "tickets & events": ("#fbc8d9", "#b65775"),
    "travel": ("#a4c2f4", "#1c4587"),
    "bills & payments": ("#fce8b3", "#aa8831"),
    "account security": ("#efa093", "#822111"),
}
# Light tints handed out, in order, to your own tags that have no color set.
TAG_COLOR_CYCLE: list[tuple[str, str]] = [
    ("#d0bcf1", "#41236d"),
    ("#98d7e4", "#0d3b44"),
    ("#fbe983", "#594c05"),
    ("#b3efd3", "#04502e"),
    ("#ffc8af", "#7a2e0b"),
    ("#e3d7ff", "#3d188e"),
    ("#b6cff5", "#0d3472"),
    ("#fbd3e0", "#711a36"),
    ("#f2b2a8", "#8a1c0a"),
    ("#ffdeb5", "#7a4706"),
    ("#fdedc1", "#684e07"),
    ("#a2dcc1", "#0b4f30"),
]


def text_color_for(background: str) -> str:
    """Black or white, whichever reads better on this background."""
    h = background.lstrip("#")
    r, g, b = (int(h[i : i + 2], 16) for i in (0, 2, 4))
    return "#000000" if (0.299 * r + 0.587 * g + 0.114 * b) > 150 else "#ffffff"


ACTION_LABELS = {"mute", "keep"}


class LabelsConfig(BaseModel):
    # Labels are named "<prefix>/<name>" and nest under one folder in Gmail.
    # Set prefix: "" for plain names ("Needs me", "The Pit Log"): Gmail's phone
    # app cuts label chips short, so a prefix can hide the part you care about.
    # Changing it renames inboxish's existing labels on the next run, so your
    # mail keeps them.
    prefix: str = "Inboxish"
    # Give inboxish's Gmail labels colors. Only labels that have NO color yet are
    # colored, so a color you pick in Gmail is never overwritten.
    colors: bool = True
    # Your own picks, by label name without the prefix ("Needs me", "Pets"):
    # a background color from Gmail's palette. These are applied even over a
    # color set in Gmail.
    custom_colors: dict[str, str] = Field(default_factory=dict)

    @field_validator("prefix", mode="before")
    @classmethod
    def _prefix(cls, v):
        return "/".join(" ".join(p.split()) for p in str(v or "").split("/") if p.strip())

    def full(self, name: str) -> str:
        if self.prefix:
            return f"{self.prefix}/{name}"
        # Gmail refuses some plain names ("Mute" is reserved), so the labels you
        # put on mail yourself keep a folder even with no prefix.
        return f"Inboxish/{name}" if name.lower() in ACTION_LABELS else name

    @field_validator("custom_colors", mode="before")
    @classmethod
    def _colors(cls, v):
        out: dict[str, str] = {}
        for name, color in (v or {}).items():
            c = str(color).strip().lower()
            if not c.startswith("#"):
                c = "#" + c
            if c not in GMAIL_LABEL_COLORS:
                raise ValueError(
                    "a custom label color isn't one Gmail allows; pick from Gmail's label color palette (see docs/SETUP.md)"
                )
            out[" ".join(str(name).split()).lower()] = c
        return out


class TriageConfig(BaseModel):
    lookback_days: int = 2
    max_per_run: int = 100
    # Stop starting new batches after this long, so a big backfill ends (and
    # saves its progress) before GitHub's time limit. The next run continues.
    max_run_minutes: int = Field(default=60, ge=1)
    # "Needs me" mail older than this many days gets "Historical Action"
    # instead, and each run moves Needs me mail that has grown this old there
    # too. 0 = off.
    needs_me_max_age_days: int = Field(default=30, ge=0)
    # Archiving is OFF for every category until you turn it on.
    archive: dict[str, bool] = Field(
        default_factory=lambda: {"newsletter": False, "receipt": False, "junk": False}
    )
    # Also archive mail carrying any of these topic tags (e.g. ["Fashion & Beauty"]).
    # Same safety rules as above: never "Needs me", never mail that needs a reply.
    archive_tags: list[str] = Field(default_factory=list)
    min_confidence_to_archive: float = 0.85
    mark_read_on_archive: bool = False
    feedback_window_days: int = 14  # how far back to look for your label corrections

    @field_validator("archive")
    @classmethod
    def _no_archiving_needs_me(cls, v: dict[str, bool]) -> dict[str, bool]:
        out = {}
        for k, enabled in v.items():
            cat = Category.parse(k)
            if cat in (Category.NEEDS_ME, Category.HISTORICAL) and enabled:
                raise ValueError("Refusing to auto-archive 'needs_me' or 'historical' mail.")
            out[cat.value] = bool(enabled)
        return out

    @field_validator("archive_tags", mode="before")
    @classmethod
    def _archive_tags(cls, v):
        return [str(x) for x in _as_list(v) if str(x).strip()]

    def should_archive(self, category: Category) -> bool:
        return bool(self.archive.get(category.value, False))


class Rule(BaseModel):
    """A user rule. All given conditions must match (AND)."""

    name: str = ""
    category: Category
    # Glob against sender address, e.g. "*@github.com" or "boss@work.com"
    from_: str | None = Field(default=None, alias="from")
    subject_contains: str | None = None
    to: str | None = None  # glob against any To/Cc address
    body_contains: str | None = None

    model_config = {"populate_by_name": True}

    @field_validator("category", mode="before")
    @classmethod
    def _cat(cls, v):
        return Category.parse(v)

    def matches(self, sender: str, subject: str, recipients: list[str], body: str) -> bool:
        checks = 0
        if self.from_:
            checks += 1
            if not fnmatch.fnmatch(sender.lower(), self.from_.lower()):
                return False
        if self.subject_contains:
            checks += 1
            if self.subject_contains.lower() not in subject.lower():
                return False
        if self.to:
            checks += 1
            if not any(fnmatch.fnmatch(r.lower(), self.to.lower()) for r in recipients):
                return False
        if self.body_contains:
            checks += 1
            if self.body_contains.lower() not in body.lower():
                return False
        return checks > 0


def _as_list(v):
    if v is None:
        return []
    if isinstance(v, str):
        return [v]
    return list(v)


class Tag(BaseModel):
    """An extra topic label (e.g. "Tickets & Events") added on top of the main
    category. A message can carry several. It matches if ANY condition matches:
    a sender glob, a recipient glob (To/Cc or the address it was delivered to),
    a phrase in the subject or body, or (for mail Claude reads) Claude deciding
    the description fits."""

    name: str
    description: str = ""
    from_: list[str] = Field(default_factory=list, alias="from")
    to: list[str] = Field(default_factory=list)  # globs against To/Cc/delivered-to addresses
    subject_contains: list[str] = Field(default_factory=list)
    body_contains: list[str] = Field(default_factory=list)

    model_config = {"populate_by_name": True}

    @field_validator("from_", "to", "subject_contains", "body_contains", mode="before")
    @classmethod
    def _listify(cls, v):
        return [str(x) for x in _as_list(v) if str(x).strip()]

    @field_validator("name")
    @classmethod
    def _name(cls, v: str) -> str:
        v = " ".join(str(v).split())
        if not v:
            raise ValueError("a tag needs a name")
        if "/" in v:
            raise ValueError("tag names can't contain '/' (use '&' or '-')")
        if len(v) > 40:
            raise ValueError("tag names must be 40 characters or fewer")
        return v

    def matches(self, sender: str, subject: str, body: str, recipients: Iterable[str] = ()) -> bool:
        s, subj, b = sender.lower(), subject.lower(), body.lower()
        rcpts = [r.lower() for r in recipients]
        return (
            any(fnmatch.fnmatch(s, g.lower()) for g in self.from_)
            or any(fnmatch.fnmatch(r, g.lower()) for g in self.to for r in rcpts)
            or any(p.lower() in subj for p in self.subject_contains)
            or any(p.lower() in b for p in self.body_contains)
        )


DEFAULT_TAGS: list[dict] = [
    {
        "name": "Purchases",
        "description": "Order confirmations and receipts for things the user bought",
        "subject_contains": ["order confirmation", "your order", "order #", "order number", "thanks for your order",
                             "thank you for your order", "purchase confirmation", "your receipt", "receipt for",
                             "order received", "order placed"],
    },
    {
        "name": "Deliveries",
        "description": "Shipping and delivery updates: shipped, on its way, out for delivery, delivered",
        "subject_contains": ["has shipped", "have shipped", "was shipped", "shipped:", "on its way", "on the way",
                             "out for delivery", "delivered", "delivery update", "delivery scheduled", "arriving",
                             "shipment", "tracking"],
    },
    {
        "name": "Tickets & Events",
        "description": "Concert, show, sports and event tickets, ticket purchases and event reminders",
        "from": ["*@*ticketmaster.com", "*@*livenation.com", "*@*seatgeek.com", "*@*stubhub.com", "*@*axs.com",
                 "*@*eventbrite.com", "*@*vividseats.com", "*@*dice.fm", "*@*etix.com", "*@*tixr.com"],
        "subject_contains": ["your tickets", "your ticket", "e-ticket", "ticket confirmation", "tickets confirmed",
                             "ticket order", "mobile tickets", "event reminder", "concert", "admission"],
    },
    {
        "name": "Travel",
        "description": "Flights, hotels, rental cars, trip itineraries and boarding passes",
        "from": ["*@*airbnb.com", "*@*expedia.com", "*@*booking.com", "*@*hotels.com", "*@*united.com",
                 "*@*delta.com", "*@*southwest.com", "*@*aa.com", "*@*jetblue.com", "*@*marriott.com",
                 "*@*hilton.com", "*@*hertz.com", "*@*enterprise.com", "*@*vrbo.com"],
        "subject_contains": ["itinerary", "boarding pass", "your flight", "flight confirmation", "booking confirmation",
                             "hotel reservation", "hotel confirmation", "check in for", "check-in for", "your trip",
                             "car rental", "rental car"],
    },
    {
        "name": "Bills & Payments",
        "description": "Bills, statements, payment due notices, autopay and payment confirmations",
        "subject_contains": ["bill is ready", "your bill", "statement is ready", "statement is available",
                             "new statement", "payment due", "payment received", "payment confirmation",
                             "payment scheduled", "autopay", "amount due", "past due", "invoice"],
    },
    {
        "name": "Account Security",
        "description": "Security alerts, new sign-ins, verification codes and password resets",
        "subject_contains": ["security alert", "new sign-in", "new sign in", "new login", "sign-in attempt",
                             "verification code", "password reset", "reset your password", "two-factor",
                             "2-step", "suspicious", "login code", "one-time code"],
    },
]


class LLMConfig(BaseModel):
    enabled: bool = True
    classify_model: str = "claude-haiku-5-5"
    draft_model: str = "claude-opus-5-5"
    summary_model: str = "claude-haiku-5-5"
    monthly_budget_usd: float = 5.0
    max_body_chars: int = 4000
    batch_size: int = 8
    # Only ask Claude when the rules/heuristics are less sure than this.
    skip_llm_above_confidence: float = 0.9
    prices: dict[str, tuple[float, float]] = Field(default_factory=dict)

    def price(self, model: str) -> tuple[float, float]:
        if model in self.prices:
            return tuple(self.prices[model])  # type: ignore[return-value]
        return DEFAULT_PRICES.get(model, (4.0, 20.0))

    def cost(self, model: str, input_tokens: int, output_tokens: int) -> float:
        pin, pout = self.price(model)
        return (input_tokens * pin + output_tokens * pout) / 1_000_000


_TIME = re.compile(r"^\s*(\d{1,2})(?:[:.h](\d{2}))?(?::\d{2})?\s*([ap]\.?m\.?)?\s*$", re.I)


def normalize_time(v) -> str:
    """Accept 7, "7", "7:30", "07:00:00", "7am", "7:30 pm", "19h30" and
    PyYAML's surprise for unquoted 07:00 (sexagesimal int 420). Returns HH:MM."""
    if isinstance(v, bool):
        raise ValueError("expected a time like 07:00")
    if isinstance(v, int):
        if 0 <= v < 24:
            return f"{v:02d}:00"
        if 60 <= v < 24 * 60:  # YAML 1.1 read `07:00` as 7*60
            return f"{v // 60:02d}:{v % 60:02d}"
        raise ValueError("expected a time like 07:00")
    m = _TIME.match(str(v))
    if not m:
        raise ValueError("expected a time like 07:00")
    hh, mm, ampm = int(m.group(1)), int(m.group(2) or 0), (m.group(3) or "").lower()
    if ampm:
        if not 1 <= hh <= 12:
            raise ValueError("expected a time like 7am")
        hh = hh % 12 + (12 if ampm.startswith("p") else 0)
    if hh > 23 or mm > 59:
        raise ValueError("expected a time like 07:00")
    return f"{hh:02d}:{mm:02d}"


_DAYS = ["monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"]


class BriefConfig(BaseModel):
    enabled: bool = True
    time: str = "07:00"  # local time (see `timezone`)
    to: str = ""  # default: your own address
    include_calendar: bool = True
    lookback_hours: int = 24
    max_fyi: int = 8

    _time = field_validator("time", mode="before")(lambda cls, v: normalize_time(v))


class DraftsConfig(BaseModel):
    enabled: bool = True
    max_per_run: int = 3
    tone: str = "friendly, clear and concise"
    signature: str = ""
    about_me: str = ""  # a sentence or two of context that helps drafts sound like you
    max_age_days: int = Field(default=3, ge=0)  # no drafts for older mail (e.g. during a backfill)


class DigestConfig(BaseModel):
    enabled: bool = True
    day: Literal["monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"] = "sunday"
    time: str = "09:00"
    to: str = ""

    _time = field_validator("time", mode="before")(lambda cls, v: normalize_time(v))

    @field_validator("day", mode="before")
    @classmethod
    def _day(cls, v):
        s = str(v).strip().lower()
        for d in _DAYS:
            if s == d or (len(s) >= 3 and d.startswith(s)):
                return d
        return s  # let Literal produce the error


class WeeklyArchiveConfig(BaseModel):
    """Once a week, archive (take out of the Inbox) mail with these labels that
    arrived between ``older_than_days`` and ``newer_than_days`` ago. It stays
    under its label; nothing is deleted. Needs me, Historical Action and
    starred mail are never archived."""

    enabled: bool = False
    day: Literal["monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"] = "sunday"
    time: str = "09:00"
    # Category or tag names, without the prefix ("Newsletter", "Deliveries").
    labels: list[str] = Field(default_factory=list)
    older_than_days: int = Field(default=3, ge=1)
    newer_than_days: int = Field(default=10, ge=2)

    _time = field_validator("time", mode="before")(lambda cls, v: normalize_time(v))
    _day = field_validator("day", mode="before")(lambda cls, v: DigestConfig._day(v))

    @model_validator(mode="after")
    def _window(self):
        if self.newer_than_days <= self.older_than_days:
            raise ValueError("weekly_archive.newer_than_days must be larger than older_than_days")
        return self


class NotifyConfig(BaseModel):
    """Phone push notifications through ntfy (free app: ntfy.sh). Pick a long,
    random topic name: anyone who knows it can read the topic. Keep it in your
    private config, never in a public file."""

    ntfy_topic: str = ""
    ntfy_server: str = "https://ntfy.sh"
    # Put the email's subject in the push. Off: just the sender and the kind of alert.
    include_subject: bool = True

    @field_validator("ntfy_topic", mode="before")
    @classmethod
    def _topic(cls, v):
        t = str(v or "").strip()
        if t and not re.fullmatch(r"[A-Za-z0-9_-]{1,64}", t):
            raise ValueError("ntfy_topic may only use letters, digits, - and _ (64 at most)")
        return t

    @field_validator("ntfy_server", mode="before")
    @classmethod
    def _server(cls, v):
        s = str(v or "https://ntfy.sh").strip().rstrip("/")
        if not s.startswith("https://"):
            raise ValueError("ntfy_server must start with https://")
        return s

    @property
    def enabled(self) -> bool:
        return bool(self.ntfy_topic)


class AlertsConfig(BaseModel):
    # Push (and list in the brief) security emails: new sign-ins, password
    # changes, unusual activity. One-time codes you asked for aren't pushed.
    security: bool = True
    # Mail with these tags counts as a security alert too.
    security_tags: list[str] = Field(default_factory=lambda: ["Account Security"])
    # Push when a new support email arrives, and when one goes unanswered too long.
    support_new: bool = True
    support_overdue: bool = True
    # Push Needs me mail from VIP senders.
    vip: bool = False


class WaitingConfig(BaseModel):
    """Track mail you sent that hasn't been answered: after ``after_days`` it
    gets the "Waiting on" label and shows in your brief and dashboard."""

    enabled: bool = True
    after_days: int = Field(default=3, ge=1)
    window_days: int = Field(default=30, ge=2)  # how far back sent mail is tracked
    # Only track sent mail that asks something (a question, "let me know", ...).
    only_questions: bool = True


class SupportSite(BaseModel):
    """A site whose support mail you answer: e.g. support@yoursite.com."""

    name: str
    addresses: list[str] = Field(default_factory=list)
    tag: str = ""  # the tag its mail gets (defaults to the site name)
    reply_within_hours: int = Field(default=24, ge=1)
    # Facts for reply drafts: shipping times, return policy, sizing, links...
    faq: str = ""
    signature: str = ""
    # Draft replies from this address (it must be a "Send mail as" address in Gmail).
    from_address: str = ""

    @field_validator("addresses", mode="before")
    @classmethod
    def _addrs(cls, v):
        return [str(a).strip().lower() for a in (v or []) if str(a).strip()]

    @property
    def tag_name(self) -> str:
        return self.tag or self.name


class HandledConfig(BaseModel):
    # Marking a conversation Handled (dashboard, or the "Handled" label in
    # Gmail) also archives it. Set false to leave it in your Inbox.
    archive: bool = True


class UnsubscribeConfig(BaseModel):
    min_messages: int = 3
    window_days: int = 45
    max_suggestions: int = Field(default=15, ge=1, le=100)
    # Ask Gmail how many of each sender's emails you actually opened.
    check_opens: bool = True
    # Never suggest these: addresses or @domains (wildcards allowed).
    keep: list[str] = Field(default_factory=list)
    # Senders you press "Keep" on (or whose email you give the Inboxish/Keep
    # label) leave the list, and come back marked "Check again" after this many days.
    recheck_days: int = Field(default=180, ge=1)

    @field_validator("keep", mode="before")
    @classmethod
    def _keep(cls, v):
        return [str(x).strip().lower() for x in _as_list(v) if str(x).strip()]

    def keeps(self, sender: str) -> bool:
        s = sender.lower()
        dom = s.rsplit("@", 1)[-1]
        for p in self.keep:
            if p.startswith("@") and (dom == p[1:] or fnmatch.fnmatch(dom, p[1:])):
                return True
            if fnmatch.fnmatch(s, p):
                return True
        return False


class MuteConfig(BaseModel):
    """Put the label "Inboxish/Mute" on any email (from your phone, too) and
    everything from that sender skips your inbox from then on. Remove the label
    to undo."""

    action: Literal["archive", "trash"] = "archive"  # trash = Gmail Trash, emptied after 30 days
    mark_read: bool = True
    clear_inbox: bool = True  # also clear what's already in your inbox from them


class PrivacyConfig(BaseModel):
    # "auto": never log subjects/senders when running inside GitHub Actions.
    log_content: Literal["auto", "always", "never"] = "auto"

    def content_logging_allowed(self) -> bool:
        if self.log_content == "always":
            return True
        if self.log_content == "never":
            return False
        return os.environ.get("GITHUB_ACTIONS", "").lower() != "true"


def _drop_nones(value):
    """YAML turns `key:` followed only by comments into None; treat that as 'use the default'."""
    if isinstance(value, dict):
        return {k: _drop_nones(v) for k, v in value.items() if v is not None}
    return value


class Config(BaseModel):
    timezone: str = "UTC"
    labels: LabelsConfig = Field(default_factory=LabelsConfig)
    triage: TriageConfig = Field(default_factory=TriageConfig)
    vip_senders: list[str] = Field(default_factory=list)
    rules: list[Rule] = Field(default_factory=list)
    llm: LLMConfig = Field(default_factory=LLMConfig)
    brief: BriefConfig = Field(default_factory=BriefConfig)
    drafts: DraftsConfig = Field(default_factory=DraftsConfig)
    digest: DigestConfig = Field(default_factory=DigestConfig)
    weekly_archive: WeeklyArchiveConfig = Field(default_factory=WeeklyArchiveConfig)
    handled: HandledConfig = Field(default_factory=HandledConfig)
    notify: NotifyConfig = Field(default_factory=NotifyConfig)
    alerts: AlertsConfig = Field(default_factory=AlertsConfig)
    waiting: WaitingConfig = Field(default_factory=WaitingConfig)
    support: list[SupportSite] = Field(default_factory=list)
    unsubscribe: UnsubscribeConfig = Field(default_factory=UnsubscribeConfig)
    mute: MuteConfig = Field(default_factory=MuteConfig)
    privacy: PrivacyConfig = Field(default_factory=PrivacyConfig)
    # Extra topic labels on top of the five categories. Yours are added to the
    # built-in set (same name = yours replaces it); default_tags: false drops the built-ins.
    tags: list[Tag] = Field(default_factory=list)
    default_tags: bool = True

    @model_validator(mode="after")
    def _check_tag_names(self):
        reserved = {t.lower() for t in CATEGORY_TITLE_SET} | {"brief", "drafted", "mute", "keep"}
        seen: set[str] = set()
        for t in self.tags:
            low = t.name.lower()
            if low in reserved:
                raise ValueError("a tag has the same name as a built-in label (Needs me, FYI, ...); rename it")
            if low in seen:
                raise ValueError("two tags have the same name")
            seen.add(low)
        names = {t.name.lower() for t in self.active_tags}
        if any(" ".join(n.split()).lower() not in names for n in self.triage.archive_tags):
            raise ValueError("triage.archive_tags names a tag that doesn't exist (check the spelling)")
        return self

    @model_validator(mode="before")
    @classmethod
    def _defaults_for_empty_keys(cls, data):
        return _drop_nones(data)

    @field_validator("timezone")
    @classmethod
    def _valid_tz(cls, v: str) -> str:
        from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

        try:
            ZoneInfo(v)
        except (ZoneInfoNotFoundError, ValueError, TypeError, OSError):
            # The value itself is not echoed: config errors can end up in public logs.
            raise ValueError("unknown timezone (use an IANA name like 'America/New_York')") from None
        return v

    # ---- label helpers -------------------------------------------------
    def label_for(self, category: Category) -> str:
        return self.labels.full(category.title)

    def category_for_label(self, label: str) -> Category | None:
        want = label.strip().lower()
        for cat in Category:
            if self.label_for(cat).lower() == want:
                return cat
        return None

    @property
    def category_labels(self) -> list[str]:
        return [self.label_for(c) for c in Category]

    @property
    def brief_label(self) -> str:
        return self.labels.full("Brief")

    @property
    def drafted_label(self) -> str:
        return self.labels.full("Drafted")

    @property
    def mute_label(self) -> str:
        return self.labels.full("Mute")

    @property
    def waiting_label(self) -> str:
        return self.labels.full("Waiting on")

    @property
    def keep_label(self) -> str:
        return self.labels.full("Keep")

    @property
    def active_tags(self) -> list[Tag]:
        mine = {t.name.lower() for t in self.tags}
        base = [Tag.model_validate(d) for d in DEFAULT_TAGS if d["name"].lower() not in mine] if self.default_tags else []
        return base + list(self.tags)

    def tag_label(self, name: str) -> str:
        return self.labels.full(name)

    def tag_named(self, name: str) -> Tag | None:
        want = name.strip().lower()
        return next((t for t in self.active_tags if t.name.lower() == want), None)

    @property
    def short_label_names(self) -> list[str]:
        """Every inboxish label's name without the prefix."""
        return [c.title for c in Category] + [t.name for t in self.active_tags] + ["Brief", "Drafted", "Waiting on", "Mute", "Keep"]

    @property
    def all_labels(self) -> list[str]:
        return [self.labels.full(n) for n in self.short_label_names]

    def label_renames(self, old_prefix: str) -> list[tuple[str, str]]:
        """(old name, new name) for each label, after ``labels.prefix`` changed."""
        old = LabelsConfig(prefix=old_prefix)
        return [(old.full(n), self.labels.full(n)) for n in self.short_label_names if old.full(n) != self.labels.full(n)]

    def label_by_name(self, name: str) -> str | None:
        """Full Gmail label for a category or tag name ("Newsletter" ->
        "Inboxish/Newsletter"), or None if there's no such label."""
        want = " ".join(name.split()).lower()
        for cat in Category:
            if cat.title.lower() == want:
                return self.label_for(cat)
        tag = self.tag_named(want)
        return self.tag_label(tag.name) if tag else None

    def archive_tag(self, tags: list[str]) -> bool:
        wanted = {" ".join(n.split()).lower() for n in self.triage.archive_tags}
        return any(t.lower() in wanted for t in tags)

    def label_colors(self) -> tuple[dict[str, tuple[str, str]], set[str]]:
        """({full label name: (background, text)}, names whose color is forced).

        Forced = you set it in ``labels.custom_colors``; the rest only fill in
        labels that have no color yet."""
        if not self.labels.colors:
            return {}, set()
        out: dict[str, tuple[str, str]] = {}
        forced: set[str] = set()
        custom = self.labels.custom_colors
        short = [c.title for c in Category] + ["Brief", "Drafted", "Waiting on", "Mute", "Keep"] + [t.name for t in self.active_tags]
        cycle = 0
        for name in short:
            key = name.lower()
            full = self.labels.full(name)
            if key in custom:
                out[full] = (custom[key], text_color_for(custom[key]))
                forced.add(full)
            elif key in DEFAULT_LABEL_COLORS:
                out[full] = DEFAULT_LABEL_COLORS[key]
            else:
                out[full] = TAG_COLOR_CYCLE[cycle % len(TAG_COLOR_CYCLE)]
                cycle += 1
        return out, forced

    def support_site(self, recipients: Iterable[str] = (), tags: Iterable[str] = ()) -> SupportSite | None:
        """The support site an email belongs to: by the address it was sent to,
        or by its tag."""
        to = {r.lower() for r in recipients}
        tagset = {t.lower() for t in tags}
        for site in self.support:
            if to & set(site.addresses) or site.tag_name.lower() in tagset:
                return site
        return None

    def is_vip(self, sender: str) -> bool:
        s = sender.lower()
        return any(fnmatch.fnmatch(s, p.lower()) for p in self.vip_senders)


class ConfigError(Exception):
    """A config problem, described without echoing any of its values: the
    workflow log of a public repo must never show the user's config."""


def _describe(e: ValidationError) -> str:
    lines = []
    for err in e.errors(include_input=False, include_url=False):
        where = ".".join(str(p) for p in err.get("loc", ())) or "(top level)"
        lines.append(f"  - {where}: {err.get('msg', 'invalid value')}")
    return "\n".join(lines)


def _read_yaml(text: str, source: str) -> dict:
    try:
        data = yaml.safe_load(text)
    except yaml.YAMLError as e:
        mark = getattr(e, "problem_mark", None)
        where = f" (line {mark.line + 1}, column {mark.column + 1})" if mark else ""
        raise ConfigError(f"{source} is not valid YAML{where}") from None
    if data is None:
        return {}
    if not isinstance(data, dict):
        raise ConfigError(f"{source} must be a YAML mapping (key: value lines)")
    return data


def load_config(path: str | Path | None = None) -> Config:
    """Load config from (in order): explicit path, $INBOXISH_CONFIG (YAML text),
    $INBOXISH_CONFIG_FILE, then the default locations. Missing = defaults.
    Raises ConfigError (never showing config values) when it is invalid."""
    data: dict | None = None
    source = "built-in defaults"
    try:
        if path:
            source = str(path)
            data = _read_yaml(Path(path).read_text(), source)
        elif os.environ.get("INBOXISH_CONFIG", "").strip():
            source = "the INBOXISH_CONFIG secret"
            data = _read_yaml(os.environ["INBOXISH_CONFIG"], source)
        elif os.environ.get("INBOXISH_CONFIG_FILE"):
            source = os.environ["INBOXISH_CONFIG_FILE"]
            data = _read_yaml(Path(source).read_text(), source)
        else:
            for p in DEFAULT_CONFIG_PATHS:
                if p.exists():
                    source = str(p)
                    data = _read_yaml(p.read_text(), source)
                    break
    except OSError as e:
        raise ConfigError(f"cannot read {source}: {e.strerror or type(e).__name__}") from None
    try:
        return Config.model_validate(data or {})
    except ValidationError as e:
        raise ConfigError(f"{source} has invalid settings:\n{_describe(e)}") from None
