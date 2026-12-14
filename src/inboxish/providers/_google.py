"""Small helpers shared by the Google API providers (Gmail, Calendar)."""

from __future__ import annotations

import logging
import time
from collections.abc import Callable
from typing import Any

from googleapiclient.errors import HttpError

log = logging.getLogger(__name__)

RETRYABLE_STATUSES = frozenset({429, 500, 502, 503, 504})
DEFAULT_MAX_TRIES = 4


def http_status(exc: HttpError) -> int | None:
    """Best-effort HTTP status code of a googleapiclient HttpError."""
    status = getattr(getattr(exc, "resp", None), "status", None)
    try:
        return int(status) if status is not None else None
    except (TypeError, ValueError):
        return None


def execute_with_retry(
    request: Any,
    *,
    sleep: Callable[[float], None] = time.sleep,
    max_tries: int = DEFAULT_MAX_TRIES,
    base_delay: float = 1.0,
) -> Any:
    """Call ``request.execute()``, retrying rate-limit / transient server errors.

    Retries on HTTP 429, 500, 502, 503 and 504 with exponential backoff
    (base_delay, 2*base_delay, 4*base_delay, ...) up to ``max_tries`` attempts
    in total. Any other error (e.g. 404) is raised immediately.
    """
    attempt = 0
    while True:
        attempt += 1
        try:
            return request.execute()
        except HttpError as exc:
            status = http_status(exc)
            if status not in RETRYABLE_STATUSES or attempt >= max_tries:
                raise
            delay = base_delay * (2 ** (attempt - 1))
            log.warning("Google API returned HTTP %s; retrying in %.1fs (attempt %d/%d)", status, delay, attempt, max_tries)
            sleep(delay)
