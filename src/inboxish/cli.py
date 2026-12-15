"""Command-line interface. Run `inboxish --help`."""

from __future__ import annotations

import argparse
import logging
import os
import sys
import webbrowser
from datetime import datetime, timedelta, timezone
from pathlib import Path

from . import __version__
from .config import Config, ConfigError, load_config
from .providers._google import describe_error

log = logging.getLogger("inboxish")

DEFAULT_STATE = os.environ.get("INBOXISH_STATE", str(Path.home() / ".local" / "share" / "inboxish" / "inboxish.db"))
EXAMPLE_CONFIG = Path(__file__).parent / "templates" / "config.example.yaml"


def _setup_logging(verbose: bool) -> None:
    logging.basicConfig(
        level=logging.DEBUG if verbose else logging.INFO,
        format="%(asctime)s %(levelname)-7s %(name)s: %(message)s",
        datefmt="%H:%M:%S",
    )
    # Third-party libraries can log URLs/bodies at DEBUG; keep them quiet.
    for noisy in ("googleapiclient", "google", "urllib3", "httpx", "httpcore", "anthropic"):
        logging.getLogger(noisy).setLevel(logging.WARNING)


def _store(path: str):
    from .store import Store

    return Store(path)


def _providers(args, config: Config):
    from .auth import build_providers

    return build_providers(config, token_path=getattr(args, "token", None))


def _llm(config: Config, disabled: bool):
    if disabled or not config.llm.enabled:
        return None
    has_key = bool(os.environ.get("ANTHROPIC_API_KEY") or os.environ.get("ANTHROPIC_AUTH_TOKEN"))
    if not has_key and os.environ.get("GITHUB_ACTIONS", "").lower() == "true":
        log.warning("ANTHROPIC_API_KEY secret not set; running with rules only (free).")
        return None
    try:
        # Locally, the SDK can also use an `ant auth login` profile.
        from .llm import ClaudeLLM

        return ClaudeLLM(config)
    except Exception as e:
        log.warning("Claude unavailable (%s); running with rules only.", type(e).__name__)
        return None


# ---------------------------------------------------------------------------
def cmd_init(args) -> int:
    dst = Path(args.path)
    if dst.exists() and not args.force:
        print(f"{dst} already exists (use --force to overwrite).")
        return 1
    dst.write_text(EXAMPLE_CONFIG.read_text())
    print(f"Wrote {dst}. Edit it, then run `inboxish doctor`.")
    return 0


def cmd_auth(args) -> int:
    from .auth import run_oauth_flow, secrets_for_github

    creds = run_oauth_flow(args.client_secrets, token_path=args.token, open_browser=not args.no_browser)
    print("Signed in. Token saved locally.")
    if args.print_secrets:
        print("\nAdd these as GitHub Actions secrets (Settings > Secrets and variables > Actions):\n")
        for k, v in secrets_for_github(creds).items():
            print(f"{k}={v}")
        print("\nKeep these private: anyone with them can read and modify your mail.")
    return 0


