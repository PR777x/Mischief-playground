"""The morning brief: what needs you, today's calendar, deadlines,
packages, and a skim of FYI mail. Built from the local state (no LLM call
needed: summaries were written when each message was triaged)."""

from __future__ import annotations

import logging
from dataclasses import dataclass, field
from datetime import date, datetime, timedelta, timezone

from .config import Config
from .models import CATEGORY_ORDER, CalendarEvent, Category
from .providers.base import CalendarProvider, MailProvider
from .render import render
from .schedule import BRIEF_SUBJECT_PREFIX, local_now, tz
from .store import Store, StoredMessage

log = logging.getLogger(__name__)


@dataclass
class DeadlineItem:
    due: date
    description: str
    message: StoredMessage
    days_left: int = 0


@dataclass
class PackageItem:
    carrier: str
    tracking_number: str
    status: str
    eta: str
    message: StoredMessage


@dataclass
class BriefData:
    generated_at: datetime
    local_date: date
    greeting: str
    needs_reply: list[StoredMessage] = field(default_factory=list)
    needs_me_other: list[StoredMessage] = field(default_factory=list)
    events: list[CalendarEvent] = field(default_factory=list)
    calendar_error: str = ""
    deadlines: list[DeadlineItem] = field(default_factory=list)
    packages: list[PackageItem] = field(default_factory=list)
    security: list[StoredMessage] = field(default_factory=list)
    support: list[dict] = field(default_factory=list)  # open support mail, with "overdue"
    waiting: list[dict] = field(default_factory=list)  # your sent mail with no reply yet
    fyi: list[StoredMessage] = field(default_factory=list)
    fyi_total: int = 0
    counts: dict[str, int] = field(default_factory=dict)
    archived: int = 0
    drafted: int = 0
    spend_month: float = 0.0
    budget: float = 0.0
    timezone: str = "UTC"

    @property
    def subject(self) -> str:
        n = len(self.needs_reply)
        bits = [f"{BRIEF_SUBJECT_PREFIX} - {self.local_date.strftime('%a %b %-d')}"]
        if n:
            bits.append(f"{n} to reply")
        if self.events:
            bits.append(f"{len(self.events)} event{'s' if len(self.events) != 1 else ''}")
        return " | ".join(bits)

    @property
    def is_quiet(self) -> bool:
        return not (self.needs_reply or self.needs_me_other or self.events or self.deadlines or self.packages or self.fyi
                    or self.security or self.support or self.waiting)


def _greeting(hour: int) -> str:
    if hour < 12:
        return "Good morning"
    if hour < 18:
        return "Good afternoon"
    return "Good evening"


