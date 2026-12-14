"""Weekly newsletter roll-up: one email instead of thirty, plus a list of
senders you never read (with their unsubscribe links). Unsubscribing is
always left to you; inboxish never clicks those links."""

from __future__ import annotations

import logging
from dataclasses import dataclass, field
from datetime import date, datetime, timedelta, timezone

from .config import Config
from .llm import LLM
from .models import Category
from .providers.base import MailProvider
from .render import render
from .schedule import DIGEST_SUBJECT_PREFIX, local_now
from .store import Store, StoredMessage

log = logging.getLogger(__name__)


@dataclass
class SenderGroup:
    sender: str
    sender_name: str
    messages: list[StoredMessage]

    @property
    def display(self) -> str:
        return self.sender_name or self.sender


@dataclass
class DigestData:
    local_date: date
    groups: list[SenderGroup] = field(default_factory=list)
    total: int = 0
    overview: str = ""
    highlights: list[dict] = field(default_factory=list)
    unsubscribe: list[dict] = field(default_factory=list)
    unsubscribe_savings: int = 0
    junk_count: int = 0

    @property
    def subject(self) -> str:
        return f"{DIGEST_SUBJECT_PREFIX} - {self.local_date.strftime('%b %-d')} | {self.total} newsletter{'s' if self.total != 1 else ''}"


def build_digest(
    config: Config,
    store: Store,
    llm: LLM | None,
    now_utc: datetime | None = None,
    mail: MailProvider | None = None,
) -> DigestData:
    now_utc = now_utc or datetime.now(timezone.utc)
    week_ago = now_utc - timedelta(days=7)
    msgs = store.messages(since=week_ago, category=Category.NEWSLETTER, limit=1000)
    data = DigestData(local_date=local_now(config, now_utc).date(), total=len(msgs))
    data.junk_count = len(store.messages(since=week_ago, category=Category.JUNK, limit=5000))

    groups: dict[str, SenderGroup] = {}
    for m in msgs:
        g = groups.setdefault(m.sender, SenderGroup(m.sender, m.sender_name, []))
        g.messages.append(m)
    data.groups = sorted(groups.values(), key=lambda g: (-len(g.messages), g.display.lower()))

    if llm is not None and config.llm.enabled and msgs:
        budget_left = config.llm.monthly_budget_usd - store.spend_this_month(now_utc)
        if budget_left > 0:
            if hasattr(llm, "budget_remaining"):
                llm.budget_remaining = budget_left  # type: ignore[attr-defined]
            items = [
                {"sender": m.sender, "sender_name": m.sender_name, "subject": m.subject, "summary": m.summary}
                for m in msgs
            ]
            try:
                result = llm.digest(items)
            except Exception as e:
                log.warning("digest summary failed: %s", type(e).__name__)
                result = None
            if result:
                data.overview = result.get("overview", "")
                data.highlights = list(result.get("highlights", []))[:8]

    try:
        from .insights import monthly_savings, unsubscribe_candidates

        data.unsubscribe = unsubscribe_candidates(store, config, now=now_utc, mail=mail)[: config.unsubscribe.max_suggestions]
        data.unsubscribe_savings = monthly_savings(data.unsubscribe)
    except Exception as e:  # insights is optional for the digest
        log.warning("unsubscribe suggestions unavailable: %s", type(e).__name__)
    return data


def render_digest(config: Config, data: DigestData) -> tuple[str, str, str]:
    ctx = {"d": data, "config": config}
    return data.subject, render("digest.html.j2", config, **ctx), render("digest.txt.j2", config, **ctx)


def send_digest(
    config: Config,
    store: Store,
    mail: MailProvider,
    llm: LLM | None,
    now_utc: datetime | None = None,
    dry_run: bool = False,
) -> DigestData:
    from .schedule import mark_digest_sent

    now_utc = now_utc or datetime.now(timezone.utc)
    data = build_digest(config, store, llm, now_utc, mail=mail)
    subject, html, text = render_digest(config, data)
    if not dry_run:
        mail.ensure_labels([config.brief_label])
        mail.send_email(config.digest.to or mail.my_address(), subject, html, text, labels=[config.brief_label])
        mark_digest_sent(config, store, now_utc)
    log.info("digest %s (%d newsletters from %d senders)", "built (dry run)" if dry_run else "sent", data.total, len(data.groups))
    return data