def cmd_run(args) -> int:
    from .brief import send_brief
    from .cleanup import weekly_archive
    from .digest import send_digest
    from .pipeline import Pipeline
    from .schedule import (
        brief_due,
        digest_due,
        mark_weekly_archive_done,
        weekly_archive_due,
    )

    config = load_config(args.config)
    if args.lookback_days:
        config.triage.lookback_days = args.lookback_days
    if args.max_messages:
        config.triage.max_per_run = max(1, args.max_messages)
    store = _store(args.state)
    mail, cal = _providers(args, config)
    llm = _llm(config, args.no_llm)
    now = datetime.now(timezone.utc)

    from .notify import Notifier

    notifier = Notifier(config, store, dry_run=args.dry_run)
    try:
        stats = Pipeline(config, store, mail, llm, dry_run=args.dry_run, notifier=notifier).run_triage()
        rc = 0 if stats.errors == 0 or stats.processed > 0 else 1
    except Exception as e:
        # A broken triage must not also cost the user their morning brief.
        # Only the exception type is logged: messages can quote email content.
        log.error("triage failed: %s", describe_error(e))
        rc = 1

    from .support import check_support
    from .waiting import track_waiting

    for name, step in (
        ("waiting on reply", lambda: track_waiting(mail, store, config, now, dry_run=args.dry_run)),
        ("support check", lambda: check_support(mail, store, config, notifier, now, dry_run=args.dry_run)),
    ):
        try:
            step()
        except Exception as e:
            log.error("%s failed: %s", name, describe_error(e))
            rc = 1
    if notifier.sent or notifier.failed:
        log.info("push notifications: %d sent, %d failed", notifier.sent, notifier.failed)

    if args.bulk_archive_days:
        from .cleanup import bulk_archive

        try:
            bulk_archive(mail, config, args.bulk_archive_days, dry_run=args.dry_run, mark_read=args.bulk_archive_mark_read)
        except Exception as e:
            log.error("bulk archive failed: %s", describe_error(e))
            rc = 1

    try:
        if (args.archive_now and config.weekly_archive.labels) or weekly_archive_due(config, store, now):
            weekly_archive(mail, config, dry_run=args.dry_run)
            if not args.dry_run:
                mark_weekly_archive_done(config, store, now)
    except Exception as e:
        log.error("weekly archive failed: %s", describe_error(e))
        rc = 1

    if not args.skip_reports:
        try:
            if args.force_brief or brief_due(config, store, mail, now):
                send_brief(config, store, mail, cal, now, dry_run=args.dry_run)
        except Exception as e:
            log.error("brief failed: %s", type(e).__name__)
            rc = 1
        try:
            if args.force_digest or digest_due(config, store, mail, now):
                # A fresh LLM wrapper so the digest's spend is tracked as its own run.
                from .models import RunStats

                dllm = _llm(config, args.no_llm)
                run_id = store.start_run("digest", args.dry_run)
                rs = RunStats(kind="digest", dry_run=args.dry_run)
                try:
                    send_digest(config, store, mail, dllm, now, dry_run=args.dry_run)
                except Exception:
                    rs.errors += 1
                    raise
                finally:  # record spend even when sending failed
                    if dllm is not None:
                        rs.add_usage(dllm.usage.calls, dllm.usage.input_tokens, dllm.usage.output_tokens, dllm.usage.cost_usd)
                    store.finish_run(run_id, rs)
        except Exception as e:
            log.error("digest failed: %s", type(e).__name__)
            rc = 1
    return rc


def _preview_or_send(args, kind: str) -> int:
    from .brief import build_brief, render_brief, send_brief
    from .digest import build_digest, render_digest, send_digest

    config = load_config(args.config)
    store = _store(args.state)
    now = datetime.now(timezone.utc)
    if args.send:
        mail, cal = _providers(args, config)
        if kind == "brief":
            send_brief(config, store, mail, cal, now)
        else:
            send_digest(config, store, mail, _llm(config, args.no_llm), now)
        print(f"{kind.capitalize()} sent.")
        return 0
    mail = cal = None
    if not args.offline:
        try:
            mail, cal = _providers(args, config)
        except Exception as e:
            print(f"(Gmail not available: {e}; previewing from local state only)", file=sys.stderr)
    if kind == "brief":
        subject, html, text = render_brief(config, build_brief(config, store, mail, cal, now))
    else:
        subject, html, text = render_digest(config, build_digest(config, store, None if args.no_llm else _llm(config, False), now))
    out = Path(args.out or f"{kind}-preview.html")
    out.write_text(html)
    print(f"Subject: {subject}\nWrote {out.resolve()}")
    if args.text:
        print("\n" + text)
    if args.open:
        webbrowser.open(out.resolve().as_uri())
    return 0


def cmd_brief(args) -> int:
    return _preview_or_send(args, "brief")


def cmd_digest(args) -> int:
    return _preview_or_send(args, "digest")


def cmd_dashboard(args) -> int:
    from .web.app import serve

    config = load_config(args.config)
    if args.pull:
        from .state import pull_state

        meta = pull_state(args.pull, args.state)
        print(f"Pulled state from {args.pull} (artifact created {meta['created_at']}).")
    if not Path(args.state).exists():
        print(f"No state at {args.state}. Run `inboxish run` first, pull it with --pull owner/repo, or try `inboxish demo`.")
        return 1
    store = _store(args.state)
    mail = None
    if not args.no_gmail:
        try:
            mail, _ = _providers(args, config)
        except Exception as e:
            print(f"Gmail not available ({e}); dashboard is read-only for Gmail.", file=sys.stderr)
    url = f"http://127.0.0.1:{args.port}"
    print(f"Dashboard: {url}  (Ctrl+C to stop)")
    if args.open:
        webbrowser.open(url)
    serve(store, config, mail, port=args.port)
    return 0


