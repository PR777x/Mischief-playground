"""The triage run: learn from your corrections, fetch new mail, classify,
label (and optionally archive), draft replies. Idempotent and safe to run
every few minutes: a message is processed once, and anything already
carrying an inboxish label is never re-processed.
"""

from __future__ import annotations

import logging
import re
import time
from dataclasses import dataclass, field
from datetime import datetime, timedelta, timezone

from .alerts import security_alert_kind
from .classify.rules import classify_by_rules
from .classify.tags import keyword_tags, merge_tags
from .cleanup import apply_mute, can_mute, sweep_sender, sync_keeps, sync_mutes
from .config import Config
from .extract import extract_package
from .llm import LLM
from .models import Category, Classification, Decision, Email, RunStats
from .notify import Notifier, Push, sender_label
from .providers._google import describe_error
from .providers.base import MailProvider
from .store import Store

log = logging.getLogger(__name__)

# Rule sources whose CATEGORY must win over Claude's opinion (you told us).
AUTHORITATIVE_SOURCES = ("learned", "rule:")
BULK = (Category.NEWSLETTER, Category.JUNK, Category.RECEIPT)
BATCH = 200  # emails fetched, sorted and labeled at a time
LABEL_PREFIX_KEY = "label_prefix"
DEFAULT_PREFIX = "Inboxish"  # what older state, with no prefix saved, used
MAX_FAILURES_IN_A_ROW = 25


