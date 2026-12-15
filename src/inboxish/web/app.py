"""The local dashboard: see what inboxish decided, fix mistakes, manage rules.

Server-rendered HTML (Jinja2, autoescaped), plain forms, no external assets,
so it works offline. It is meant to run on your own machine only:
``serve()`` refuses to bind to anything but loopback unless asked, the app
only answers to loopback Host headers (DNS-rebinding guard), and every POST
carries a per-process CSRF token.

``mail`` is optional. Without it the dashboard is a read-only view of a state
file (e.g. one pulled from GitHub Actions): corrections are stored locally
but Gmail is not touched.
"""

from __future__ import annotations

import ipaddress
import re
import secrets
import sys
from datetime import date, datetime, timedelta, timezone
from pathlib import Path
from typing import Any
from urllib.parse import parse_qsl, quote, urlencode
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

import yaml
from fastapi import FastAPI, Request
from fastapi.responses import (
    HTMLResponse,
    JSONResponse,
    PlainTextResponse,
    RedirectResponse,
)
from fastapi.staticfiles import StaticFiles
from jinja2 import Environment, FileSystemLoader, select_autoescape
from starlette.middleware.trustedhost import TrustedHostMiddleware

from ..cleanup import (
    keep_sender,
    mark_handled,
    mute_sender,
    reopen_handled,
    safe_address,
    trash_sender,
    unkeep_sender,
    unmute_sender,
)
from ..config import Config
from ..insights import (
    kept_senders,
    monthly_savings,
    top_senders,
    unsubscribe_candidates,
)
from ..insights import parse_list_unsubscribe as _parse_unsub
from ..models import CATEGORY_ORDER, Category
from ..packages import build_board
from ..providers.base import MailProvider
from ..store import Store, utcnow
from ..support import is_overdue
from ..unsub import UnsubscribeError, one_click_unsubscribe
from ..waiting import stop_waiting

HERE = Path(__file__).resolve().parent
PAGE_SIZE = 50
SENDER_WINDOWS = (30, 90, 365, 3650)
GMAIL_DRAFTS_URL = "https://mail.google.com/mail/u/0/#drafts"
LOOPBACK_HOSTS = ["127.0.0.1", "localhost", "::1", "[::1]", "testserver"]

READ_ONLY_BANNER = (
    "Read-only copy: corrections are saved locally but won't reach Gmail. "
    "To fix a label so the bot learns, change it in Gmail (move the message to another "
    "Inboxish/... label) or run the dashboard with Gmail access."
)

NAV = [
    ("/", "Overview"),
    ("/actions", "Action items"),
    ("/packages", "Packages"),
    ("/messages", "Decisions"),
    ("/drafts", "Drafts"),
    ("/rules", "Rules"),
    ("/unsubscribe", "Unsubscribe"),
    ("/senders", "Top senders"),
    ("/runs", "Runs"),
]

_ADDR_RE = re.compile(r"^[^@\s<>\"']+@[a-z0-9.-]+\.[a-z0-9-]{2,}$")
_DOMAIN_RE = re.compile(r"^[a-z0-9-]+(\.[a-z0-9-]+)*\.[a-z0-9-]{2,}$")


# ---------------------------------------------------------------------------
# small helpers (pure, unit-testable)
# ---------------------------------------------------------------------------
def _zone(config: Config) -> ZoneInfo | timezone:
    try:
        return ZoneInfo(config.timezone)
    except (ZoneInfoNotFoundError, ValueError):
        return timezone.utc


def _as_dt(value: Any) -> datetime | None:
    if value is None or value == "":
        return None
    if isinstance(value, datetime):
        dt = value
    else:
        try:
            dt = datetime.fromisoformat(str(value))
        except ValueError:
            return None
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    return dt


def normalize_rule_key(text: str) -> str | None:
    """Turn what a person types into a learned-rule key.

    "jane@x.com" -> "sender:jane@x.com"; "@x.com", "*@x.com", "x.com" ->
    "domain:x.com". Already-prefixed keys are validated and passed through.
    Returns None if it doesn't look like an address or a domain.
    """
    t = (text or "").strip().lower()
    if t.startswith("sender:"):
        t = t[len("sender:"):].strip()
        return f"sender:{t}" if _ADDR_RE.match(t) else None
    if t.startswith("domain:"):
        t = t[len("domain:"):].strip()
    elif t.startswith("*@"):
        t = t[2:]
    elif t.startswith("@"):
        t = t[1:]
    elif "@" in t:
        return f"sender:{t}" if _ADDR_RE.match(t) else None
    t = t.strip().strip(".")
    return f"domain:{t}" if _DOMAIN_RE.match(t) else None


