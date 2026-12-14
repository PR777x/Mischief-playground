"""Read-only insights computed from the local Store.

Pure functions (no Gmail, no LLM) so the dashboard and the weekly digest can
share them and tests can run them against an in-memory database.
"""

from __future__ import annotations

import logging
import re
from collections import Counter
from datetime import datetime, timedelta, timezone

from .config import Config
from .models import Category
from .providers.base import MailProvider
from .store import Store

log = logging.getLogger(__name__)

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


def unsubscribe_candidates(
    store: Store,
    config: Config,
    now: datetime | None = None,
    mail: MailProvider | None = None,
    check_opens: bool | None = None,
) -> list[dict]:
    """Senders of newsletter/junk mail worth unsubscribing from, best first.

    Looks at messages from the last ``config.unsubscribe.window_days`` days whose
    effective category (after corrections) is newsletter or junk, groups them by
    sender and keeps senders with at least ``config.unsubscribe.min_messages``
    messages. Senders you muted or listed in ``unsubscribe.keep`` are left out,
    and so are senders you chose to Keep, until ``unsubscribe.recheck_days``
    later: then they come back first, marked ``recheck`` ("check again").

    With ``mail`` (and ``check_opens``), Gmail is asked how many of each top
    sender's emails are still unread, so "opened 0 of 18" is the live state. The
    ranking puts frequent senders you never open first.

    Returns dicts with keys: sender, sender_name, count, per_month, unread_count,
    opened, checked_total (None if Gmail wasn't asked), tag, one_click,
    unsubscribe_url, unsubscribe_mailto, last_date (aware datetime), score,
    recheck (bool) and kept_at (when you last kept them, or None).
    """
    now = now or datetime.now(timezone.utc)
    ucfg = config.unsubscribe
    since = now - timedelta(days=ucfg.window_days)
    wanted = {Category.NEWSLETTER, Category.JUNK}
    muted = store.muted_senders()
    kept = store.kept_senders()
    recheck_before = now - timedelta(days=ucfg.recheck_days)
    groups: dict[str, dict] = {}
    tag_counts: dict[str, Counter] = {}
    # messages() is newest first, so the first message seen per sender is the latest.
    for m in store.messages(since=since, limit=1_000_000):
        if m.effective_category not in wanted or m.date > now:
            continue
        if m.sender in muted or ucfg.keeps(m.sender):
            continue
        if m.sender in kept and kept[m.sender] > recheck_before:
            continue
        g = groups.get(m.sender)
        if g is None:
            g = groups[m.sender] = {
                "sender": m.sender,
                "sender_name": m.sender_name,
                "count": 0,
                "unread_count": 0,
                "opened": None,
                "checked_total": None,
                "tag": "",
                "one_click": False,
                "unsubscribe_url": "",
                "unsubscribe_mailto": "",
                "last_date": m.date,
                "kept_at": kept.get(m.sender),
                "recheck": m.sender in kept,
            }
        g["count"] += 1
        if m.unread_at_classify:
            g["unread_count"] += 1
        if not g["sender_name"] and m.sender_name:
            g["sender_name"] = m.sender_name
        if m.date > g["last_date"]:
            g["last_date"] = m.date
        tag_counts.setdefault(m.sender, Counter()).update(m.tags)
        if m.list_unsubscribe and not (g["unsubscribe_url"] and g["unsubscribe_mailto"]):
            url, mailto = parse_list_unsubscribe(m.list_unsubscribe)
            if url and not g["unsubscribe_url"]:
                g["unsubscribe_url"] = url
                g["one_click"] = bool(m.one_click) and url.lower().startswith("https://")
            g["unsubscribe_mailto"] = g["unsubscribe_mailto"] or mailto
    out = [g for g in groups.values() if g["count"] >= ucfg.min_messages]
    for g in out:
        g["per_month"] = max(1, round(g["count"] * 30 / max(1, ucfg.window_days)))
        common = tag_counts.get(g["sender"], Counter()).most_common(1)
        g["tag"] = common[0][0] if common else ""

    if check_opens is None:
        check_opens = ucfg.check_opens
    if mail is not None and check_opens and out:
        # Ask Gmail about the most prolific senders only: two cheap searches each.
        out.sort(key=lambda g: -g["count"])
        for g in out[: ucfg.max_suggestions * 2]:
            _check_opens(mail, g, ucfg.window_days)

    for g in out:
        g["score"] = _score(g)
    out.sort(key=lambda g: (not g["recheck"], -g["score"], -g["count"], -g["last_date"].timestamp(), g["sender"]))
    return out