@dataclass
class Pipeline:
    config: Config
    store: Store
    mail: MailProvider
    llm: LLM | None = None
    dry_run: bool = False
    now: datetime | None = None
    decisions: list[Decision] = field(default_factory=list)
    _no_archive: set[str] = field(default_factory=set)  # Claude overruled the heuristics
    _no_draft: set[str] = field(default_factory=set)  # heuristics saw bulk mail, Claude said "needs me"
    _muted: set[str] = field(default_factory=set)
    _mute_marks: set[str] = field(default_factory=set)
    notifier: Notifier | None = None

    def __post_init__(self) -> None:
        if self.notifier is None:
            self.notifier = Notifier(self.config, self.store, dry_run=self.dry_run)

    # ------------------------------------------------------------------ utils
    def _now(self) -> datetime:
        return self.now or datetime.now(timezone.utc)

    def _content(self, s: str) -> str:
        """Redact message content from logs unless allowed (CI logs are public)."""
        return s if self.config.privacy.content_logging_allowed() else "[redacted]"

    def _llm_budget_left(self) -> float:
        return max(0.0, self.config.llm.monthly_budget_usd - self.store.spend_this_month(self._now()))

    # ------------------------------------------------------------------ main
    def run_triage(self) -> RunStats:
        stats = RunStats(kind="triage", dry_run=self.dry_run)
        run_id = self.store.start_run("triage", self.dry_run)
        try:
            if not self.dry_run:
                self._rename_labels()
                self.mail.ensure_labels(self.config.all_labels)
                self._color_labels()
            stats.corrections_learned = self.learn_from_feedback()
            self._age_needs_me(stats)
            newly_muted = self._update_mutes()
            sync_keeps(self.mail, self.store, self.config, dry_run=self.dry_run)
            # Work in batches (fetch, sort, label), so a big backfill saves its
            # progress as it goes and stops cleanly when its time is up.
            todo = self._pending_ids()
            started = time.monotonic()
            budget = self.config.triage.max_run_minutes * 60
            for i in range(0, len(todo), BATCH):
                if i and time.monotonic() - started > budget:
                    log.info(
                        "time limit reached (%d min): %d email(s) left for the next run",
                        self.config.triage.max_run_minutes, len(todo) - i,
                    )
                    break
                emails, gave_up = self._fetch(todo[i : i + BATCH], stats)
                if emails:
                    classifications = self._classify(emails, stats)
                    for email in emails:
                        try:
                            self._act(email, classifications[email.id], stats)
                        except Exception as e:  # keep going; one bad message must not stop the run
                            stats.errors += 1
                            log.exception("failed to act on a message: %s", type(e).__name__)
                if gave_up:
                    log.warning("Gmail keeps refusing requests (rate limit); stopping early, the rest will be picked up next run")
                    break
                if len(todo) > BATCH:
                    log.info("sorted %d of %d", min(i + BATCH, len(todo)), len(todo))
            self._draft_replies(stats)
            # After new mail is labeled, so it keeps its labels: clear out what's
            # left in the inbox from senders muted since the last run.
            stats.archived += self._sweep_muted(newly_muted)
        finally:
            if self.llm is not None:
                u = self.llm.usage
                stats.add_usage(u.calls, u.input_tokens, u.output_tokens, u.cost_usd)
            self.store.finish_run(run_id, stats)
        log.info(
            "triage done: processed=%d skipped=%d archived=%d drafted=%d learned=%d llm_calls=%d cost=$%.4f errors=%d%s",
            stats.processed,
            stats.skipped,
            stats.archived,
            stats.drafted,
            stats.corrections_learned,
            stats.llm_calls,
            stats.cost_usd,
            stats.errors,
            " (dry run)" if self.dry_run else "",
        )
        return stats

    def _notify_new(self, email: Email, cls: Classification, alert: str, site) -> None:
        """Pushes for new mail: security alerts, support email, VIPs. Mail older
        than a day (a backfill) is recorded for the brief but never pushed."""
        cfg, now = self.config, self._now()
        fresh = email.date >= now - timedelta(days=1)
        who = sender_label(email.sender_name, email.sender)
        subject = (email.subject or "(no subject)") if cfg.notify.include_subject else ""
        if alert:
            self.store.mark_notified("security_seen", email.id, email.date)
            if fresh:
                body = subject or "Open Gmail to read it."
                if alert == "subject":
                    body += "\nNot from a known security sender: check it's genuine before clicking anything."
                self.notifier.push(Push("security", email.id, f"Security alert from {who}", body,
                                        click=self._gmail_link(email), priority=4, tags="lock"), now)
        automated = bool(email.list_unsubscribe) or email.header("auto-submitted").lower() not in ("", "no") \
            or bool(re.match(r"(no-?reply|do-?not-?reply|notifications?|mailer-daemon)", email.sender, re.I))
        # A customer asking about an order can look like a receipt: only skip automated ones.
        if site is not None and cls.category not in (Category.JUNK, Category.NEWSLETTER) and not (
            cls.category == Category.RECEIPT and automated
        ):
            self.store.add_support(email.id, email.thread_id, site.name, email.date, now)
            if fresh and cfg.alerts.support_new:
                self.notifier.push(Push("support_new", email.id, f"New {site.name} support email",
                                        f"From {who}" + (f": {subject}" if subject else ""),
                                        click=self._gmail_link(email), priority=4, tags="envelope"), now)
        elif fresh and cfg.alerts.vip and cls.category == Category.NEEDS_ME and cfg.is_vip(email.sender) and not alert:
            self.notifier.push(Push("vip", email.id, f"{who} needs you", subject or "Open Gmail to read it.",
                                    click=self._gmail_link(email), priority=3, tags="star"), now)

    @staticmethod
    def _gmail_link(email: Email) -> str:
        return f"https://mail.google.com/mail/u/0/#all/{email.thread_id}"

    def _rename_labels(self) -> None:
        """After ``labels.prefix`` changes, rename inboxish's existing labels
        so mail keeps them (and their colors)."""
        prefix = self.config.labels.prefix
        old = self.store.get(LABEL_PREFIX_KEY, DEFAULT_PREFIX)
        if old == prefix:
            return
        renamed = skipped = 0
        for before, after in self.config.label_renames(old or ""):
            try:
                if self.mail.rename_label(before, after):
                    renamed += 1
                else:
                    skipped += 1
            except Exception as exc:  # noqa: BLE001 - retried next run
                log.warning("couldn't rename a label (%s); will try again next run", describe_error(exc))
                return
        if renamed:
            log.info("renamed %d label(s) for the new label prefix", renamed)
        if skipped:
            log.info("%d label(s) not renamed (not there yet, or the new name was taken)", skipped)
        self.store.set(LABEL_PREFIX_KEY, prefix)

    def _color_labels(self) -> None:
        colors, forced = self.config.label_colors()
        if not colors:
            return
        try:
            self.mail.set_label_colors(colors, forced)
        except Exception as e:  # colors are cosmetic; never fail a run over them
            log.warning("could not color labels: %s", type(e).__name__)

    # ----------------------------------------------------------- historical
    def _too_old(self, when: datetime) -> bool:
        days = self.config.triage.needs_me_max_age_days
        return bool(days) and when < self._now() - timedelta(days=days)

    def _age_needs_me(self, stats: RunStats) -> int:
        """Move "Needs me" mail that has grown too old to "Historical Action"."""
        days = self.config.triage.needs_me_max_age_days
        if not days or self.dry_run:
            return 0
        old = self.config.label_for(Category.NEEDS_ME)
        new = self.config.label_for(Category.HISTORICAL)
        moved = 0
        for mid in self.store.needs_me_older_than(self._now() - timedelta(days=days)):
            try:
                self.mail.modify(mid, add=[new], remove=[old])
            except Exception as e:
                if str(getattr(getattr(e, "resp", None), "status", "")) != "404":
                    stats.errors += 1
                    log.warning("could not move a message to Historical Action: %s", type(e).__name__)
                    continue
                # deleted in Gmail: just stop tracking it as Needs me
            self.store.move_to_historical(mid)
            moved += 1
        if moved:
            log.info("moved %d old Needs me message(s) to Historical Action", moved)
        return moved

    # ----------------------------------------------------------------- mute
    def _update_mutes(self) -> set[str]:
        """Pick up senders you muted with the Mute label. Returns the newly muted ones."""
        newly = sync_mutes(self.mail, self.store, self.config, dry_run=self.dry_run)
        self._mute_marks = set(self.store.mute_marks())
        me = self.mail.my_address()
        self._muted = {s for s in self.store.muted_senders() | newly if can_mute(self.config, s, me)}
        return newly & self._muted

    def _sweep_muted(self, senders: set[str]) -> int:
        """Clear newly muted senders' older mail out of the inbox. Returns how many."""
        if self.dry_run or not self.config.mute.clear_inbox:
            return 0
        cleared = 0
        for sender in sorted(senders):
            try:
                cleared += sweep_sender(self.mail, self.config, sender, keep_ids=self._mute_marks)
            except Exception as e:
                log.warning("could not clear a muted sender's inbox: %s", type(e).__name__)
        if cleared:
            log.info("cleared %d message(s) from newly muted senders", cleared)
        return cleared

    # ------------------------------------------------------------- feedback
    def learn_from_feedback(self) -> int:
        """If you moved a message from one Inboxish label to another in Gmail,
        record that as a correction and learn a sender rule from it."""
        window = self.config.triage.feedback_window_days
        seen: dict[str, set[Category]] = {}
        for cat in Category:
            # Mail you move back from Historical Action to Needs me is old by
            # definition, so the Needs me label is read further back.
            days, most = window, 500
            if cat == Category.NEEDS_ME and self.config.triage.needs_me_max_age_days:
                days = max(window, 3650)
            if cat in (Category.HISTORICAL, Category.HANDLED):
                # Old by nature: read back far, so marking (or unmarking) old
                # mail Handled is noticed.
                days, most = max(window, 3650), 5000
            try:
                ids = self.mail.list_ids_with_label(self.config.label_for(cat), days, max_results=most)
            except Exception as e:
                log.warning("could not read label %s for feedback: %s", cat.value, type(e).__name__)
                continue
            for mid in ids:
                seen.setdefault(mid, set()).add(cat)

        learned = 0
        for mid, cats in seen.items():
            stored = self.store.get_message(mid)
            if stored is None:
                continue
            current = stored.effective_category
            others = cats - {current}
            if len(others) != 1:
                continue  # unchanged, or ambiguous (several new labels): don't guess
            if stored.source == "existing-label" and current in cats:
                continue  # several labels found after a state reset: not a correction
            new_cat = next(iter(others))
            if self.dry_run:
                learned += 1  # would learn; state is left untouched in a dry run
                continue
            if self.store.record_correction(mid, new_cat, source="gmail"):
                learned += 1
                if new_cat == Category.HANDLED:
                    self._tidy_handled(mid)
                elif current in cats and not self.dry_run:
                    # You added the right label but left ours on: tidy up.
                    try:
                        self.mail.modify(mid, remove=[self.config.label_for(current)])
                    except Exception as e:
                        log.warning("could not remove stale label: %s", type(e).__name__)
        if learned:
            log.info("learned from %d label correction(s) made in Gmail", learned)
        return learned

    def _tidy_handled(self, msg_id: str) -> None:
        """You put Handled on an email in Gmail: take the action labels off
        (and archive it, if set)."""
        remove = [self.config.label_for(Category.NEEDS_ME), self.config.label_for(Category.HISTORICAL)]
        if self.config.handled.archive:
            remove.append("INBOX")
        try:
            self.mail.modify(msg_id, remove=remove)
        except Exception as e:  # noqa: BLE001
            log.warning("could not tidy a handled email: %s", describe_error(e))

    # ---------------------------------------------------------------- fetch
    def _pending_ids(self) -> list[str]:
        """Ids of inbox mail in the lookback window that haven't been sorted yet, newest first."""
        cfg = self.config.triage
        # Listing ids is cheap (500 per page); list generously so a backfill keeps
        # making progress past the newest few hundred already-known messages. A
        # history backfill (a long lookback) lists the whole window, so it never
        # stalls once the newest tens of thousands are sorted.
        limit = min(max(cfg.max_per_run * 20, 500), 20000)
        if cfg.lookback_days > 30:
            limit = 250_000
        ids = self.mail.list_inbox_ids(cfg.lookback_days, max_results=limit)
        known = self.store.known_ids(ids)
        return [i for i in ids if i not in known][: cfg.max_per_run]

    def _fetch(self, todo: list[str], stats: RunStats) -> tuple[list[Email], bool]:
        """Fetch these messages. Returns (emails to sort, gave_up): gave_up is True
        when Gmail refused so many in a row that carrying on is pointless."""
        ours = {label.lower() for label in self.config.all_labels}
        brief_label = self.config.brief_label.lower()
        emails: list[Email] = []
        failed_in_a_row = 0
        for mid in todo:
            try:
                e = self.mail.get_message(mid)
            except Exception as ex:
                stats.errors += 1
                failed_in_a_row += 1
                log.warning("could not fetch a message: %s", type(ex).__name__)
                if failed_in_a_row >= MAX_FAILURES_IN_A_ROW:
                    return emails, True
                continue
            failed_in_a_row = 0
            lowered = [label.lower() for label in e.labels]
            if brief_label in lowered:
                stats.skipped += 1  # our own brief / digest
                continue
            existing = [self.config.category_for_label(label) for label in e.labels if label.lower() in ours]
            existing = [c for c in existing if c is not None]
            if existing:
                # Labeled in an earlier life (e.g. state was reset). Remember, don't redo.
                stats.skipped += 1
                if not self.dry_run:
                    try:
                        self.store.save_decision(e, Classification(existing[0], 1.0, "existing-label", reason="already labeled"))
                    except Exception as ex:
                        stats.errors += 1
                        log.warning("could not record an already-labeled message: %s", type(ex).__name__)
                continue
            emails.append(e)
        return emails, False

    # ------------------------------------------------------------- classify
    def _classify(self, emails: list[Email], stats: RunStats) -> dict[str, Classification]:
        learned = self.store.learned_rules()
        me = self.mail.my_address()
        rule_results: dict[str, Classification] = {}
        for e in emails:
            rule_results[e.id] = classify_by_rules(e, self.config, learned, me)
            if rule_results[e.id].source == "learned":
                key = f"sender:{e.sender}" if f"sender:{e.sender}" in learned else f"domain:{e.sender_domain}"
                self.store.bump_rule_hit(key)

        # Who needs Claude? Unsure ones, plus "needs me" mail (for a summary & deadlines).
        threshold = self.config.llm.skip_llm_above_confidence
        to_llm = [
            e
            for e in emails
            if rule_results[e.id].confidence < threshold or rule_results[e.id].category == Category.NEEDS_ME
        ]
        llm_results: dict[str, Classification] = {}
        if to_llm and self.llm is not None and self.config.llm.enabled:
            budget_left = self._llm_budget_left()
            if budget_left <= 0:
                log.warning("monthly LLM budget ($%.2f) used up; rules only until next month", self.config.llm.monthly_budget_usd)
            else:
                if hasattr(self.llm, "budget_remaining"):
                    self.llm.budget_remaining = budget_left  # type: ignore[attr-defined]
                try:
                    llm_results = self.llm.classify(to_llm, rule_results, self._now())
                except Exception as e:
                    stats.errors += 1
                    log.warning("LLM classification failed (%s); using rules", type(e).__name__)

        final: dict[str, Classification] = {}
        for e in emails:
            r = rule_results[e.id]
            c = llm_results.get(e.id)
            if c is not None and not r.source.startswith(AUTHORITATIVE_SOURCES) and c.category != r.category:
                # Claude overruled the free heuristics. Accept the label, but an opinion that
                # could have been steered by text inside an email must not, on its own,
                # archive mail or spend money drafting a reply to bulk mail.
                self._no_archive.add(e.id)
                if c.category == Category.NEEDS_ME and r.category in BULK:
                    self._no_draft.add(e.id)
            if c is None:
                final[e.id] = r
            elif r.source.startswith(AUTHORITATIVE_SOURCES):
                # Your rules decide the bucket; Claude contributes the summary & details.
                c.category, c.confidence, c.source = r.category, r.confidence, r.source + "+llm"
                c.reason = r.reason
                final[e.id] = c
            else:
                final[e.id] = c
            if final[e.id].package is None and final[e.id].category in (Category.RECEIPT, Category.FYI, Category.NEEDS_ME):
                final[e.id].package = extract_package(e)
            if final[e.id].category == Category.NEEDS_ME and self._too_old(e.date):
                final[e.id].category = Category.HISTORICAL
                final[e.id].reason = (final[e.id].reason + "; " if final[e.id].reason else "") + "too old to need you now"
            # Claude's tags (if it read this email) plus keyword/sender matches.
            final[e.id].tags = merge_tags(self.config, keyword_tags(e, final[e.id], self.config), final[e.id].tags)
        return final

    # ------------------------------------------------------------------ act
    def _act(self, email: Email, cls: Classification, stats: RunStats) -> None:
        cfg = self.config
        label = cfg.label_for(cls.category)
        muted = email.sender in self._muted
        alert = security_alert_kind(email, cls.tags, cfg)
        site = cfg.support_site(email.recipients, cls.tags)
        archive = (muted and not alert) or (
            not alert
            and (cfg.triage.should_archive(cls.category) or (cls.category not in (Category.NEEDS_ME, Category.HISTORICAL) and cfg.archive_tag(cls.tags)))
            and cls.confidence >= cfg.triage.min_confidence_to_archive
            and cls.source not in ("fallback",)
            and not cls.needs_reply
            and email.id not in self._no_archive
        )
        remove: list[str] = []
        if archive and not muted:
            remove.append("INBOX")
            if cfg.triage.mark_read_on_archive:
                remove.append("UNREAD")
        add = [label] + [cfg.tag_label(t) for t in cls.tags]
        if not self.dry_run:
            self.mail.modify(email.id, add=add, remove=remove)
            if muted:  # you muted this sender: archive or trash, as configured
                apply_mute(self.mail, cfg, email.id, keep_ids=self._mute_marks)
        if not self.dry_run:
            self.store.save_decision(email, cls, archived=archive)
            self._notify_new(email, cls, alert, site)
        self.decisions.append(Decision(email, cls, labels_added=add, archived=archive))
        stats.processed += 1
        stats.count(cls.category)
        if archive:
            stats.archived += 1
        log.debug(
            "%s -> %s (%.2f, %s)%s",
            self._content(f"{email.sender}: {email.subject}"),
            cls.category.value,
            cls.confidence,
            cls.source,
            " [archived]" if archive else "",
        )

    # --------------------------------------------------------------- drafts
    def _draft_replies(self, stats: RunStats) -> None:
        dcfg = self.config.drafts
        if not dcfg.enabled or self.llm is None or not self.config.llm.enabled or self.dry_run:
            return
        if self._llm_budget_left() - (self.llm.usage.cost_usd if self.llm else 0) <= 0:
            return
        oldest = self._now() - timedelta(days=dcfg.max_age_days)
        def site_of(d: Decision):
            return self.config.support_site(d.email.recipients, d.classification.tags)

        candidates = [
            d
            for d in self.decisions
            if d.classification.category == Category.NEEDS_ME
            and (d.classification.needs_reply or site_of(d) is not None)
            and d.email.id not in self._no_draft
            and d.email.sender not in self._muted
            and d.email.date >= oldest  # a backfill must not draft replies to old conversations
        ]
        # Support email first (customers are waiting), then newest first.
        candidates.sort(key=lambda d: (site_of(d) is None, -d.email.date.timestamp()))
        for d in candidates[: dcfg.max_per_run]:
            try:
                if self.mail.thread_has_reply_from_me(d.email.thread_id, d.email.date):
                    continue
                site = site_of(d)
                thread = self.mail.get_thread(d.email.thread_id)
                body = self.llm.draft_reply(d.email, thread, user_address=self.mail.my_address(), support=site)
                if not body:
                    continue
                if site is not None and site.from_address:
                    draft_id = self.mail.create_draft(d.email, body, from_address=site.from_address)
                else:
                    draft_id = self.mail.create_draft(d.email, body)
                self.mail.modify(d.email.id, add=[self.config.drafted_label])
                model = getattr(self.config.llm, "draft_model", "")
                self.store.mark_drafted(d.email.id, draft_id, model)
                d.drafted = True
                stats.drafted += 1
            except Exception as e:
                stats.errors += 1
                log.warning("drafting a reply failed: %s", type(e).__name__)


def apply_correction(
    config: Config, store: Store, mail: MailProvider | None, msg_id: str, new_category: Category, source: str = "dashboard"
) -> bool:
    """Correct a message's category everywhere: store (+ learned rule) and Gmail labels."""
    m = store.get_message(msg_id)
    if m is None:
        return False
    old = m.effective_category
    changed = store.record_correction(msg_id, new_category, source=source)
    if changed and mail is not None:
        mail.ensure_labels(config.category_labels)
        mail.modify(msg_id, add=[config.label_for(new_category)], remove=[config.label_for(old)])
    return changed


def since_hours(now: datetime, hours: int) -> datetime:
    return now - timedelta(hours=hours)