def rule_key_to_from(key: str) -> str | None:
    """Learned-rule key -> the glob used by config ``rules: - from:``."""
    if key.startswith("sender:"):
        return key[len("sender:"):]
    if key.startswith("domain:"):
        return "*@" + key[len("domain:"):]
    return None


def learned_rules_yaml(store: Store) -> str:
    rules = []
    for r in store.learned_rules_detail():
        frm = rule_key_to_from(r["key"])
        if frm:
            rules.append({"from": frm, "category": r["category"]})
    rules.sort(key=lambda r: (r["category"], r["from"]))
    header = (
        "# Learned rules exported from the inboxish dashboard.\n"
        "# Paste these entries under `rules:` in your config file.\n"
    )
    if not rules:
        return header + "rules: []\n"
    return header + yaml.safe_dump({"rules": rules}, sort_keys=False, allow_unicode=True)


def _nice_ceiling(n: int) -> int:
    """Smallest "nice" axis maximum >= n that splits into 4 integer ticks."""
    n = max(int(n), 1)
    k = 0
    while True:
        for m in (1, 1.5, 2, 2.5, 3, 4, 5, 6, 7.5):
            step = m * 10**k
            if float(step).is_integer() and 4 * step >= n:
                return int(4 * step)
        k += 1


def daily_chart(
    store: Store,
    config: Config,
    now: datetime | None = None,
    days: int = 14,
    width: int = 640,
    height: int = 230,
    label_every: int = 2,
    left: int = 34,
) -> dict:
    """Geometry for the stacked "messages per day" SVG on the overview page.

    Days are calendar days in the configured timezone. Geometry is computed
    here so the template only has to place already-escaped numbers and text.
    """
    tz = _zone(config)
    now = now or utcnow()
    today = now.astimezone(tz).date()
    first = today - timedelta(days=days - 1)
    start = datetime(first.year, first.month, first.day, tzinfo=tz)
    day_list = [first + timedelta(days=i) for i in range(days)]
    counts: dict[date, dict[str, int]] = {d: {c.value: 0 for c in CATEGORY_ORDER} for d in day_list}
    for m in store.messages(since=start, limit=1_000_000):
        d = m.date.astimezone(tz).date()
        if d in counts:
            counts[d][m.effective_category.value] += 1

    right, top, bottom = 8, 10, 28
    plot_w, plot_h = width - left - right, height - top - bottom
    max_total = max((sum(c.values()) for c in counts.values()), default=0)
    y_max = _nice_ceiling(max_total)
    slot = plot_w / days
    bar_w = min(28.0, slot * 0.62)
    gap = 2.0
    bars = []
    for i, d in enumerate(day_list):
        x = left + i * slot + (slot - bar_w) / 2
        y_cursor = top + plot_h
        segs = []
        total = sum(counts[d].values())
        for cat in CATEGORY_ORDER:
            n = counts[d][cat.value]
            if not n:
                continue
            h = n / y_max * plot_h
            y_cursor -= h
            segs.append(
                {
                    "cat": cat.value,
                    "y": round(y_cursor, 2),
                    "h": round(max(h - gap, 1.0), 2),
                }
            )
        label = "Today" if d == today else f"{d.day} {d.strftime('%b')}"
        tip = f"{d.strftime('%a')} {d.day} {d.strftime('%b')}: {total} message{'s' if total != 1 else ''}"
        parts = [f"{c.title} {counts[d][c.value]}" for c in CATEGORY_ORDER if counts[d][c.value]]
        if parts:
            tip += " (" + ", ".join(parts) + ")"
        bars.append(
            {
                "x": round(x, 2),
                "w": round(bar_w, 2),
                "cx": round(left + i * slot + slot / 2, 2),
                "slot_x": round(left + i * slot, 2),
                "slot_w": round(slot, 2),
                "segs": segs,
                "label": label,
                "show_label": (days - 1 - i) % max(1, label_every) == 0,
                "tip": tip,
                "total": total,
                "date": d,
                "counts": counts[d],
            }
        )
    ticks = []
    for k in range(5):
        v = y_max * k / 4
        ticks.append({"v": int(v) if float(v).is_integer() else round(v, 1), "y": round(top + plot_h - v / y_max * plot_h, 2)})
    totals = {c.value: sum(counts[d][c.value] for d in day_list) for c in CATEGORY_ORDER}
    return {
        "width": width,
        "height": height,
        "left": left,
        "right": width - right,
        "baseline": top + plot_h,
        "label_y": top + plot_h + 18,
        "bars": bars,
        "ticks": ticks,
        "totals": totals,
        "grand_total": sum(totals.values()),
        "days": days,
    }