def cmd_demo(args) -> int:
    from .brief import build_brief, render_brief
    from .demo import run_demo
    from .digest import build_digest, render_digest

    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    db = out / "demo.db"
    db.unlink(missing_ok=True)
    config, store, mail, cal, llm = run_demo(str(db))
    now = datetime.now(timezone.utc)
    subject, html, _ = render_brief(config, build_brief(config, store, mail, cal, now))
    (out / "brief.html").write_text(html)
    dsubject, dhtml, _ = render_digest(config, build_digest(config, store, llm, now))
    (out / "digest.html").write_text(dhtml)
    print(f"Demo inbox triaged: {len(mail.messages)} messages, {len(mail.drafts)} reply drafts.")
    print(f"  Brief:  {(out / 'brief.html').resolve()}   ({subject})")
    print(f"  Digest: {(out / 'digest.html').resolve()}   ({dsubject})")
    if args.no_serve:
        return 0
    from .web.app import serve

    url = f"http://127.0.0.1:{args.port}"
    print(f"Dashboard (demo data): {url}  (Ctrl+C to stop)")
    if args.open:
        webbrowser.open(url)
    serve(store, config, mail, port=args.port, demo=True)
    return 0


def cmd_doctor(args) -> int:
    ok = True

    def check(name: str, fn):
        nonlocal ok
        try:
            detail = fn()
            print(f"  [ok]   {name}{': ' + detail if detail else ''}")
        except Exception as e:
            ok = False
            print(f"  [FAIL] {name}: {e}")

    print("inboxish doctor")
    config_holder: dict = {}

    def _cfg():
        config_holder["c"] = load_config(args.config)
        c = config_holder["c"]
        archiving = [k for k, v in c.triage.archive.items() if v] or ["none (label only)"]
        return f"timezone {c.timezone}, brief at {c.brief.time}, auto-archive: {', '.join(archiving)}"

    check("config", _cfg)
    config = config_holder.get("c") or Config()

    def _tz():
        from zoneinfo import ZoneInfo

        ZoneInfo(config.timezone)
        return ""

    check("timezone", _tz)

    def _gmail():
        mail, _ = _providers(args, config)
        config_holder["mail"] = mail
        return mail.my_address()

    check("Gmail sign-in", _gmail)

    def _labels():
        mail = config_holder.get("mail")
        if mail is None:
            raise RuntimeError("skipped (no Gmail)")
        ids = mail.list_inbox_ids(1, max_results=5)
        return f"inbox readable ({len(ids)} message(s) in the last day sampled)"

    check("Gmail access", _labels)

    def _claude():
        if not config.llm.enabled:
            return "disabled in config (rules only)"
        import anthropic

        client = anthropic.Anthropic()
        m = client.models.retrieve(config.llm.classify_model)
        return f"{m.id} reachable"

    check("Claude API", _claude)

    def _state():
        p = Path(args.state)
        if not p.exists():
            return f"{p} (will be created on first run)"
        s = _store(str(p))
        return f"{p}: {len(s.messages(limit=100000))} messages, spend this month ${s.spend_this_month():.2f}"

    check("state", _state)
    print("All good." if ok else "Some checks failed - see above.")
    return 0 if ok else 1


def cmd_stats(args) -> int:
    from .models import CATEGORY_ORDER

    store = _store(args.state)
    now = datetime.now(timezone.utc)
    since = now - timedelta(days=args.days)
    counts = store.category_counts(since)
    total, corrected = store.accuracy(since)
    print(f"Last {args.days} days: {total} messages triaged")
    for c in CATEGORY_ORDER:
        print(f"  {c.title:<11} {counts.get(c.value, 0):>5}")
    if total:
        print(f"Corrections: {corrected} ({100 * (1 - corrected / total):.1f}% left as-is)")
    print(f"AI spend this month: ${store.spend_this_month(now):.4f}")
    runs = store.runs(limit=1)
    if runs:
        r = runs[0]
        print(f"Last run: {r['kind']} at {r['started_at']} - processed {r['processed']}, errors {r['errors']}")
    return 0


