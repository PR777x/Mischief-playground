"""Configuration: one YAML file (or the INBOXISH_CONFIG env var / secret).

Every field has a safe default, so an empty config works. The defaults are
deliberately conservative: label only, never archive, never send anything
except the brief/digest to yourself.
"""

from __future__ import annotations

import fnmatch
import os
import re
from pathlib import Path
from typing import Literal

import yaml
from pydantic import BaseModel, Field, ValidationError, field_validator, model_validator

from .models import Category

DEFAULT_CONFIG_PATHS = [
    Path("config.yaml"),
    Path("inboxish.yaml"),
    Path.home() / ".config" / "inboxish" / "config.yaml",
]

# $ per million tokens (input, output). Override in config if prices change.
DEFAULT_PRICES: dict[str, tuple[float, float]] = {
    "claude-haiku-5-5": (0.10, 0.50),
    "claude-sonnet-5-5": (2.00, 10.00),
    "claude-opus-5-5": (4.00, 20.00),
    "claude-fable-5-2": (8.00, 40.00),
}


class LabelsConfig(BaseModel):
    prefix: str = "Inboxish"


class TriageConfig(BaseModel):
    lookback_days: int = 2
    max_per_run: int = 100
    # Archiving is OFF for every category until you turn it on.
    archive: dict[str, bool] = Field(
        default_factory=lambda: {"newsletter": False, "receipt": False, "junk": False}
    )
    min_confidence_to_archive: float = 0.85
    mark_read_on_archive: bool = False
    feedback_window_days: int = 14  # how far back to look for your label corrections

    @field_validator("archive")
    @classmethod
    def _no_archiving_needs_me(cls, v: dict[str, bool]) -> dict[str, bool]:
        out = {}
        for k, enabled in v.items():
            cat = Category.parse(k)
            if cat in (Category.NEEDS_ME,) and enabled:
                raise ValueError("Refusing to auto-archive 'needs_me' mail.")
            out[cat.value] = bool(enabled)
        return out

    def should_archive(self, category: Category) -> bool:
        return bool(self.archive.get(category.value, False))


class Rule(BaseModel):
    """A user rule. All given conditions must match (AND)."""

    name: str = ""
    category: Category
    # Glob against sender address, e.g. "*@github.com" or "boss@work.com"
    from_: str | None = Field(default=None, alias="from")
    subject_contains: str | None = None
    to: str | None = None  # glob against any To/Cc address
    body_contains: str | None = None

    model_config = {"populate_by_name": True}

    @field_validator("category", mode="before")
    @classmethod
    def _cat(cls, v):
        return Category.parse(v)

    def matches(self, sender: str, subject: str, recipients: list[str], body: str) -> bool:
        checks = 0
        if self.from_:
            checks += 1
            if not fnmatch.fnmatch(sender.lower(), self.from_.lower()):
                return False
        if self.subject_contains:
            checks += 1
            if self.subject_contains.lower() not in subject.lower():
                return False
        if self.to:
            checks += 1
            if not any(fnmatch.fnmatch(r.lower(), self.to.lower()) for r in recipients):
                return False
        if self.body_contains:
            checks += 1
            if self.body_contains.lower() not in body.lower():
                return False
        return checks > 0


class LLMConfig(BaseModel):
    enabled: bool = True
    classify_model: str = "claude-haiku-5-5"
    draft_model: str = "claude-opus-5-5"
    summary_model: str = "claude-haiku-5-5"
    monthly_budget_usd: float = 5.0
    max_body_chars: int = 4000
    batch_size: int = 8
    # Only ask Claude when the rules/heuristics are less sure than this.
    skip_llm_above_confidence: float = 0.9
    prices: dict[str, tuple[float, float]] = Field(default_factory=dict)

    def price(self, model: str) -> tuple[float, float]:
        if model in self.prices:
            return tuple(self.prices[model])  # type: ignore[return-value]
        return DEFAULT_PRICES.get(model, (4.0, 20.0))

    def cost(self, model: str, input_tokens: int, output_tokens: int) -> float:
        pin, pout = self.price(model)
        return (input_tokens * pin + output_tokens * pout) / 1_000_000