# ---------------------------------------------------------------------------
# app factory
# ---------------------------------------------------------------------------
def create_app(
    store: Store,
    config: Config,
    mail: MailProvider | None = None,
    demo: bool = False,
    trusted_hosts: list[str] | None = None,
) -> FastAPI:
    """Build the dashboard app.

    ``mail=None`` means read-only mode (no Gmail relabelling).
    ``trusted_hosts`` defaults to loopback names only; pass ["*"] to accept any
    Host header (only sensible together with ``serve(..., allow_remote=True)``).
    """
    app = FastAPI(title="inboxish dashboard", docs_url=None, redoc_url=None, openapi_url=None)
    app.add_middleware(TrustedHostMiddleware, allowed_hosts=trusted_hosts or LOOPBACK_HOSTS)
    app.state.csrf_token = secrets.token_urlsafe(32)
    app.state.store = store
    app.state.config = config
    app.state.mail = mail
    app.state.one_click = one_click_unsubscribe  # swapped out in tests
    static_dir = HERE / "static"
    if static_dir.is_dir():
        app.mount("/static", StaticFiles(directory=str(static_dir)), name="static")

    tz = _zone(config)
    env = Environment(
        loader=FileSystemLoader(str(HERE / "templates")),
        autoescape=select_autoescape(enabled_extensions=("html", "xml", "svg"), default_for_string=True, default=True),
        trim_blocks=True,
        lstrip_blocks=True,
    )

    def localdt(value: Any, style: str = "short") -> str:
        dt = _as_dt(value)
        if dt is None:
            return ""
        local = dt.astimezone(tz)
        today = utcnow().astimezone(tz).date()
        hm = local.strftime("%H:%M")
        if style == "date":
            return f"{local.day} {local.strftime('%b %Y')}"
        if style == "full":
            return f"{local.strftime('%Y-%m-%d')} {hm} {local.tzname() or ''}".strip()
        if local.date() == today:
            return f"Today {hm}"
        if local.date() == today - timedelta(days=1):
            return f"Yesterday {hm}"
        if local.year == today.year:
            return f"{local.strftime('%a')} {local.day} {local.strftime('%b')}, {hm}"
        return f"{local.day} {local.strftime('%b %Y')}, {hm}"

    def ago(value: Any) -> str:
        dt = _as_dt(value)
        if dt is None:
            return ""
        secs = (utcnow() - dt).total_seconds()
        if secs < 0:
            return "just now"
        if secs < 90:
            return "just now"
        if secs < 3600:
            return f"{int(secs // 60)} min ago"
        if secs < 86400 * 2:
            h = int(secs // 3600)
            return f"{h} hour{'s' if h != 1 else ''} ago"
        return f"{int(secs // 86400)} days ago"

    def duration(start: Any, end: Any) -> str:
        a, b = _as_dt(start), _as_dt(end)
        if not a or not b:
            return ""
        s = max(0, int((b - a).total_seconds()))
        if s < 60:
            return f"{s}s"
        if s < 3600:
            return f"{s // 60}m {s % 60:02d}s"
        return f"{s // 3600}h {(s % 3600) // 60:02d}m"

    def cat_title(value: Any) -> str:
        try:
            return Category.parse(value).title
        except ValueError:
            return str(value)

    env.filters.update(localdt=localdt, ago=ago, cat_title=cat_title)
    env.globals.update(duration=duration, quote=lambda s: quote(str(s), safe=""))

    def render(request: Request, name: str, status_code: int = 200, **ctx: Any) -> HTMLResponse:
        flash = request.query_params.get("flash", "")[:400]
        kind = request.query_params.get("kind", "ok")
        base = {
            "request": request,
            "path": request.url.path,
            "nav": NAV,
            "demo": demo,
            "read_only": mail is None,
            "read_only_banner": READ_ONLY_BANNER,
            "csrf": app.state.csrf_token,
            "flash": flash,
            "flash_kind": "error" if kind == "error" else "ok",
            "categories": [(c.value, c.title) for c in CATEGORY_ORDER],
            "config": config,
        }
        base.update(ctx)
        return HTMLResponse(env.get_template(name).render(**base), status_code=status_code)

    async def form_or_403(request: Request) -> dict[str, str] | HTMLResponse:
        form = await request.form()
        token = str(form.get("csrf", ""))
        if not token or not secrets.compare_digest(token, app.state.csrf_token):
            return HTMLResponse(
                "<!doctype html><title>Forbidden</title><p>Invalid or missing form token. "
                "Go back, reload the page and try again.</p>",
                status_code=403,
            )
        return {k: str(v) for k, v in form.items()}

    def redirect(path: str, params: dict[str, Any] | None = None, flash: str = "", kind: str = "ok") -> RedirectResponse:
        q = {k: v for k, v in (params or {}).items() if v not in (None, "", 0, "0")}
        if flash:
            q["flash"] = flash
            q["kind"] = kind
        url = path + (("&" if "?" in path else "?") + urlencode(q) if q else "")
        return RedirectResponse(url, status_code=303)

    # ---- pages -------------------------------------------------------------
    @app.get("/healthz")
    async def healthz() -> JSONResponse:
        return JSONResponse({"ok": True})

    @app.get("/", response_class=HTMLResponse)
    async def overview(request: Request) -> HTMLResponse:
        now = utcnow()
        week = store.category_counts(now - timedelta(days=7))
        all_time = store.category_counts(datetime(1970, 1, 1, tzinfo=timezone.utc))
        week_total = sum(week.values())
        n30, c30 = store.accuracy()
        accuracy = round((n30 - c30) / n30 * 100) if n30 else None
        corrections_total = len(store.corrections(limit=1_000_000))
        spend = store.spend_this_month()
        budget = config.llm.monthly_budget_usd
        spend_pct = min(100.0, spend / budget * 100) if budget > 0 else 0.0
        runs = store.runs(limit=1)
        last_run = runs[0] if runs else None
        run_status = None
        if last_run:
            if not last_run.get("finished_at"):
                started = _as_dt(last_run["started_at"])
                if started and now - started < timedelta(hours=1):
                    run_status = ("running", "Running")
                else:
                    run_status = ("bad", "Didn't finish")
            elif last_run.get("errors"):
                n = last_run["errors"]
                run_status = ("warn", f"Finished with {n} error{'s' if n != 1 else ''}")
            else:
                run_status = ("good", "OK")
        archive_rows = []
        for c in CATEGORY_ORDER:
            if c == Category.NEEDS_ME:
                archive_rows.append((c, None))
            else:
                archive_rows.append((c, config.triage.should_archive(c)))
        cards = [
            {
                "cat": c.value,
                "title": c.title,
                "count": week.get(c.value, 0),
                "share": round(week.get(c.value, 0) / week_total * 100) if week_total else 0,
            }
            for c in CATEGORY_ORDER
        ]
        return render(
            request,
            "overview.html",
            cards=cards,
            week_total=week_total,
            all_total=sum(all_time.values()),
            n30=n30,
            c30=c30,
            accuracy=accuracy,
            corrections_total=corrections_total,
            spend=spend,
            budget=budget,
            spend_pct=spend_pct,
            last_run=last_run,
            run_status=run_status,
            archive_rows=archive_rows,
            any_archive=any(v for _, v in archive_rows),
            chart=daily_chart(store, config, now),
            chart_small=daily_chart(store, config, now, width=360, height=250, label_every=3, left=28),
        )

    @app.get("/messages", response_class=HTMLResponse)
    async def messages(request: Request) -> HTMLResponse:
        qp = request.query_params
        category: Category | None = None
        if qp.get("category"):
            try:
                category = Category.parse(qp["category"])
            except ValueError:
                category = None
        search = (qp.get("q") or "").strip()[:200]
        tag = (qp.get("tag") or "").strip()[:60]
        try:
            offset = max(0, int(qp.get("offset") or 0))
        except ValueError:
            offset = 0
        rows = store.messages(category=category, search=search or None, limit=PAGE_SIZE + 1, offset=offset, tag=tag or None)
        has_next = len(rows) > PAGE_SIZE
        rows = rows[:PAGE_SIZE]
        all_counts = store.category_counts(datetime(1970, 1, 1, tzinfo=timezone.utc))
        tag_counts = store.tag_counts(datetime(1970, 1, 1, tzinfo=timezone.utc))
        filters = {"category": category.value if category else "", "q": search, "tag": tag}
        back = urlencode({k: v for k, v in {**filters, "offset": offset or ""}.items() if v})

        def page_url(off: int) -> str:
            q = {k: v for k, v in {**filters, "offset": off or ""}.items() if v}
            return "/messages" + ("?" + urlencode(q) if q else "")

        def cat_url(cat: str) -> str:
            q = {k: v for k, v in {"category": cat, "q": search, "tag": tag}.items() if v}
            return "/messages" + ("?" + urlencode(q) if q else "")

        def tag_url(t: str) -> str:
            q = {k: v for k, v in {"category": category.value if category else "", "q": search, "tag": t}.items() if v}
            return "/messages" + ("?" + urlencode(q) if q else "")

        return render(
            request,
            "messages.html",
            rows=rows,
            category=category.value if category else "",
            search=search,
            offset=offset,
            has_next=has_next,
            prev_url=page_url(max(0, offset - PAGE_SIZE)) if offset else "",
            next_url=page_url(offset + PAGE_SIZE) if has_next else "",
            cat_url=cat_url,
            tag=tag,
            tag_url=tag_url,
            tag_counts=tag_counts,
            all_counts=all_counts,
            all_total=sum(all_counts.values()),
            back=back,
            page_size=PAGE_SIZE,
        )

    @app.post("/messages/{msg_id}/correct")
    async def correct(request: Request, msg_id: str):
        form = await form_or_403(request)
        if isinstance(form, HTMLResponse):
            return form
        params = {k: v for k, v in parse_qsl(form.get("back", "")) if k in ("category", "q", "offset")}
        m = store.get_message(msg_id)
        if m is None:
            return redirect("/messages", params, "That message isn't in the local database any more.", "error")
        try:
            new = Category.parse(form.get("category", ""))
        except ValueError:
            return redirect("/messages", params, "Pick one of the categories.", "error")
        old = m.effective_category
        if new == old:
            return redirect("/messages", params, f"Already filed as {new.title}; nothing changed.")
        moved_back = False
        if mail is not None:
            new_label = config.label_for(new)
            remove = [config.label_for(c) for c in Category if c != new]
            add = [new_label]
            if m.archived and not config.triage.should_archive(new):
                add.append("INBOX")
                moved_back = True
            try:
                mail.ensure_labels(config.category_labels)
                mail.modify(m.id, add=add, remove=remove)
            except Exception as e:  # noqa: BLE001 - show any Gmail failure as a friendly message
                detail = str(e).strip().splitlines()[0][:160] if str(e).strip() else type(e).__name__
                return redirect(
                    "/messages",
                    params,
                    f"Couldn't update Gmail, so nothing was changed ({detail}). Check your connection and try again.",
                    "error",
                )
        store.record_correction(m.id, new, source="dashboard")
        if mail is not None:
            msg = f"Saved — future mail from {m.sender} will go to {new.title}"
            msg += " (moved back to your inbox)." if moved_back else "."
        else:
            msg = (
                f"Saved locally — future mail from {m.sender} will go to {new.title} in this copy. "
                "Gmail wasn't changed (read-only)."
            )
        return redirect("/messages", params, msg)

    @app.get("/drafts", response_class=HTMLResponse)
    async def drafts(request: Request) -> HTMLResponse:
        return render(request, "drafts.html", drafts=store.drafts(limit=200), gmail_drafts_url=GMAIL_DRAFTS_URL)

    @app.get("/rules", response_class=HTMLResponse)
    async def rules(request: Request) -> HTMLResponse:
        learned = store.learned_rules_detail()
        for r in learned:
            kind, _, value = r["key"].partition(":")
            r["kind"] = kind
            r["value"] = value
        return render(
            request,
            "rules.html",
            learned=learned,
            config_rules=config.rules,
            vips=config.vip_senders,
            form_value=request.query_params.get("value", "")[:200],
        )

    @app.post("/rules/add")
    async def rules_add(request: Request):
        form = await form_or_403(request)
        if isinstance(form, HTMLResponse):
            return form
        raw = form.get("pattern", "")
        key = normalize_rule_key(raw)
        if key is None:
            return redirect(
                "/rules",
                {"value": raw[:200]},
                "Enter a sender address (jane@example.com) or a domain (@example.com).",
                "error",
            )
        try:
            cat = Category.parse(form.get("category", ""))
        except ValueError:
            return redirect("/rules", {"value": raw[:200]}, "Pick one of the categories.", "error")
        store.upsert_rule(key, cat, source="manual")
        who = key.split(":", 1)[1]
        what = f"anything from @{who}" if key.startswith("domain:") else f"mail from {who}"
        return redirect("/rules", None, f"Rule added — {what} will go to {cat.title}.")

    @app.post("/rules/delete")
    async def rules_delete(request: Request):
        form = await form_or_403(request)
        if isinstance(form, HTMLResponse):
            return form
        key = form.get("key", "")
        if key:
            store.delete_rule(key)
        return redirect("/rules", None, f"Deleted rule {key}." if key else "No rule selected.")

    @app.get("/rules/export.yaml")
    async def rules_export() -> PlainTextResponse:
        return PlainTextResponse(
            learned_rules_yaml(store),
            media_type="text/plain; charset=utf-8",
            headers={"Content-Disposition": 'inline; filename="inboxish-learned-rules.yaml"'},
        )

    @app.get("/unsubscribe", response_class=HTMLResponse)
    async def unsubscribe(request: Request) -> HTMLResponse:
        checked = mail is not None and request.query_params.get("check") == "1"
        candidates = unsubscribe_candidates(store, config, mail=mail if checked else None, check_opens=checked)
        return render(
            request,
            "unsubscribe.html",
            candidates=candidates,
            savings=monthly_savings(candidates[: config.unsubscribe.max_suggestions]),
            checked=checked,
            muted=store.muted_detail(),
            kept=kept_senders(store, config),
        )

    def _sender_form(form: dict[str, str]) -> str | None:
        return safe_address(form.get("sender", ""))

    def _back(form: dict[str, str]) -> str:
        """Where to go after a sender action: only our own two pages."""
        b = form.get("back", "")
        if re.fullmatch(r"/senders\?days=\d{1,4}&by=(sender|domain)", b):
            return b
        return "/unsubscribe"

    def _gmail_error(e: Exception) -> str:
        detail = str(e).strip().splitlines()[0][:160] if str(e).strip() else type(e).__name__
        return f"Gmail said no ({detail}). Check your connection and try again."

    @app.post("/unsubscribe/one-click")
    async def unsubscribe_one_click(request: Request):
        form = await form_or_403(request)
        if isinstance(form, HTMLResponse):
            return form
        sender = _sender_form(form)
        back = _back(form)
        if sender is None:
            return redirect(back, None, "That isn't a plain email address.", "error")
        # The link is looked up here, never taken from the form.
        url = ""
        for m in store.messages(sender=sender, limit=50):
            u, _ = _parse_unsub(m.list_unsubscribe)
            if m.one_click and u.lower().startswith("https://"):
                url = u
                break
        if not url:
            return redirect(back, None, f"{sender} doesn't offer one-click unsubscribe; use its link instead.", "error")
        try:
            app.state.one_click(url)
        except UnsubscribeError as e:
            return redirect(back, None, f"Couldn't unsubscribe from {sender}: {e}. Try its Unsubscribe link instead.", "error")
        msg = f"Unsubscribed from {sender}. Senders can take a few days to stop."
        if mail is not None:
            try:
                cleared = mute_sender(mail, store, config, sender)
                msg += f" Also muted them, so stragglers skip your inbox ({cleared} cleared out now)."
            except Exception as e:  # noqa: BLE001
                msg += f" (Couldn't also mute them: {_gmail_error(e)})"
        return redirect(back, None, msg)

    @app.post("/senders/mute")
    async def senders_mute(request: Request):
        form = await form_or_403(request)
        if isinstance(form, HTMLResponse):
            return form
        sender = _sender_form(form)
        back = _back(form)
        if sender is None:
            return redirect(back, None, "That isn't a plain email address.", "error")
        if mail is None:
            return redirect(back, None, "Muting needs Gmail access (read-only copy).", "error")
        if config.is_vip(sender) or sender == mail.my_address():
            return redirect(back, None, "VIP senders (and you) can't be muted.", "error")
        try:
            cleared = mute_sender(mail, store, config, sender)
        except LookupError:
            return redirect(back, None, f"No email from {sender} was found in Gmail.", "error")
        except Exception as e:  # noqa: BLE001
            return redirect(back, None, _gmail_error(e), "error")
        where = "Trash" if config.mute.action == "trash" else "the archive"
        return redirect(back, None, f"Muted {sender}: their mail now goes straight to {where} ({cleared} cleared out of your inbox).")

    @app.post("/senders/unmute")
    async def senders_unmute(request: Request):
        form = await form_or_403(request)
        if isinstance(form, HTMLResponse):
            return form
        sender = _sender_form(form)
        back = _back(form)
        if sender is None:
            return redirect(back, None, "That isn't a plain email address.", "error")
        if mail is None:
            return redirect(back, None, "Unmuting needs Gmail access (read-only copy).", "error")
        try:
            unmute_sender(mail, store, config, sender)
        except Exception as e:  # noqa: BLE001
            return redirect(back, None, _gmail_error(e), "error")
        return redirect(back, None, f"Unmuted {sender}. Their new mail will reach your inbox again.")

    @app.post("/senders/trash")
    async def senders_trash(request: Request):
        form = await form_or_403(request)
        if isinstance(form, HTMLResponse):
            return form
        sender = _sender_form(form)
        back = _back(form)
        if sender is None:
            return redirect(back, None, "That isn't a plain email address.", "error")
        if mail is None:
            return redirect(back, None, "Deleting needs Gmail access (read-only copy).", "error")
        if config.is_vip(sender):
            return redirect(back, None, "VIP senders' mail isn't bulk-deleted.", "error")
        try:
            n = trash_sender(mail, sender)
        except Exception as e:  # noqa: BLE001
            return redirect(back, None, _gmail_error(e), "error")
        return redirect(back, None, f"Moved {n} email(s) from {sender} to Trash (Gmail keeps them 30 days).")

    @app.post("/senders/keep")
    async def senders_keep(request: Request):
        form = await form_or_403(request)
        if isinstance(form, HTMLResponse):
            return form
        sender = _sender_form(form)
        back = _back(form)
        if sender is None:
            return redirect(back, None, "That isn't a plain email address.", "error")
        if mail is None:
            return redirect(back, None, "Keep needs Gmail access (read-only copy).", "error")
        try:
            keep_sender(mail, store, config, sender)
        except LookupError:
            return redirect(back, None, f"No email from {sender} was found in Gmail.", "error")
        except Exception as e:  # noqa: BLE001
            return redirect(back, None, _gmail_error(e), "error")
        days = config.unsubscribe.recheck_days
        when = "in about 6 months" if 170 <= days <= 190 else f"in {days} days"
        return redirect(back, None, f"Keeping {sender}. It won't be suggested again until a check-in {when}.")

    @app.post("/senders/unkeep")
    async def senders_unkeep(request: Request):
        form = await form_or_403(request)
        if isinstance(form, HTMLResponse):
            return form
        sender = _sender_form(form)
        back = _back(form)
        if sender is None:
            return redirect(back, None, "That isn't a plain email address.", "error")
        if mail is None:
            return redirect(back, None, "This needs Gmail access (read-only copy).", "error")
        try:
            unkeep_sender(mail, store, config, sender)
        except Exception as e:  # noqa: BLE001
            return redirect(back, None, _gmail_error(e), "error")
        return redirect(back, None, f"{sender} can be suggested for unsubscribing again.")

    @app.get("/senders", response_class=HTMLResponse)
    async def senders_page(request: Request) -> HTMLResponse:
        try:
            days = int(request.query_params.get("days", "90"))
        except ValueError:
            days = 90
        if days not in SENDER_WINDOWS:
            days = 90
        by = "domain" if request.query_params.get("by") == "domain" else "sender"
        rows = top_senders(store, config, days=days, by=by, limit=100)
        total = sum(1 for _ in store.messages(since=utcnow() - timedelta(days=days), limit=1_000_000))
        return render(
            request,
            "senders.html",
            rows=rows,
            days=days,
            by=by,
            windows=SENDER_WINDOWS,
            total=total,
            back=f"/senders?days={days}&by={by}",
        )

    ACTION_VIEWS = {
        "open": (Category.NEEDS_ME, Category.HISTORICAL),
        "needs_me": (Category.NEEDS_ME,),
        "historical": (Category.HISTORICAL,),
        "handled": (Category.HANDLED,),
    }

    @app.get("/actions", response_class=HTMLResponse)
    async def actions_page(request: Request) -> HTMLResponse:
        view = request.query_params.get("view", "open")
        if view not in ACTION_VIEWS:
            view = "open"
        rows = store.action_threads(ACTION_VIEWS[view], limit=300)
        counts = {k: len(store.action_threads(v, limit=100_000)) for k, v in ACTION_VIEWS.items()}
        sizes = {m.thread_id: len(store.thread_messages(m.thread_id)) for m in rows}
        return render(request, "actions.html", rows=rows, view=view, counts=counts, sizes=sizes, handled=Category.HANDLED,
                      side=_side_counts())

    async def _thread_ids(request: Request) -> list[str]:
        form = await request.form()
        one = str(form.get("one", ""))  # a row's own button: just that conversation
        picked = [one] if one else [str(v) for v in form.getlist("thread")]
        return [t for t in picked if re.fullmatch(r"[A-Za-z0-9_-]{1,64}", t)]

    def _actions_back(form: dict[str, str]) -> str:
        v = form.get("view", "open")
        return f"/actions?view={v}" if v in ACTION_VIEWS else "/actions"

    @app.post("/actions/handled")
    async def actions_handled(request: Request):
        form = await form_or_403(request)
        if isinstance(form, HTMLResponse):
            return form
        back = _actions_back(form)
        ids = await _thread_ids(request)
        if not ids:
            return redirect(back, None, "Tick at least one conversation first.", "error")
        if mail is None:
            return redirect(back, None, "Marking Handled needs Gmail access (read-only copy).", "error")
        try:
            n = mark_handled(mail, store, config, ids)
        except Exception as e:  # noqa: BLE001
            return redirect(back, None, _gmail_error(e), "error")
        where = " and archived" if config.handled.archive else ""
        return redirect(back, None, f"Marked {n} conversation(s) Handled{where}.")

    @app.post("/actions/reopen")
    async def actions_reopen(request: Request):
        form = await form_or_403(request)
        if isinstance(form, HTMLResponse):
            return form
        back = _actions_back(form)
        ids = await _thread_ids(request)
        if not ids:
            return redirect(back, None, "Tick at least one conversation first.", "error")
        if mail is None:
            return redirect(back, None, "This needs Gmail access (read-only copy).", "error")
        try:
            n = reopen_handled(mail, store, config, ids)
        except Exception as e:  # noqa: BLE001
            return redirect(back, None, _gmail_error(e), "error")
        return redirect(back, None, f"Reopened {n} conversation(s); they're back in your Inbox.")

    def _side_counts() -> dict[str, int]:
        return {"waiting": len(store.sent_items(("waiting",), limit=100_000)),
                "support": len(store.support_items(("open",), limit=100_000))}

    @app.get("/waiting", response_class=HTMLResponse)
    async def waiting_page(request: Request) -> HTMLResponse:
        now = utcnow()
        rows = store.sent_items(("waiting",), limit=300)
        for r in rows:
            r["days"] = max(0, (now - r["sent_at"]).days)
            r["gmail_url"] = f"https://mail.google.com/mail/u/0/#all/{r['thread_id']}"
        pending = len(store.sent_items(("pending",), limit=100_000))
        return render(request, "waiting.html", rows=rows, pending=pending, side=_side_counts())

    @app.post("/waiting/stop")
    async def waiting_stop(request: Request):
        form = await form_or_403(request)
        if isinstance(form, HTMLResponse):
            return form
        mid = form.get("msg", "")
        if not re.fullmatch(r"[A-Za-z0-9_-]{1,64}", mid):
            return redirect("/waiting", None, "Unknown message.", "error")
        if mail is None:
            return redirect("/waiting", None, "This needs Gmail access (read-only copy).", "error")
        try:
            ok = stop_waiting(mail, store, config, mid, utcnow())
        except Exception as e:  # noqa: BLE001
            return redirect("/waiting", None, _gmail_error(e), "error")
        return redirect("/waiting", None, "Stopped waiting on that one." if ok else "It wasn't being tracked.",
                        "ok" if ok else "error")

    @app.get("/support", response_class=HTMLResponse)
    async def support_page(request: Request) -> HTMLResponse:
        now = utcnow()
        rows = store.support_items(("open",), limit=300)
        for r in rows:
            r["overdue"] = is_overdue(r, config, now)
            r["hours"] = int((now - r["received_at"]).total_seconds() // 3600)
            r["gmail_url"] = f"https://mail.google.com/mail/u/0/#all/{r['thread_id']}"
        rows.sort(key=lambda r: (not r["overdue"], r["received_at"]))
        answered = store.support_items(("answered",), since=now - timedelta(days=7), limit=100)
        for r in answered:
            r["gmail_url"] = f"https://mail.google.com/mail/u/0/#all/{r['thread_id']}"
        return render(request, "support.html", rows=rows, answered=answered, side=_side_counts())

    @app.get("/packages", response_class=HTMLResponse)
    async def packages_page(request: Request) -> HTMLResponse:
        return render(request, "packages.html", board=build_board(store, utcnow()))

    @app.get("/runs", response_class=HTMLResponse)
    async def runs_page(request: Request) -> HTMLResponse:
        return render(request, "runs.html", runs=store.runs(limit=100))

    return app


# ---------------------------------------------------------------------------
# serving
# ---------------------------------------------------------------------------
def _is_loopback(host: str) -> bool:
    h = host.strip().strip("[]").lower()
    if h == "localhost":
        return True
    try:
        return ipaddress.ip_address(h).is_loopback
    except ValueError:
        return False


def serve(
    store: Store,
    config: Config,
    mail: MailProvider | None = None,
    host: str = "127.0.0.1",
    port: int = 8765,
    demo: bool = False,
    allow_remote: bool = False,
) -> None:
    """Run the dashboard with uvicorn (blocking).

    Binding to anything other than loopback exposes your mail metadata to the
    network, so it is refused unless ``allow_remote=True``.
    """
    if not _is_loopback(host):
        if not allow_remote:
            raise ValueError(
                f"Refusing to serve the dashboard on {host!r}: it shows your mail and has no login. "
                "Use 127.0.0.1, or pass allow_remote=True if you really mean it."
            )
        print(
            f"WARNING: serving the inboxish dashboard on {host}:{port}. Anyone who can reach this "
            "address can read your mail metadata and change labels - there is no login.",
            file=sys.stderr,
        )
    import uvicorn

    app = create_app(store, config, mail=mail, demo=demo, trusted_hosts=["*"] if allow_remote else None)
    shown = f"[{host}]" if ":" in host else host
    print(f"inboxish dashboard: http://{shown}:{port}/  (Ctrl+C to stop)")
    uvicorn.run(app, host=host, port=port, log_level="warning")
