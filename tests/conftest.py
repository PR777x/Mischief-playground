from __future__ import annotations

import itertools
from datetime import datetime, timedelta, timezone

import pytest

from inboxish.config import Config
from inboxish.models import Email
from inboxish.providers.fake import FakeMailProvider
from inboxish.store import Store

NOW = datetime(2026, 12, 14, 15, 0, tzinfo=timezone.utc)  # Mon 10:00 in New York
ME = "me@example.com"

_ids = itertools.count(1)


def make_email(
    sender: str = "jane@acme.example",
    subject: str = "Hello",
    body: str = "Just saying hi.",
    hours_ago: float = 1,
    sender_name: str = "",
    headers: dict | None = None,
    labels: list[str] | None = None,
    to: list[str] | None = None,
    thread_id: str | None = None,
    msg_id: str | None = None,
    now: datetime = NOW,
) -> Email:
    mid = msg_id or f"m{next(_ids)}"
    return Email(
        id=mid,
        thread_id=thread_id or f"t-{mid}",
        sender=sender,
        sender_name=sender_name,
        to=[ME] if to is None else to,
        subject=subject,
        date=now - timedelta(hours=hours_ago),
        snippet=body[:100],
        body_text=body,
        labels=list(labels if labels is not None else ["UNREAD"]),
        headers=dict(headers or {}),
    )


NEWSLETTER_HEADERS = {"list-unsubscribe": "<https://news.example/unsub>, <mailto:u@news.example>", "list-id": "<weekly.news.example>"}


@pytest.fixture
def config() -> Config:
    return Config.model_validate({"timezone": "America/New_York", "drafts": {"enabled": True}})


@pytest.fixture
def store() -> Store:
    s = Store(":memory:")
    yield s
    s.close()


@pytest.fixture
def mail() -> FakeMailProvider:
    return FakeMailProvider(address=ME, now=NOW)