def cmd_rules(args) -> int:
    import yaml

    from .models import Category

    store = _store(args.state)
    if args.action == "list":
        rows = store.learned_rules_detail()
        if not rows:
            print("No learned rules yet. Move a message to another Inboxish label in Gmail to teach one.")
        for r in rows:
            print(f"{r['key']:<45} -> {r['category']:<10} hits={r['hits']:<4} ({r['source']})")
    elif args.action == "add":
        if not args.who or not args.category:
            print("usage: inboxish rules add <address|@domain> <category>")
            return 2
        who = args.who.strip().lower()
        key = f"domain:{who.lstrip('@')}" if who.startswith("@") or "@" not in who else f"sender:{who}"
        store.upsert_rule(key, Category.parse(args.category), "manual")
        print(f"Added {key} -> {Category.parse(args.category).value}")
    elif args.action == "remove":
        store.delete_rule(args.who if ":" in (args.who or "") else f"sender:{args.who}")
        print("Removed (if it existed).")
    elif args.action == "export":
        out = []
        for r in store.learned_rules_detail():
            kind, _, val = r["key"].partition(":")
            out.append({"name": f"learned {val}", "from": val if kind == "sender" else f"*@{val}", "category": r["category"]})
        print(yaml.safe_dump({"rules": out}, sort_keys=False) if out else "# no learned rules")
    return 0


def cmd_state(args) -> int:
    from . import state as st

    if args.action == "keygen":
        print(st.generate_key())
        print("\nSave this as the GitHub Actions secret INBOXISH_STATE_KEY (and keep a copy to read state locally).", file=sys.stderr)
    elif args.action == "encrypt":
        st.encrypt_file(args.src, args.dst)
    elif args.action == "decrypt":
        st.decrypt_file(args.src, args.dst)
    elif args.action == "pull":
        if not args.repo:
            print("usage: inboxish state pull --repo owner/name [--state PATH]")
            return 2
        meta = st.pull_state(args.repo, args.state)
        print(f"Saved decrypted state to {args.state} (artifact from {meta['created_at']}).")
    return 0


