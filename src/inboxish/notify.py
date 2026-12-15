"""Phone push notifications through ntfy (https://ntfy.sh, free, no account).

Install the ntfy app, subscribe to the topic set in ``notify.ntfy_topic`` and
pushes arrive on your phone. Each push is sent at most once (tracked in state).
Nothing about a push's content is ever logged: workflow logs can be public.
"""

from __future__ import annotations

import logging
import urllib.error
import urllib.request
from collections.abc import Callable
from dataclasses import dataclass
from datetime import datetime

from .config import Config
from .store import Store

log = logging.getLogger(__name__)


@dataclass
class Push:
    kind: str  # "security", "support_new", "support_overdue", "vip"
    key: str  # what makes it unique (usually a message id)
    title: str
    body: str
    click: str = ""  # opened when you tap the push (a Gmail link)
    priority: int = 3  # 1-5 (ntfy): 4 = high, 5 = urgent
    tags: str = ""  # ntfy emoji tags, e.g. "lock"


Sender = Callable[[str, dict[str, str], bytes], int]


def _http_send(url: str, headers: dict[str, str], data: bytes) -> int:
    req = urllib.request.Request(url, data=data, headers=headers, method="POST")
    with urllib.request.urlopen(req, timeout=15) as resp:  # noqa: S310 - https only (config validates)
        return resp.status


def _header_safe(text: str, limit: int) -> str:
    """HTTP headers must be one line of Latin-1; keep it short."""
    one = " ".join(text.split())[:limit]
    return one.encode("latin-1", "replace").decode("latin-1")


class Notifier:
    def __init__(self, config: Config, store: Store, *, send: Sender | None = None, dry_run: bool = False) -> None:
        self.config = config
        self.store = store
        self.dry_run = dry_run
        self._send = send or _http_send
        self.sent = 0
        self.failed = 0

    @property
    def enabled(self) -> bool:
        return self.config.notify.enabled

    def push(self, p: Push, now: datetime | None = None) -> bool:
        """Send once. Returns True if it was sent now. Without a topic set up,
        nothing is sent (the brief still lists these)."""
        if not self.enabled or self.store.was_notified(p.kind, p.key):
            return False
        if self.dry_run or self.failed >= 3:  # ntfy unreachable: don't stall the run
            return False
        n = self.config.notify
        headers = {
            "Title": _header_safe(p.title, 120),
            "Priority": str(max(1, min(5, p.priority))),
        }
        if p.tags:
            headers["Tags"] = _header_safe(p.tags, 60)
        if p.click.startswith("https://"):
            headers["Click"] = p.click
        try:
            self._send(f"{n.ntfy_server}/{n.ntfy_topic}", headers, p.body[:1000].encode("utf-8"))
        except Exception as e:  # noqa: BLE001 - a push must never break a run
            self.failed += 1
            log.warning("push notification failed (%s)", type(e).__name__)
            return False
        self.store.mark_notified(p.kind, p.key, now)
        self.sent += 1
        return True


def sender_label(name: str, address: str) -> str:
    return name.strip() or address
