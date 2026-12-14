"""Cheap, deterministic extraction that runs on every message for free:
package tracking numbers / delivery status. Claude can refine these, but
the brief still works with no API key at all."""

from __future__ import annotations

import re

from .models import Email, PackageInfo

# Tracking-number shapes. Kept conservative to avoid false positives.
_CARRIER_PATTERNS: list[tuple[str, re.Pattern[str]]] = [
    ("UPS", re.compile(r"\b1Z[0-9A-Z]{16}\b")),
    ("USPS", re.compile(r"\b(?:94|93|92|95)\d{20}\b")),
    ("USPS", re.compile(r"\b[A-Z]{2}\d{9}US\b")),
    ("FedEx", re.compile(r"\b(?:\d{12}|\d{15})\b")),
    ("Amazon", re.compile(r"\bTBA\d{12}\b")),
    ("DHL", re.compile(r"\bJJD\d{18}\b")),
]

_CARRIER_WORDS = {
    "ups": "UPS",
    "usps": "USPS",
    "fedex": "FedEx",
    "dhl": "DHL",
    "amazon": "Amazon",
    "ontrac": "OnTrac",
    "royal mail": "Royal Mail",
    "canada post": "Canada Post",
}

_STATUS_PHRASES: list[tuple[str, str]] = [
    (r"\bout for delivery\b", "out for delivery"),
    (r"\barriving today\b", "out for delivery"),
    (r"\b(?:has been|was) delivered\b|\bdelivered\b(?! by)", "delivered"),
    (r"\bdelivery (?:attempt|exception)|\bdelayed\b", "delayed"),
    (r"\b(?:has )?shipped\b|\bon (?:its|the) way\b|\bin transit\b", "shipped"),
    (r"\barriving\b|\bexpected (?:delivery|by)\b|\bestimated delivery\b", "shipped"),
]

_SHIPPING_HINT = re.compile(
    r"\b(shipped|shipping|tracking|out for delivery|delivered|in transit|on its way|arriving|package|parcel|shipment)\b",
    re.I,
)


def extract_package(email: Email) -> PackageInfo | None:
    text = f"{email.subject}\n{email.snippet}\n{email.body_text[:6000]}"
    if not _SHIPPING_HINT.search(text):
        return None

    tracking, carrier = "", ""
    for name, pat in _CARRIER_PATTERNS:
        m = pat.search(text)
        if m:
            # 12/15-digit FedEx pattern is noisy: require the word "fedex" nearby.
            if name == "FedEx" and "fedex" not in text.lower():
                continue
            tracking, carrier = m.group(0), name
            break

    low = text.lower()
    if not carrier:
        for word, name in _CARRIER_WORDS.items():
            if re.search(rf"\b{re.escape(word)}\b", low):
                carrier = name
                break

    status = ""
    for pat, label in _STATUS_PHRASES:
        if re.search(pat, low):
            status = label
            break

    if not (tracking or status):
        return None
    return PackageInfo(carrier=carrier, tracking_number=tracking, status=status or "shipped")


def html_escape(s: str) -> str:
    return (
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace('"', "&quot;").replace("'", "&#39;")
    )
