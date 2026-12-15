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


# Gmail reports "too many requests" as HTTP 403 with one of these reasons
# (other 403s, like a missing permission, are real errors and aren't retried).
RATE_LIMIT_REASONS = ("ratelimitexceeded", "userratelimitexceeded", "quotaexceeded")


def describe_error(exc: BaseException) -> str:
    """The exception type, plus the HTTP status and Google's reason code for API
    errors ("HttpError 400 invalidArgument"). Never the message text, which can
    quote email content."""
    if not isinstance(exc, HttpError):
        return type(exc).__name__
    out = f"HttpError {http_status(exc) or '?'}"
    try:
        import json

        err = json.loads((getattr(exc, "content", b"") or b"{}").decode("utf-8", "replace")).get("error", {})
        reasons = [e.get("reason") for e in err.get("errors", []) if isinstance(e, dict)]
        reason = next((r for r in reasons if r), None) or err.get("status")
        if isinstance(reason, str) and reason.replace("_", "").isalnum() and len(reason) < 40:
            out += f" {reason}"
    except Exception:  # noqa: BLE001
        pass
    return out


def is_rate_limited(exc: HttpError) -> bool:
    status = http_status(exc)
    if status == 429:
        return True
    if status != 403:
        return False
    text = ""
    try:
        text = (getattr(exc, "content", b"") or b"").decode("utf-8", "replace")
    except Exception:  # noqa: BLE001
        pass
    text = (text + " " + str(getattr(exc, "reason", "") or "")).lower().replace("_", "")
    return any(r in text for r in RATE_LIMIT_REASONS)


def execute_with_retry(
    request: Any,
    *,
    sleep: Callable[[float], None] = time.sleep,
    max_tries: int = DEFAULT_MAX_TRIES,
    base_delay: float = 1.0,
) -> Any:
    """Call ``request.execute()``, retrying rate-limit / transient server errors.

    Retries on HTTP 429, 500, 502, 503 and 504 with exponential backoff
    (base_delay, 2*base_delay, ...) up to ``max_tries`` attempts in total.
    Gmail's 403 "rate limit exceeded" is retried too, with two extra tries and
    twice the wait. Any other error (e.g. 404) is raised immediately.
    """
    attempt = 0
    while True:
        attempt += 1
        try:
            return request.execute()
        except HttpError as exc:
            status = http_status(exc)
            limited = status == 403 and is_rate_limited(exc)  # Gmail's "slow down"
            tries = max_tries + 2 if limited else max_tries
            if not (limited or status in RETRYABLE_STATUSES) or attempt >= tries:
                raise
            delay = base_delay * (2 ** (attempt - 1)) * (2 if limited else 1)
            log.warning("Google API returned HTTP %s; retrying in %.1fs (attempt %d/%d)", status, delay, attempt, tries)
            sleep(delay)
