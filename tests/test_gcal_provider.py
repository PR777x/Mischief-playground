from __future__ import annotations

from datetime import UTC, datetime, timedelta

import pytest
from google_fakes import FakeCalendarService, http_error

from inboxish.providers.base import CalendarProvider
from inboxish.providers.gcal import GoogleCalendarProvider

START = datetime(2026, 12, 14, 0, 0, tzinfo=UTC)
END = START + timedelta(days=1)


def make() -> tuple[GoogleCalendarProvider, FakeCalendarService, list[float]]:
    svc = FakeCalendarService()
    sleeps: list[float] = []
    return GoogleCalendarProvider(service=svc, sleep=sleeps.append), svc, sleeps


def test_satisfies_protocol() -> None:
    p, _, _ = make()
    assert isinstance(p, CalendarProvider)


def test_requires_credentials_or_service() -> None:
    with pytest.raises(ValueError):
        GoogleCalendarProvider()


def test_events_between_filters_and_converts() -> None:
    p, svc, _ = make()
    svc.pages = [
        {
            "items": [
                {
                    "summary": "Standup",
                    "start": {"dateTime": "2026-12-14T09:00:00-05:00"},
                    "end": {"dateTime": "2026-12-14T09:15:00-05:00"},
                    "hangoutLink": "https://meet.google.com/abc",
                    "htmlLink": "https://calendar.google.com/e1",
                    "location": "Room 1",
                },
                {
                    "summary": "Cancelled thing",
                    "status": "cancelled",
                    "start": {"dateTime": "2026-12-14T10:00:00Z"},
                    "end": {"dateTime": "2026-12-14T11:00:00Z"},
                },
                {
                    "summary": "Declined",
                    "start": {"dateTime": "2026-12-14T12:00:00Z"},
                    "end": {"dateTime": "2026-12-14T13:00:00Z"},
                    "attendees": [
                        {"email": "boss@x.org", "responseStatus": "accepted"},
                        {"email": "me@x.org", "self": True, "responseStatus": "declined"},
                    ],
                },
            ],
            "nextPageToken": "1",
        },
        {
            "items": [
                {
                    "summary": "Holiday",
                    "start": {"date": "2026-12-14"},
                    "end": {"date": "2026-12-15"},
                    "htmlLink": "https://calendar.google.com/e2",
                },
                {
                    "start": {"dateTime": "2026-12-14T16:00:00Z"},
                    "end": {"dateTime": "2026-12-14T17:00:00Z"},
                    "attendees": [
                        {"email": "other@x.org", "responseStatus": "declined"},
                        {"email": "me@x.org", "self": True, "responseStatus": "accepted"},
                    ],
                },
            ]
        },
    ]
    events = p.events_between(START, END)
    assert [e.title for e in events] == ["Holiday", "Standup", "(no title)"]

    holiday, standup, untitled = events
    assert holiday.all_day is True
    assert holiday.start == START and holiday.end == END
    assert holiday.start.tzinfo is not None
    assert holiday.link == "https://calendar.google.com/e2"

    assert standup.all_day is False
    assert standup.start == datetime(2026, 12, 14, 14, 0, tzinfo=UTC)
    assert standup.end - standup.start == timedelta(minutes=15)
    assert standup.link == "https://meet.google.com/abc"
    assert standup.location == "Room 1"
    assert untitled.start.tzinfo is not None

    calls = svc.calls_to("events.list")
    assert len(calls) == 2
    first = calls[0]
    assert first["calendarId"] == "primary"
    assert first["singleEvents"] is True and first["orderBy"] == "startTime"
    assert first["timeMin"] == "2026-12-14T00:00:00+00:00"
    assert first["timeMax"] == "2026-12-15T00:00:00+00:00"
    assert calls[1]["pageToken"] == "1"


def test_naive_datetimes_treated_as_utc() -> None:
    p, svc, _ = make()
    p.events_between(datetime(2026, 12, 14), datetime(2026, 12, 15))
    assert svc.calls_to("events.list")[0]["timeMin"] == "2026-12-14T00:00:00+00:00"


def test_retries_rate_limit() -> None:
    p, svc, sleeps = make()
    svc.errors["events.list"].append(http_error(429))
    svc.pages = [{"items": [{"summary": "x", "start": {"dateTime": "2026-12-14T01:00:00Z"}, "end": {"dateTime": "2026-12-14T02:00:00Z"}}]}]
    assert [e.title for e in p.events_between(START, END)] == ["x"]
    assert sleeps == [1.0]
