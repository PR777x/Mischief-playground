"""Real Google Calendar implementation of :class:`~inboxish.providers.base.CalendarProvider`."""

from __future__ import annotations

import logging
import time
from collections.abc import Callable
from datetime import UTC, date, datetime
from datetime import time as dtime
from typing import Any

from ..models import CalendarEvent
from ._google import DEFAULT_MAX_TRIES, execute_with_retry

log = logging.getLogger(__name__)


def _aware(dt: datetime) -> datetime:
    return dt if dt.tzinfo else dt.replace(tzinfo=UTC)


def _rfc3339(dt: datetime) -> str:
    return _aware(dt).isoformat()


def _parse_when(when: dict[str, Any]) -> tuple[datetime, bool] | None:
    """Return (aware datetime, all_day) for an event start/end object."""
    if when.get("dateTime"):
        value = str(when["dateTime"])
        if value.endswith("Z"):
            value = value[:-1] + "+00:00"
        return _aware(datetime.fromisoformat(value)), False
    if when.get("date"):
        d = date.fromisoformat(str(when["date"]))
        return datetime.combine(d, dtime.min, tzinfo=UTC), True
    return None


def _declined_by_me(event: dict[str, Any]) -> bool:
    return any(a.get("self") and a.get("responseStatus") == "declined" for a in event.get("attendees") or [])


class GoogleCalendarProvider:
    """CalendarProvider backed by the Google Calendar API (v3), primary calendar only.

    Pass either ``credentials`` or a pre-built ``service`` (for tests).
    Cancelled events and events you declined are skipped; all-day events are
    returned at midnight UTC with ``all_day=True``.
    """

    def __init__(
        self,
        credentials: Any = None,
        service: Any = None,
        *,
        calendar_id: str = "primary",
        sleep: Callable[[float], None] = time.sleep,
        max_tries: int = DEFAULT_MAX_TRIES,
    ) -> None:
        if service is None:
            if credentials is None:
                raise ValueError("GoogleCalendarProvider needs either credentials or a service")
            from googleapiclient.discovery import build

            service = build("calendar", "v3", credentials=credentials, cache_discovery=False)
        self._service = service
        self._calendar_id = calendar_id
        self._sleep = sleep
        self._max_tries = max_tries

    def events_between(self, start: datetime, end: datetime) -> list[CalendarEvent]:
        out: list[CalendarEvent] = []
        page_token: str | None = None
        while True:
            kwargs: dict[str, Any] = {
                "calendarId": self._calendar_id,
                "timeMin": _rfc3339(start),
                "timeMax": _rfc3339(end),
                "singleEvents": True,
                "orderBy": "startTime",
                "maxResults": 250,
            }
            if page_token:
                kwargs["pageToken"] = page_token
            resp = execute_with_retry(
                self._service.events().list(**kwargs), sleep=self._sleep, max_tries=self._max_tries
            )
            for item in resp.get("items", []) or []:
                ev = self._convert(item)
                if ev is not None:
                    out.append(ev)
            page_token = resp.get("nextPageToken")
            if not page_token:
                break
        out.sort(key=lambda e: e.start)
        log.debug("fetched %d calendar events", len(out))
        return out

    @staticmethod
    def _convert(item: dict[str, Any]) -> CalendarEvent | None:
        if item.get("status") == "cancelled" or _declined_by_me(item):
            return None
        start = _parse_when(item.get("start") or {})
        if start is None:
            return None
        end = _parse_when(item.get("end") or {})
        start_dt, all_day = start
        end_dt = end[0] if end else start_dt
        return CalendarEvent(
            title=item.get("summary") or "(no title)",
            start=start_dt,
            end=end_dt,
            all_day=all_day,
            location=item.get("location") or "",
            link=item.get("hangoutLink") or item.get("htmlLink") or "",
        )
