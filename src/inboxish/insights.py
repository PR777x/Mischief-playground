"""Read-only insights computed from the local Store.

Pure functions (no Gmail, no LLM) so the dashboard and the weekly digest can
share them and tests can run them against an in-memory database.
"""

from __future__ import annotations

import re
from datetime import datetime, timedelta, timezone

from .config import Config
from .models import Category
from .store import Store

_ANGLE = re.compile(r"<([^<>]+)>")


def parse_list_unsubscribe(value: str) -> tuple[str, str]:
    """Split a List-Unsubscribe header into (http_url, mailto).

    The header looks like ``<https://x.example/u?id=1>, <mailto:u@x.example>``.
    Only http(s) and mailto values are returned, so a malformed or hostile
    header can never produce e.g. a ``javascript:`` link. Either part may be "".
    """
    if not value:
        return "", ""
    parts = _ANGLE.findall(value) or [p for p in value.split(",")]
    url = mailto = ""
    for raw in parts:
        p = raw.strip()
        low = p.lower()
        if not url and (low.startswith("https://") or low.startswith("http://")) and " " not in p:
            url = p
        elif not mailto and low.startswith("mailto:") and len(p) > len("mailto:"):
            mailto = p
    return url, mailto


def unsubscribe_candidates(store: Store, config: Config, now: datetime | None = None) -> list[dict]:
    """Senders of newsletter/junk mail worth unsubscribing from.

    Looks at messages from the last ``config.unsubscribe.window_days`` days whose
    effective category (after corrections) is newsletter or junk, groups them by
    sender and keeps senders with at least ``config.unsubscribe.min_messages``
    messages, most prolific first.

    ``unread_count`` is how many arrived unread *at classification time* - it is
    a hint that you don't open them, not a live read state.

    Returns dicts with keys: sender, sender_name, count, unread_count,
    unsubscribe_url, unsubscribe_mailto, last_date (aware datetime).
    """
    now = now or datetime.now(timezone.utc)
    since = now - timedelta(days=config.unsubscribe.window_days)
    wanted = {Category.NEWSLETTER, Category.JUNK}
    groups: dict[str, dict] = {}
    # messages() is newest first, so the first message seen per sender is the latest.
    for m in store.messages(since=since, limit=1_000_000):
        if m.effective_category not in wanted or m.date > now:
            continue
        g = groups.get(m.sender)
        if g is None:
            g = groups[m.sender] = {
                "sender": m.sender,
                "sender_name": m.sender_name,
                "count": 0,
                "unread_count": 0,
                "unsubscribe_url": "",
                "unsubscribe_mailto": "",
                "last_date": m.date,
            }
        g["count"] += 1
        if m.unread_at_classify:
            g["unread_count"] += 1
        if not g["sender_name"] and m.sender_name:
            g["sender_name"] = m.sender_name
        if m.date > g["last_date"]:
            g["last_date"] = m.date
        if m.list_unsubscribe and not (g["unsubscribe_url"] and g["unsubscribe_mailto"]):
            url, mailto = parse_list_unsubscribe(m.list_unsubscribe)
            g["unsubscribe_url"] = g["unsubscribe_url"] or url
            g["unsubscribe_mailto"] = g["unsubscribe_mailto"] or mailto
    out = [g for g in groups.values() if g["count"] >= config.unsubscribe.min_messages]
    out.sort(key=lambda g: (-g["count"], -g["unread_count"], -g["last_date"].timestamp(), g["sender"]))
    return out