_TIME = re.compile(r"^\s*(\d{1,2})(?:[:.h](\d{2}))?(?::\d{2})?\s*([ap]\.?m\.?)?\s*$", re.I)


def normalize_time(v) -> str:
    """Accept 7, "7", "7:30", "07:00:00", "7am", "7:30 pm", "19h30" and
    PyYAML's surprise for unquoted 07:00 (sexagesimal int 420). Returns HH:MM."""
    if isinstance(v, bool):
        raise ValueError("expected a time like 07:00")
    if isinstance(v, int):
        if 0 <= v < 24:
            return f"{v:02d}:00"
        if 60 <= v < 24 * 60:  # YAML 1.1 read `07:00` as 7*60
            return f"{v // 60:02d}:{v % 60:02d}"
        raise ValueError("expected a time like 07:00")
    m = _TIME.match(str(v))
    if not m:
        raise ValueError("expected a time like 07:00")
    hh, mm, ampm = int(m.group(1)), int(m.group(2) or 0), (m.group(3) or "").lower()
    if ampm:
        if not 1 <= hh <= 12:
            raise ValueError("expected a time like 7am")
        hh = hh % 12 + (12 if ampm.startswith("p") else 0)
    if hh > 23 or mm > 59:
        raise ValueError("expected a time like 07:00")
    return f"{hh:02d}:{mm:02d}"


_DAYS = ["monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"]


class BriefConfig(BaseModel):
    enabled: bool = True
    time: str = "07:00"  # local time (see `timezone`)
    to: str = ""  # default: your own address
    include_calendar: bool = True
    lookback_hours: int = 24
    max_fyi: int = 8

    _time = field_validator("time", mode="before")(lambda cls, v: normalize_time(v))


class DraftsConfig(BaseModel):
    enabled: bool = True
    max_per_run: int = 3
    tone: str = "friendly, clear and concise"
    signature: str = ""
    about_me: str = ""  # a sentence or two of context that helps drafts sound like you


class DigestConfig(BaseModel):
    enabled: bool = True
    day: Literal["monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"] = "sunday"
    time: str = "09:00"
    to: str = ""

    _time = field_validator("time", mode="before")(lambda cls, v: normalize_time(v))

    @field_validator("day", mode="before")
    @classmethod
    def _day(cls, v):
        s = str(v).strip().lower()
        for d in _DAYS:
            if s == d or (len(s) >= 3 and d.startswith(s)):
                return d
        return s  # let Literal produce the error


class UnsubscribeConfig(BaseModel):
    min_messages: int = 3
    window_days: int = 45


class PrivacyConfig(BaseModel):
    # "auto": never log subjects/senders when running inside GitHub Actions.
    log_content: Literal["auto", "always", "never"] = "auto"

    def content_logging_allowed(self) -> bool:
        if self.log_content == "always":
            return True
        if self.log_content == "never":
            return False
        return os.environ.get("GITHUB_ACTIONS", "").lower() != "true"


def _drop_nones(value):
    """YAML turns `key:` followed only by comments into None; treat that as 'use the default'."""
    if isinstance(value, dict):
        return {k: _drop_nones(v) for k, v in value.items() if v is not None}
    return value