# ---------------------------------------------------------------------------
def build_parser() -> argparse.ArgumentParser:
    p = argparse.ArgumentParser(prog="inboxish", description="AI email triage + morning brief for Gmail.")
    p.add_argument("--version", action="version", version=f"inboxish {__version__}")
    p.add_argument("-v", "--verbose", action="store_true", help="debug logging (may include message subjects when run locally)")
    sub = p.add_subparsers(dest="command", required=True)

    def common(sp, gmail=True):
        sp.add_argument("--config", help="config YAML (default: ./config.yaml, ~/.config/inboxish/config.yaml or $INBOXISH_CONFIG)")
        sp.add_argument("--state", default=DEFAULT_STATE, help=f"SQLite state file (default: {DEFAULT_STATE})")
        if gmail:
            sp.add_argument("--token", help="OAuth token file (default: ~/.config/inboxish/token.json)")

    sp = sub.add_parser("init", help="write an example config.yaml")
    sp.add_argument("path", nargs="?", default="config.yaml")
    sp.add_argument("--force", action="store_true")
    sp.set_defaults(fn=cmd_init)

    sp = sub.add_parser("auth", help="sign in to Google (one time, on your computer)")
    sp.add_argument("--client-secrets", required=True, help="OAuth client JSON downloaded from Google Cloud Console")
    sp.add_argument("--token", help="where to save the token")
    sp.add_argument("--no-browser", action="store_true")
    sp.add_argument("--print-secrets", action="store_true", help="print the values to paste into GitHub secrets")
    sp.set_defaults(fn=cmd_auth)

    sp = sub.add_parser("run", help="triage new mail; send the brief/digest when due")
    common(sp)
    sp.add_argument("--dry-run", action="store_true", help="classify and report, but change nothing in Gmail")
    sp.add_argument("--no-llm", action="store_true", help="rules only, no Claude calls")
    sp.add_argument("--lookback-days", type=int, help="override triage.lookback_days (e.g. 7 for a first backfill)")
    sp.add_argument("--max-messages", type=int, help="override triage.max_per_run (e.g. 1000 for a history backfill)")
    sp.add_argument("--force-brief", action="store_true")
    sp.add_argument("--force-digest", action="store_true")
    sp.add_argument("--archive-now", action="store_true", help="run the weekly archive now (if it has labels set)")
    sp.add_argument("--skip-reports", action="store_true", help="don't send the brief/digest even if due")
    sp.add_argument("--bulk-archive-days", type=int, default=0, metavar="N",
                    help="one-off: archive Inbox mail older than N days (except starred, Needs me, "
                         "Historical Action, Waiting on); try it with --dry-run first")
    sp.add_argument("--bulk-archive-mark-read", action="store_true", help="with --bulk-archive-days: also mark it read")
    sp.set_defaults(fn=cmd_run)

    for name, fn in (("brief", cmd_brief), ("digest", cmd_digest)):
        sp = sub.add_parser(name, help=f"preview (default) or send the {name} now")
        common(sp)
        sp.add_argument("--send", action="store_true", help="actually email it to yourself")
        sp.add_argument("--out", help="preview HTML path")
        sp.add_argument("--open", action="store_true", help="open the preview in a browser")
        sp.add_argument("--text", action="store_true", help="also print the plain-text version")
        sp.add_argument("--offline", action="store_true", help="don't contact Gmail/Calendar for the preview")
        sp.add_argument("--no-llm", action="store_true")
        sp.set_defaults(fn=fn)

    sp = sub.add_parser("dashboard", help="local web dashboard (127.0.0.1 only)")
    common(sp)
    sp.add_argument("--port", type=int, default=8765)
    sp.add_argument("--pull", metavar="OWNER/REPO", help="first download the latest encrypted state from GitHub Actions")
    sp.add_argument("--no-gmail", action="store_true", help="don't connect to Gmail (corrections stay local)")
    sp.add_argument("--open", action="store_true")
    sp.set_defaults(fn=cmd_dashboard)

    sp = sub.add_parser("demo", help="try everything on a fake inbox (no accounts, no cost)")
    sp.add_argument("--out", default="out/demo")
    sp.add_argument("--port", type=int, default=8765)
    sp.add_argument("--no-serve", action="store_true", help="just write the demo brief/digest HTML")
    sp.add_argument("--open", action="store_true")
    sp.set_defaults(fn=cmd_demo)

    sp = sub.add_parser("doctor", help="check config, Google sign-in, Claude access and state")
    common(sp)
    sp.set_defaults(fn=cmd_doctor)

    sp = sub.add_parser("stats", help="summary of recent triage")
    common(sp, gmail=False)
    sp.add_argument("--days", type=int, default=7)
    sp.set_defaults(fn=cmd_stats)

    sp = sub.add_parser("rules", help="list / add / remove / export learned rules")
    common(sp, gmail=False)
    sp.add_argument("action", choices=["list", "add", "remove", "export"])
    sp.add_argument("who", nargs="?", help="address, @domain, or rule key")
    sp.add_argument("category", nargs="?", help="needs_me | fyi | newsletter | receipt | junk")
    sp.set_defaults(fn=cmd_rules)

    sp = sub.add_parser("state", help="encrypted state helpers (keygen / encrypt / decrypt / pull)")
    sp.add_argument("action", choices=["keygen", "encrypt", "decrypt", "pull"])
    sp.add_argument("src", nargs="?")
    sp.add_argument("dst", nargs="?")
    sp.add_argument("--repo", help="owner/name for `pull`")
    sp.add_argument("--state", default=DEFAULT_STATE)
    sp.set_defaults(fn=cmd_state)
    return p


def main(argv: list[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    _setup_logging(getattr(args, "verbose", False))
    try:
        return int(args.fn(args) or 0)
    except KeyboardInterrupt:
        return 130
    except Exception as e:
        from .auth import AuthError
        from .state import StateError

        if isinstance(e, (AuthError, StateError, ConfigError)):
            print(f"error: {e}", file=sys.stderr)
            return 2
        raise


if __name__ == "__main__":
    sys.exit(main())
