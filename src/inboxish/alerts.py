"""Security alerts: new sign-ins, password changes, unusual activity.

Detected by sender and subject (free, no Claude), or by a tag such as
"Account Security". One-time codes you asked for are not alerts: you're
already looking at the screen that sent them.
"""

from __future__ import annotations

import re
from collections.abc import Iterable

from .config import Config
from .models import Email

_SECURITY_SENDERS = re.compile(
    r"(@accounts\.google\.com$|@accountprotection\.microsoft\.com$|@id\.apple\.com$|@email\.apple\.com$"
    r"|^security@|^account-security|security-noreply|^no-?reply-security|^securityalert|@security\.)",
    re.I,
)

_ALERT_SUBJECT = re.compile(
    r"(new sign-?in|sign-?in (attempt|alert|from|on)|signed in|new log-?in|log-?in (attempt|alert|from)"
    r"|new device|password (was |has been )?(changed|reset|updated)|reset your password|password reset"
    r"|security (alert|notice|warning|issue)|unusual (activity|sign-?in|log-?in)|suspicious"
    r"|someone (tried|has|may)|account (was |has been )?(locked|compromised|accessed|disabled|suspended)"
    r"|recovery (email|phone)|2-step verification (was |has been )?(turned off|disabled|changed)"
    r"|two-factor (authentication )?(was |has been )?(turned off|disabled|changed)|critical security)",
    re.I,
)

_CODE = re.compile(
    r"((verification|security|one[- ]time|log-?in|sign-?in|confirmation|access) (code|pin)|your code\b|\botp\b|passcode)",
    re.I,
)


def security_alert_kind(email: Email, tags: Iterable[str], config: Config) -> str:
    """Empty if not a security alert; otherwise why: "sender" (a known security
    sender), "tag" (it has a security tag) or "subject" (an unknown sender with
    an alarming subject: possibly phishing, so the push says to check it)."""
    if not config.alerts.security:
        return ""
    subject = email.subject or ""
    if _CODE.search(subject):
        return ""
    if _SECURITY_SENDERS.search(email.sender):
        return "sender" if _ALERT_SUBJECT.search(subject) else ""
    if {t.lower() for t in tags} & {t.lower() for t in config.alerts.security_tags} and not email.list_unsubscribe:
        return "tag"
    # A newsletter about "security tips" is not an alert.
    if _ALERT_SUBJECT.search(subject) and not email.list_unsubscribe:
        return "subject"
    return ""


def is_security_alert(email: Email, tags: Iterable[str], config: Config) -> bool:
    return bool(security_alert_kind(email, tags, config))
