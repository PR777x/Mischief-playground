"""Jinja2 rendering for the brief and digest emails."""

from __future__ import annotations

from datetime import datetime
from pathlib import Path
from zoneinfo import ZoneInfo

from jinja2 import Environment, FileSystemLoader, select_autoescape

from .config import Config
from .models import Category

TEMPLATE_DIR = Path(__file__).parent / "templates"

# Email-safe category colors (pass WCAG AA for white text).
CATEGORY_COLORS = {
    "needs_me": "#b42318",
    "fyi": "#175cd3",
    "receipt": "#067647",
    "newsletter": "#6941c6",
    "junk": "#667085",
}

_env: Environment | None = None


def env() -> Environment:
    global _env
    if _env is None:
        _env = Environment(
            loader=FileSystemLoader(str(TEMPLATE_DIR)),
            autoescape=select_autoescape(enabled_extensions=("html", "j2"), default_for_string=True),
            trim_blocks=True,
            lstrip_blocks=True,
        )
    return _env


def render(template: str, config: Config, /, **ctx) -> str:
    zone = ZoneInfo(config.timezone)

    def localtime(dt: datetime, fmt: str = "%a %-I:%M %p") -> str:
        if dt is None:
            return ""
        return dt.astimezone(zone).strftime(fmt)

    def cat_title(value: str | Category) -> str:
        return Category.parse(value).title

    def cat_color(value: str | Category) -> str:
        return CATEGORY_COLORS[Category.parse(value).value]

    def money(x: float) -> str:
        return f"${x:,.2f}"

    def name_or_addr(m) -> str:
        return m.sender_name or m.sender

    e = env()
    # Text templates must not be HTML-escaped.
    is_text = template.endswith(".txt.j2")
    t = e.get_template(template)
    if is_text:
        t = Environment(
            loader=FileSystemLoader(str(TEMPLATE_DIR)), autoescape=False, trim_blocks=True, lstrip_blocks=True
        ).get_template(template)
    t.globals.update(localtime=localtime, cat_title=cat_title, cat_color=cat_color, money=money, name_or_addr=name_or_addr)
    return t.render(**{"config": config, **ctx})
