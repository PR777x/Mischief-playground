"""Package tracker: every shipment mentioned in your mail, latest status first.

Built from what triage already pulled out of shipping emails (carrier,
tracking number, status). No extra Gmail or Claude calls.
"""

from __future__ import annotations

import re
from dataclasses import dataclass, field
from datetime import datetime, timedelta
from urllib.parse import quote

from .store import Store, StoredMessage

WINDOW_DAYS = 45
QUIET_DAYS = 14  # no update for this long: probably arrived, or lost
DELIVERED_SHOWN_DAYS = 14

_TRACK_URLS = {
    "UPS": "https://www.ups.com/track?tracknum={}",
    "USPS": "https://tools.usps.com/go/TrackConfirmAction?tLabels={}",
    "FedEx": "https://www.fedex.com/fedextrack/?trknbr={}",
    "DHL": "https://www.dhl.com/us-en/home/tracking/tracking-express.html?submit=1&tracking-id={}",
}
_SAFE_TRACKING = re.compile(r"^[A-Za-z0-9]{6,40}$")


def tracking_url(carrier: str, number: str) -> str:
    """The carrier's own tracking page, or "" if we can't build a safe one."""
    tmpl = _TRACK_URLS.get(carrier)
    if not tmpl or not _SAFE_TRACKING.match(number or ""):
        return ""
    return tmpl.format(quote(number))


@dataclass
class Shipment:
    key: str
    carrier: str
    tracking_number: str
    status: str
    eta: str
    last: StoredMessage  # the newest email about it
    first_seen: datetime
    emails: int = 1
    tracking_link: str = ""

    @property
    def delivered(self) -> bool:
        s = self.status.lower()
        return "deliver" in s and "out for" not in s

    @property
    def merchant(self) -> str:
        return self.last.sender_name or self.last.sender


@dataclass
class PackageBoard:
    arriving: list[Shipment] = field(default_factory=list)  # on the way
    quiet: list[Shipment] = field(default_factory=list)  # no update in a while
    delivered: list[Shipment] = field(default_factory=list)

    @property
    def total(self) -> int:
        return len(self.arriving) + len(self.quiet) + len(self.delivered)


def build_board(store: Store, now: datetime, window_days: int = WINDOW_DAYS) -> PackageBoard:
    by_key: dict[str, Shipment] = {}
    msgs = sorted(store.messages(since=now - timedelta(days=window_days), limit=20_000), key=lambda m: m.date)
    for m in msgs:
        p = m.package
        if p is None:
            continue
        key = p.tracking_number or m.thread_id
        s = by_key.get(key)
        if s is None:
            by_key[key] = Shipment(key, p.carrier, p.tracking_number, p.status, p.eta, m, m.date,
                                   tracking_link=tracking_url(p.carrier, p.tracking_number))
            continue
        s.emails += 1
        s.last = m
        s.status = p.status or s.status
        s.eta = p.eta or s.eta
        s.carrier = s.carrier or p.carrier
        s.tracking_link = s.tracking_link or tracking_url(s.carrier, s.tracking_number)
    board = PackageBoard()
    for s in by_key.values():
        if s.delivered:
            if s.last.date >= now - timedelta(days=DELIVERED_SHOWN_DAYS):
                board.delivered.append(s)
        elif s.last.date < now - timedelta(days=QUIET_DAYS):
            board.quiet.append(s)
        else:
            board.arriving.append(s)
    order = {"out for delivery": 0, "delayed": 1}
    board.arriving.sort(key=lambda s: (order.get(s.status.lower(), 2), -s.last.date.timestamp()))
    board.quiet.sort(key=lambda s: -s.last.date.timestamp())
    board.delivered.sort(key=lambda s: -s.last.date.timestamp())
    return board