class Config(BaseModel):
    timezone: str = "UTC"
    labels: LabelsConfig = Field(default_factory=LabelsConfig)
    triage: TriageConfig = Field(default_factory=TriageConfig)
    vip_senders: list[str] = Field(default_factory=list)
    rules: list[Rule] = Field(default_factory=list)
    llm: LLMConfig = Field(default_factory=LLMConfig)
    brief: BriefConfig = Field(default_factory=BriefConfig)
    drafts: DraftsConfig = Field(default_factory=DraftsConfig)
    digest: DigestConfig = Field(default_factory=DigestConfig)
    unsubscribe: UnsubscribeConfig = Field(default_factory=UnsubscribeConfig)
    privacy: PrivacyConfig = Field(default_factory=PrivacyConfig)

    @model_validator(mode="before")
    @classmethod
    def _defaults_for_empty_keys(cls, data):
        return _drop_nones(data)

    @field_validator("timezone")
    @classmethod
    def _valid_tz(cls, v: str) -> str:
        from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

        try:
            ZoneInfo(v)
        except (ZoneInfoNotFoundError, ValueError, TypeError, OSError):
            # The value itself is not echoed: config errors can end up in public logs.
            raise ValueError("unknown timezone (use an IANA name like 'America/New_York')") from None
        return v

    # ---- label helpers -------------------------------------------------
    def label_for(self, category: Category) -> str:
        return f"{self.labels.prefix}/{category.title}"

    def category_for_label(self, label: str) -> Category | None:
        want = label.strip().lower()
        for cat in Category:
            if self.label_for(cat).lower() == want:
                return cat
        return None

    @property
    def category_labels(self) -> list[str]:
        return [self.label_for(c) for c in Category]

    @property
    def brief_label(self) -> str:
        return f"{self.labels.prefix}/Brief"

    @property
    def drafted_label(self) -> str:
        return f"{self.labels.prefix}/Drafted"

    @property
    def all_labels(self) -> list[str]:
        return self.category_labels + [self.brief_label, self.drafted_label]

    def is_vip(self, sender: str) -> bool:
        s = sender.lower()
        return any(fnmatch.fnmatch(s, p.lower()) for p in self.vip_senders)


class ConfigError(Exception):
    """A config problem, described without echoing any of its values: the
    workflow log of a public repo must never show the user's config."""


def _describe(e: ValidationError) -> str:
    lines = []
    for err in e.errors(include_input=False, include_url=False):
        where = ".".join(str(p) for p in err.get("loc", ())) or "(top level)"
        lines.append(f"  - {where}: {err.get('msg', 'invalid value')}")
    return "\n".join(lines)


def _read_yaml(text: str, source: str) -> dict:
    try:
        data = yaml.safe_load(text)
    except yaml.YAMLError as e:
        mark = getattr(e, "problem_mark", None)
        where = f" (line {mark.line + 1}, column {mark.column + 1})" if mark else ""
        raise ConfigError(f"{source} is not valid YAML{where}") from None
    if data is None:
        return {}
    if not isinstance(data, dict):
        raise ConfigError(f"{source} must be a YAML mapping (key: value lines)")
    return data


def load_config(path: str | Path | None = None) -> Config:
    """Load config from (in order): explicit path, $INBOXISH_CONFIG (YAML text),
    $INBOXISH_CONFIG_FILE, then the default locations. Missing = defaults.
    Raises ConfigError (never showing config values) when it is invalid."""
    data: dict | None = None
    source = "built-in defaults"
    try:
        if path:
            source = str(path)
            data = _read_yaml(Path(path).read_text(), source)
        elif os.environ.get("INBOXISH_CONFIG", "").strip():
            source = "the INBOXISH_CONFIG secret"
            data = _read_yaml(os.environ["INBOXISH_CONFIG"], source)
        elif os.environ.get("INBOXISH_CONFIG_FILE"):
            source = os.environ["INBOXISH_CONFIG_FILE"]
            data = _read_yaml(Path(source).read_text(), source)
        else:
            for p in DEFAULT_CONFIG_PATHS:
                if p.exists():
                    source = str(p)
                    data = _read_yaml(p.read_text(), source)
                    break
    except OSError as e:
        raise ConfigError(f"cannot read {source}: {e.strerror or type(e).__name__}") from None
    try:
        return Config.model_validate(data or {})
    except ValidationError as e:
        raise ConfigError(f"{source} has invalid settings:\n{_describe(e)}") from None
