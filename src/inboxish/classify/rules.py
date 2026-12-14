"""Free classification: learned rules, your config rules, VIPs, heuristics.

Returns a Classification with a confidence. The pipeline only asks Claude
when this layer is unsure (confidence below `llm.skip_llm_above_confidence`)
or when a summary is needed for the brief (needs_me / fyi).
"""

from __future__ import annotations

import re

from ..config import Config
from ..models import Category, Classification, Email

RECEIPT_WORDS = re.compile(
    r"\b(receipt|your order|order (?:confirmation|confirmed|#|number)|invoice|payment (?:received|confirmation|successful)|"
    r"you(?:'ve)? paid|thanks for your (?:order|purchase|payment)|billing statement|subscription (?:renewed|renewal)|"
    r"your (?:bill|statement) is (?:ready|available)|has shipped|shipment|out for delivery|delivered|refund)\b",
    re.I,
)
PROMO_WORDS = re.compile(
    r"(\b\d{1,2}% off\b|\bsale\b|\bdeal(?:s)?\b|\bfree shipping\b|\blimited time\b|\bexclusive offer\b|\bpromo code\b|"
    r"\bdon't miss\b|\blast chance\b|\bflash sale\b|\bcoupon\b|\bblack friday\b|\bcyber monday\b|\bshop now\b)",
    re.I,
)
SECURITY_WORDS = re.compile(
    r"\b(verification code|security alert|sign[- ]in (?:attempt|alert)|new sign[- ]in|password (?:reset|changed)|"
    r"one[- ]time (?:code|password)|2fa|two[- ]factor|login code)\b",
    re.I,
)
AUTOMATED_LOCALPART = re.compile(r"^(no[-_.]?reply|do[-_.]?not[-_.]?reply|notifications?|alerts?|mailer|bounce|updates?|news|info|hello|team|support|billing|receipts?|orders?)(\+.*)?$", re.I)
NEWSLETTER_HOSTS = ("substack.com", "beehiiv.com", "mailchimp", "convertkit", "buttondown", "ghost.io", "mailerlite", "sendgrid", "klaviyo", "list-manage.com")
CALENDAR_SUBJECT = re.compile(r"^(invitation|updated invitation|accepted|declined|tentatively accepted|canceled event|cancelled event)\s*(:|with)", re.I)
QUESTION = re.compile(r"\?\s*$|\?\s|\bcan you\b|\bcould you\b|\bwould you\b|\bplease (?:let me know|confirm|review|send|reply)\b|\bwhat do you think\b|\bare you (?:free|available)\b", re.I)


def classify_by_rules(email: Email, config: Config, learned: dict[str, Category], my_address: str = "") -> Classification:
    """Return the best free classification. Never raises."""
    sender = email.sender.lower()
    domain = email.sender_domain.lower()
    subject = email.subject or ""
    body = email.body_text or email.snippet or ""

    # 1. Things you taught it (via Gmail label corrections or the dashboard)
    key = f"sender:{sender}"
    if key in learned:
        return Classification(learned[key], 0.97, "learned", reason=f"you previously filed {sender} here")
    key = f"domain:{domain}"
    if domain and key in learned:
        return Classification(learned[key], 0.93, "learned", reason=f"you previously filed mail from {domain} here")

    # 2. Your explicit config rules (first match wins)
    recipients = [*email.to, *email.cc]
    for rule in config.rules:
        if rule.matches(sender, subject, recipients, body):
            return Classification(rule.category, 0.99, f"rule:{rule.name or 'unnamed'}", reason="matched your rule")

    # 3. VIPs are always "needs me" (Claude may still add a summary)
    if config.is_vip(sender):
        return Classification(Category.NEEDS_ME, 0.95, "rule:vip", reason="VIP sender", needs_reply=bool(QUESTION.search(body[:2000] + " " + subject)))

    # 4. Heuristics
    h = email.headers
    local = sender.split("@", 1)[0]
    automated = bool(AUTOMATED_LOCALPART.match(local)) or h.get("auto-submitted", "no").lower() not in ("", "no")
    bulk = h.get("precedence", "").lower() in ("bulk", "list", "junk")
    has_unsub = bool(h.get("list-unsubscribe"))
    has_list_id = bool(h.get("list-id"))
    text = f"{subject}\n{body[:3000]}"

    if SECURITY_WORDS.search(subject):
        return Classification(Category.FYI, 0.85, "heuristic:security", reason="account/security notice")

    if CALENDAR_SUBJECT.search(subject) or "text/calendar" in h.get("content-type", ""):
        return Classification(Category.FYI, 0.8, "heuristic:calendar", reason="calendar notification")

    if RECEIPT_WORDS.search(subject) or (automated and RECEIPT_WORDS.search(text)):
        return Classification(Category.RECEIPT, 0.88 if automated or has_unsub else 0.75, "heuristic:receipt", reason="looks like a receipt/order/shipping update")

    if (has_unsub or bulk) and PROMO_WORDS.search(subject):
        return Classification(Category.JUNK, 0.85, "heuristic:promo", reason="bulk mail with promotional subject")

    if has_unsub and (any(x in domain or x in h.get("list-unsubscribe", "") for x in NEWSLETTER_HOSTS) or has_list_id or bulk):
        return Classification(Category.NEWSLETTER, 0.86, "heuristic:newsletter", reason="mailing list / newsletter headers")

    if has_unsub:
        return Classification(Category.NEWSLETTER, 0.7, "heuristic:bulk", reason="has unsubscribe link")

    if automated:
        return Classification(Category.FYI, 0.6, "heuristic:automated", reason="automated sender")

    # A real person writing to you directly (you're on To:), not a list
    to_me = bool(my_address) and my_address.lower() in [r.lower() for r in email.to]
    if to_me and not has_list_id:
        asks = bool(QUESTION.search(text))
        return Classification(
            Category.NEEDS_ME if asks else Category.FYI,
            0.65 if asks else 0.5,
            "heuristic:personal",
            reason="personal message addressed to you" + (" with a question" if asks else ""),
            needs_reply=asks,
        )

    return Classification(Category.FYI, 0.35, "fallback", reason="no strong signal")