def build_brief(
    config: Config,
    store: Store,
    mail: MailProvider | None,
    calendar: CalendarProvider | None,
    now_utc: datetime | None = None,
) -> BriefData:
    now_utc = now_utc or datetime.now(timezone.utc)
    local = local_now(config, now_utc)
    zone = tz(config)
    data = BriefData(
        generated_at=now_utc,
        local_date=local.date(),
        greeting=_greeting(local.hour),
        budget=config.llm.monthly_budget_usd,
        spend_month=store.spend_this_month(now_utc),
        timezone=config.timezone,
    )
    window_start = now_utc - timedelta(hours=config.brief.lookback_hours)

    # --- Needs me: look back 3 days so a busy day doesn't bury things ---------
    for m in store.messages(since=now_utc - timedelta(days=3), category=Category.NEEDS_ME, limit=100):
        replied = False
        if mail is not None:
            try:
                replied = mail.thread_has_reply_from_me(m.thread_id, m.date)
            except Exception:
                replied = False
        if replied:
            continue
        (data.needs_reply if m.needs_reply else data.needs_me_other).append(m)
    data.needs_reply = data.needs_reply[:15]
    data.needs_me_other = data.needs_me_other[:10]

    # --- Calendar ---------------------------------------------------------------
    if calendar is not None and config.brief.include_calendar:
        day_start = local.replace(hour=0, minute=0, second=0, microsecond=0)
        try:
            data.events = calendar.events_between(day_start, day_start + timedelta(days=1))
        except Exception as e:
            data.calendar_error = f"Couldn't load your calendar ({type(e).__name__})."
            log.warning("calendar fetch failed: %s", type(e).__name__)

    # --- Deadlines in the next 7 days (from the last 30 days of mail) -----------
    today = local.date()
    seen: set[tuple[str, str]] = set()
    for m in store.messages(since=now_utc - timedelta(days=30), limit=2000):
        if m.effective_category in (Category.JUNK, Category.NEWSLETTER):
            continue
        for d in m.deadlines:
            due = d.due_date()
            if due is None or not (today <= due <= today + timedelta(days=7)):
                continue
            key = (m.thread_id, d.due)
            if key in seen:
                continue
            seen.add(key)
            data.deadlines.append(DeadlineItem(due, d.description, m, (due - today).days))
    data.deadlines.sort(key=lambda x: x.due)

    # --- Packages: latest status per tracking number / thread, last 10 days -----
    latest: dict[str, PackageItem] = {}
    for m in sorted(store.messages(since=now_utc - timedelta(days=10), limit=2000), key=lambda m: m.date):
        p = m.package
        if p is None:
            continue
        key = p.tracking_number or m.thread_id
        latest[key] = PackageItem(p.carrier, p.tracking_number, p.status, p.eta, m)
    for item in latest.values():
        delivered = "deliver" in item.status.lower() and "out for" not in item.status.lower()
        # Show undelivered packages, and ones delivered since the last brief
        if not delivered or item.message.date >= window_start:
            data.packages.append(item)
    data.packages.sort(key=lambda p: (("out for" not in p.status.lower()), -p.message.date.timestamp()))
    data.packages = data.packages[:10]

    # --- Security alerts since the last brief -------------------------------------
    for mid in store.notified_since("security_seen", window_start)[:10]:
        m = store.get_message(mid)
        if m is not None:
            data.security.append(m)

    # --- Support mail still open, and sent mail nobody has answered -------------
    from .support import is_overdue

    for item in store.support_items(("open",), since=now_utc - timedelta(days=14), limit=20):
        item["overdue"] = is_overdue(item, config, now_utc)
        item["gmail_url"] = f"https://mail.google.com/mail/u/0/#all/{item['thread_id']}"
        data.support.append(item)
    data.support.sort(key=lambda i: (not i["overdue"], i["received_at"]))
    for item in store.sent_items(("waiting",), limit=15):
        item["days"] = max(0, (now_utc - item["sent_at"]).days)
        item["gmail_url"] = f"https://mail.google.com/mail/u/0/#all/{item['thread_id']}"
        data.waiting.append(item)

    # --- FYI skim + counts -----------------------------------------------------------
    fyi = store.messages(since=window_start, category=Category.FYI, limit=200)
    data.fyi_total = len(fyi)
    data.fyi = [m for m in fyi if m.summary][: config.brief.max_fyi] or fyi[: config.brief.max_fyi]
    counts = store.category_counts(window_start)
    data.counts = {c.value: counts.get(c.value, 0) for c in CATEGORY_ORDER}
    for r in store.runs(limit=200):
        started = datetime.fromisoformat(r["started_at"])
        if started >= window_start:
            data.archived += r["archived"] or 0
            data.drafted += r["drafted"] or 0
    _ = zone
    return data


def render_brief(config: Config, data: BriefData) -> tuple[str, str, str]:
    """Return (subject, html, text)."""
    ctx = {"b": data, "config": config, "categories": CATEGORY_ORDER, "fyi_label": config.label_for(Category.FYI)}
    return data.subject, render("brief.html.j2", config, **ctx), render("brief.txt.j2", config, **ctx)


def send_brief(
    config: Config,
    store: Store,
    mail: MailProvider,
    calendar: CalendarProvider | None,
    now_utc: datetime | None = None,
    dry_run: bool = False,
) -> BriefData:
    from .schedule import mark_brief_sent

    now_utc = now_utc or datetime.now(timezone.utc)
    data = build_brief(config, store, mail, calendar, now_utc)
    subject, html, text = render_brief(config, data)
    to = config.brief.to or mail.my_address()
    if not dry_run:
        mail.ensure_labels([config.brief_label])
        mail.send_email(to, subject, html, text, labels=[config.brief_label])
        mark_brief_sent(config, store, now_utc)
    log.info("brief %s (%d to reply, %d events, %d deadlines, %d packages)",
             "built (dry run)" if dry_run else "sent", len(data.needs_reply), len(data.events),
             len(data.deadlines), len(data.packages))
    return data
