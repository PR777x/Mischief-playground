"""When is the morning brief / weekly digest due?

Rather than separate cron schedules (which GitHub runs in UTC and which
drift with daylight saving), every triage run asks "is the brief due?".
The answer is DST-safe because it's computed in your configured timezone.
Double-sends are prevented twice over: a date stamp in state AND a check
for an already-sent brief in Gmail (in case the state was lost).
"""

from __future__ import annotations

from datetime import datetime, time
from zoneinfo import ZoneInfo

from .config import Config
from .providers.base import MailProvider
from .store import Store

WEEKDAYS = ["monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"]

BRIEF_SUBJECT_PREFIX = "Your inbox brief"
DIGEST_SUBJECT_PREFIX = "Weekly newsletter digest"


def tz(config: Config) -> ZoneInfo:
    return ZoneInfo(config.timezone)


def parse_hhmm(s: str) -> time:
    hh, _, mm = s.strip().partition(":")
    return time(int(hh), int(mm or 0))


def local_now(config: Config, now_utc: datetime) -> datetime:
    return now_utc.astimezone(tz(config))


def _already_sent_today(config: Config, mail: MailProvider, local: datetime, subject_prefix: str, days: int = 1) -> bool:
    try:
        ids = mail.list_ids_with_label(config.brief_label, newer_than_days=days + 1, max_results=20)
    except Exception:
        return False
    for mid in ids:
        try:
            e = mail.get_message(mid)
        except Exception:
            continue
        if e.subject.startswith(subject_prefix) and e.date.astimezone(local.tzinfo).date() == local.date():
            return True
    return False


def brief_due(config: Config, store: Store, mail: MailProvider, now_utc: datetime) -> bool:
    if not config.brief.enabled:
        return False
    local = local_now(config, now_utc)
    if local.time() < parse_hhmm(config.brief.time):
        return False
    today = local.date().isoformat()
    if store.get("last_brief_date") == today:
        return False
    if _already_sent_today(config, mail, local, BRIEF_SUBJECT_PREFIX):
        store.set("last_brief_date", today)
        return False
    return True


def digest_due(config: Config, store: Store, mail: MailProvider, now_utc: datetime) -> bool:
    if not config.digest.enabled:
        return False
    local = local_now(config, now_utc)
    if WEEKDAYS[local.weekday()] != config.digest.day:
        return False
    if local.time() < parse_hhmm(config.digest.time):
        return False
    week = f"{local.isocalendar().year}-W{local.isocalendar().week:02d}"
    if store.get("last_digest_week") == week:
        return False
    if _already_sent_today(config, mail, local, DIGEST_SUBJECT_PREFIX):
        store.set("last_digest_week", week)
        return False
    return True


def mark_brief_sent(config: Config, store: Store, now_utc: datetime) -> None:
    store.set("last_brief_date", local_now(config, now_utc).date().isoformat())


def mark_digest_sent(config: Config, store: Store, now_utc: datetime) -> None:
    local = local_now(config, now_utc)
    store.set("last_digest_week", f"{local.isocalendar().year}-W{local.isocalendar().week:02d}")


def _week(local: datetime) -> str:
    return f"{local.isocalendar().year}-W{local.isocalendar().week:02d}"


def weekly_archive_due(config: Config, store: Store, now_utc: datetime) -> bool:
    wa = config.weekly_archive
    if not wa.enabled or not wa.labels:
        return False
    local = local_now(config, now_utc)
    if WEEKDAYS[local.weekday()] != wa.day or local.time() < parse_hhmm(wa.time):
        return False
    return store.get("last_weekly_archive_week") != _week(local)


def mark_weekly_archive_done(config: Config, store: Store, now_utc: datetime) -> None:
    store.set("last_weekly_archive_week", _week(local_now(config, now_utc)))
