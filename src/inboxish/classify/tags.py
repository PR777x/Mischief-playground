"""Extra topic labels ("tags") such as Purchases, Deliveries or Tickets & Events.

Tags sit on top of the five categories and never change them, so "Needs me"
flags, the brief and archiving work exactly as before. A message gets every
tag that fits: from your own tag rules, from the built-in keyword lists, and
(for mail Claude reads anyway) from Claude matching a tag's description.
"""

from __future__ import annotations

from ..config import Config
from ..models import Category, Classification, Email

# Built-in keyword lists are for transactional mail. In marketing mail, words
# like "tickets" or "delivered" are usually bait, so they don't count there.
_PROMO = (Category.NEWSLETTER, Category.JUNK)


def keyword_tags(email: Email, cls: Classification, config: Config) -> list[str]:
    custom = {t.name.lower() for t in config.tags}
    out: list[str] = []
    for tag in config.active_tags:
        if cls.category in _PROMO and tag.name.lower() not in custom:
            continue
        if tag.matches(email.sender, email.subject, email.body_text or email.snippet or "", email.recipients):
            out.append(tag.name)
    if cls.package is not None and cls.category not in _PROMO and config.tag_named("Deliveries"):
        out.append(config.tag_named("Deliveries").name)  # type: ignore[union-attr]
    return out


def merge_tags(config: Config, *groups: list[str]) -> list[str]:
    """Union of tag names, case-insensitively matched to the configured tags,
    in config order. Unknown names (e.g. invented by a model) are dropped."""
    wanted = {n.strip().lower() for g in groups for n in g if n}
    return [t.name for t in config.active_tags if t.name.lower() in wanted]
