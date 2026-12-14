"""One-click unsubscribe (RFC 8058), used only when you press the button in
the dashboard.

Senders that support it put two headers on their mail:

    List-Unsubscribe: <https://example.com/unsub?id=...>
    List-Unsubscribe-Post: List-Unsubscribe=One-Click

and promise that a POST of ``List-Unsubscribe=One-Click`` to that link
unsubscribes you, with no page to click through. This is the same thing Gmail's
own "Unsubscribe" button does.

The link comes from an email, so it is treated as untrusted: https only, no
redirects, and never an address on your own network (a hostile email can't
make your PC poke your router).
"""

from __future__ import annotations

import ipaddress
import socket
import urllib.error
import urllib.request
from urllib.parse import urlsplit

TIMEOUT_SECONDS = 10


class UnsubscribeError(Exception):
    """A one-click unsubscribe that didn't happen; the message is safe to show."""


def _public_host(host: str) -> bool:
    try:
        infos = socket.getaddrinfo(host, 443, proto=socket.IPPROTO_TCP)
    except OSError:
        return False
    if not infos:
        return False
    for info in infos:
        ip = ipaddress.ip_address(info[4][0])
        if not ip.is_global or ip.is_multicast:
            return False
    return True


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):  # noqa: D401 - urllib hook
        return None  # don't follow; urllib then raises HTTPError for the 3xx


def one_click_unsubscribe(url: str, *, opener=None, check_host=_public_host) -> int:
    """POST the one-click unsubscribe. Returns the HTTP status (2xx or 3xx).
    Raises UnsubscribeError if it clearly failed."""
    parts = urlsplit(url or "")
    if parts.scheme.lower() != "https" or not parts.hostname:
        raise UnsubscribeError("this sender's unsubscribe link isn't a secure (https) link")
    if not check_host(parts.hostname):
        raise UnsubscribeError("this sender's unsubscribe link doesn't point to a public website")
    req = urllib.request.Request(
        url,
        data=b"List-Unsubscribe=One-Click",
        method="POST",
        headers={"Content-Type": "application/x-www-form-urlencoded", "User-Agent": "inboxish"},
    )
    opener = opener or urllib.request.build_opener(_NoRedirect)
    try:
        with opener.open(req, timeout=TIMEOUT_SECONDS) as resp:
            status = int(getattr(resp, "status", 200))
    except urllib.error.HTTPError as e:
        if 300 <= e.code < 400:
            return e.code  # accepted, but wants to show a page; usually done
        raise UnsubscribeError(f"the sender's site answered with an error (HTTP {e.code})") from None
    except (urllib.error.URLError, OSError, ValueError):
        raise UnsubscribeError("couldn't reach the sender's site") from None
    if status >= 400:
        raise UnsubscribeError(f"the sender's site answered with an error (HTTP {status})")
    return status