def kept_senders(store: Store, config: Config, now: datetime | None = None) -> list[dict]:
    """Senders you chose to Keep, newest first: sender, kept_at, recheck_on, due."""
    now = now or datetime.now(timezone.utc)
    days = timedelta(days=config.unsubscribe.recheck_days)
    out = [
        {"sender": s, "kept_at": t, "recheck_on": t + days, "due": t + days <= now}
        for s, t in store.kept_senders().items()
    ]
    out.sort(key=lambda k: (-k["kept_at"].timestamp(), k["sender"]))
    return out


def top_senders(
    store: Store,
    config: Config,
    days: int = 90,
    by: str = "sender",
    limit: int = 50,
    now: datetime | None = None,
) -> list[dict]:
    """Who emails you the most in the last ``days`` days (every category).

    ``by`` is "sender" (one row per address) or "domain" (one row per company).
    Returns dicts with keys: key, sender_name, count, per_month, unread_count,
    category (most common), tag (most common), last_date, senders (addresses
    seen), unsubscribe_url, unsubscribe_mailto, one_click, muted, kept, vip.
    """
    now = now or datetime.now(timezone.utc)
    days = max(1, int(days))
    since = now - timedelta(days=days)
    muted = store.muted_senders()
    kept = store.kept_senders()
    groups: dict[str, dict] = {}
    cats: dict[str, Counter] = {}
    tags: dict[str, Counter] = {}
    for m in store.messages(since=since, limit=1_000_000):
        if m.date > now:
            continue
        key = (m.sender.rsplit("@", 1)[-1] if by == "domain" else m.sender) or m.sender
        g = groups.get(key)
        if g is None:
            g = groups[key] = {
                "key": key,
                "sender_name": m.sender_name,
                "count": 0,
                "unread_count": 0,
                "last_date": m.date,
                "senders": set(),
                "unsubscribe_url": "",
                "unsubscribe_mailto": "",
                "one_click": False,
            }
        g["count"] += 1
        g["senders"].add(m.sender)
        if m.unread_at_classify:
            g["unread_count"] += 1
        if not g["sender_name"] and m.sender_name:
            g["sender_name"] = m.sender_name
        if m.date > g["last_date"]:
            g["last_date"] = m.date
        cats.setdefault(key, Counter())[m.effective_category.value] += 1
        tags.setdefault(key, Counter()).update(m.tags)
        if m.list_unsubscribe and not g["unsubscribe_url"]:
            url, mailto = parse_list_unsubscribe(m.list_unsubscribe)
            if url:
                g["unsubscribe_url"] = url
                g["one_click"] = bool(m.one_click) and url.lower().startswith("https://")
            g["unsubscribe_mailto"] = g["unsubscribe_mailto"] or mailto
    out = sorted(groups.values(), key=lambda g: (-g["count"], -g["last_date"].timestamp(), g["key"]))[: max(1, limit)]
    for g in out:
        g["per_month"] = round(g["count"] * 30 / days, 1)
        g["category"] = cats[g["key"]].most_common(1)[0][0]
        common = tags.get(g["key"], Counter()).most_common(1)
        g["tag"] = common[0][0] if common else ""
        addrs = g["senders"]
        g["muted"] = bool(addrs) and addrs <= muted
        g["kept"] = any(a in kept for a in addrs)
        g["vip"] = any(config.is_vip(a) for a in addrs)
        g["senders"] = sorted(addrs)
    return out


def _check_opens(mail: MailProvider, g: dict, window_days: int) -> None:
    from .cleanup import safe_address

    addr = safe_address(g["sender"])
    if addr is None:
        return
    base = f"from:{addr} newer_than:{int(window_days)}d"
    try:
        total = len(mail.search_ids(base, 500))
        unread = len(mail.search_ids(base + " is:unread", 500))
    except Exception as e:
        log.debug("open check failed: %s", type(e).__name__)
        return
    if total:
        g["checked_total"] = total
        g["opened"] = max(0, total - unread)


def _score(g: dict) -> float:
    """Emails a month you'd lose by unsubscribing, weighted towards ones you don't open."""
    if g["checked_total"]:
        ignored = 1 - g["opened"] / g["checked_total"]
    else:
        ignored = g["unread_count"] / g["count"] if g["count"] else 0
    return g["per_month"] * (0.25 + 0.75 * ignored)


def monthly_savings(candidates: list[dict]) -> int:
    """Roughly how many emails a month unsubscribing from all of these would save."""
    return sum(int(c.get("per_month", 0)) for c in candidates)
