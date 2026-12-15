from conftest import ME, NEWSLETTER_HEADERS, NOW, make_email

from inboxish.config import Config
from inboxish.llm import FakeLLM
from inboxish.models import Category, Classification, RunStats
from inboxish.pipeline import Pipeline, apply_correction


def labels(mail, mid):
    return mail.messages[mid].labels


def seed(mail):
    a = mail.add(make_email(sender="boss@corp.example", subject="Can you approve the budget?", body="Can you approve by Friday?"))
    n = mail.add(make_email(sender="news@weekly.example", subject="This week", headers=NEWSLETTER_HEADERS))
    r = mail.add(make_email(sender="orders@shop.example", subject="Your order has shipped",
                            body="Shipped via UPS 1Z999AA10123456784", headers={"auto-submitted": "auto-generated"}))
    j = mail.add(make_email(sender="deals@store.example", subject="Flash sale 50% off", headers=NEWSLETTER_HEADERS))
    return a, n, r, j


def test_labels_everything_and_is_idempotent(config, store, mail):
    a, n, r, j = seed(mail)
    p = Pipeline(config, store, mail, FakeLLM(config), now=NOW)
    stats = p.run_triage()
    assert stats.processed == 4 and stats.errors == 0
    assert config.label_for(Category.NEEDS_ME) in labels(mail, a.id)
    assert config.label_for(Category.NEWSLETTER) in labels(mail, n.id)
    assert config.label_for(Category.RECEIPT) in labels(mail, r.id)
    assert config.label_for(Category.JUNK) in labels(mail, j.id)
    # Nothing archived by default
    assert all("INBOX" in m.labels for m in mail.messages.values() if m.id in {a.id, n.id, r.id, j.id})
    # Second run: nothing new
    stats2 = Pipeline(config, store, mail, FakeLLM(config), now=NOW).run_triage()
    assert stats2.processed == 0


def test_dry_run_changes_nothing_in_gmail(config, store, mail):
    seed(mail)
    before = {k: list(v.labels) for k, v in mail.messages.items()}
    stats = Pipeline(config, store, mail, FakeLLM(config), dry_run=True, now=NOW).run_triage()
    assert stats.processed == 4
    assert {k: v.labels for k, v in mail.messages.items()} == before
    assert mail.modifications == [] and mail.drafts == []


def test_archives_only_enabled_confident_categories(store, mail):
    cfg = Config.model_validate({"triage": {"archive": {"junk": True, "newsletter": False}}})
    a, n, r, j = seed(mail)
    Pipeline(cfg, store, mail, None, now=NOW).run_triage()
    assert "INBOX" not in labels(mail, j.id)
    assert "INBOX" in labels(mail, n.id)
    assert "INBOX" in labels(mail, a.id)
    assert store.get_message(j.id).archived


def test_mark_read_on_archive(store, mail):
    cfg = Config.model_validate({"triage": {"archive": {"junk": True}, "mark_read_on_archive": True}})
    *_, j = seed(mail)
    Pipeline(cfg, store, mail, None, now=NOW).run_triage()
    assert "UNREAD" not in labels(mail, j.id)


def test_low_confidence_is_never_archived(store, mail):
    cfg = Config.model_validate({"triage": {"archive": {"newsletter": True}, "min_confidence_to_archive": 0.95}})
    _, n, _, _ = seed(mail)
    Pipeline(cfg, store, mail, None, now=NOW).run_triage()
    assert "INBOX" in labels(mail, n.id)  # heuristic confidence 0.86 < 0.95


def test_llm_only_sees_unsure_or_needs_me(config, store, mail):
    cfg = Config.model_validate({"rules": [{"name": "shop", "from": "orders@shop.example", "category": "receipt"}]})
    a, n, r, j = seed(mail)
    llm = FakeLLM(cfg)
    Pipeline(cfg, store, mail, llm, now=NOW).run_triage()
    sent = {i for batch in llm.classify_calls for i in batch}
    assert r.id not in sent  # matched a 0.99 config rule
    assert a.id in sent  # needs_me always gets a summary


def test_authoritative_rule_keeps_category_but_takes_llm_summary(store, mail):
    cfg = Config.model_validate({"vip_senders": ["boss@corp.example"]})
    a = mail.add(make_email(sender="boss@corp.example", subject="FYI", body="Nothing to do."))

    class Opinionated(FakeLLM):
        def classify(self, emails, hints, today):
            out = super().classify(emails, hints, today)
            for c in out.values():
                c.category = Category.JUNK
                c.summary = "boss summary"
            return out

    Pipeline(cfg, store, mail, Opinionated(cfg), now=NOW).run_triage()
    m = store.get_message(a.id)
    assert m.category == Category.NEEDS_ME
    assert m.summary == "boss summary"
    assert m.source == "rule:vip+llm"


def test_budget_exhausted_means_rules_only(store, mail):
    cfg = Config.model_validate({"llm": {"monthly_budget_usd": 1.0}})
    rid = store.start_run("triage")
    s = RunStats()
    s.cost_usd = 1.5
    store.finish_run(rid, s)
    seed(mail)
    llm = FakeLLM(cfg)
    stats = Pipeline(cfg, store, mail, llm, now=NOW).run_triage()
    assert llm.classify_calls == [] and llm.draft_calls == []
    assert stats.processed == 4


def test_llm_failure_falls_back_to_rules(config, store, mail):
    seed(mail)

    class Broken(FakeLLM):
        def classify(self, *a, **k):
            raise RuntimeError("boom")

    stats = Pipeline(config, store, mail, Broken(config), now=NOW).run_triage()
    assert stats.processed == 4 and stats.errors == 1


def test_package_extracted_without_llm(config, store, mail):
    _, _, r, _ = seed(mail)
    Pipeline(config, store, mail, None, now=NOW).run_triage()
    pkg = store.get_message(r.id).package
    assert pkg and pkg.carrier == "UPS" and pkg.tracking_number == "1Z999AA10123456784"


def test_feedback_learns_from_gmail_label_move(config, store, mail):
    n1 = mail.add(make_email(sender="news@weekly.example", subject="Issue 1", headers=NEWSLETTER_HEADERS))
    Pipeline(config, store, mail, None, now=NOW).run_triage()
    # User moves it from Newsletter to Junk-ish in Gmail
    mail.modify(n1.id, add=[config.label_for(Category.JUNK)], remove=[config.label_for(Category.NEWSLETTER)])
    n2 = mail.add(make_email(sender="news@weekly.example", subject="Issue 2", headers=NEWSLETTER_HEADERS))
    stats = Pipeline(config, store, mail, None, now=NOW).run_triage()
    assert stats.corrections_learned == 1
    assert store.get_message(n1.id).effective_category == Category.JUNK
    assert store.learned_rules()["sender:news@weekly.example"] == Category.JUNK
    m2 = store.get_message(n2.id)
    assert m2.category == Category.JUNK and m2.source == "learned"
    # Running again doesn't double count
    assert Pipeline(config, store, mail, None, now=NOW).run_triage().corrections_learned == 0


def test_feedback_tidies_when_user_adds_label_without_removing_ours(config, store, mail):
    n1 = mail.add(make_email(sender="news@weekly.example", headers=NEWSLETTER_HEADERS))
    Pipeline(config, store, mail, None, now=NOW).run_triage()
    mail.modify(n1.id, add=[config.label_for(Category.FYI)])
    Pipeline(config, store, mail, None, now=NOW).run_triage()
    assert config.label_for(Category.NEWSLETTER) not in labels(mail, n1.id)
    assert config.label_for(Category.FYI) in labels(mail, n1.id)


def test_feedback_ignores_ambiguous_multi_label(config, store, mail):
    n1 = mail.add(make_email(sender="news@weekly.example", headers=NEWSLETTER_HEADERS))
    Pipeline(config, store, mail, None, now=NOW).run_triage()
    mail.modify(n1.id, add=[config.label_for(Category.FYI), config.label_for(Category.JUNK)])
    assert Pipeline(config, store, mail, None, now=NOW).run_triage().corrections_learned == 0


def test_domain_rule_after_two_senders(config, store, mail):
    for i in range(2):
        m = mail.add(make_email(sender=f"person{i}@vendor.example", subject="hi", body="hello"))
        Pipeline(config, store, mail, None, now=NOW).run_triage()
        cur = store.get_message(m.id).effective_category
        mail.modify(m.id, add=[config.label_for(Category.JUNK)], remove=[config.label_for(cur)])
    Pipeline(config, store, mail, None, now=NOW).run_triage()
    assert store.learned_rules().get("domain:vendor.example") == Category.JUNK


def test_no_domain_rule_for_freemail(config, store):
    store.learn_from_correction("a@gmail.com", Category.JUNK)
    store.learn_from_correction("b@gmail.com", Category.JUNK)
    assert "domain:gmail.com" not in store.learned_rules()


def test_already_labeled_messages_are_remembered_not_redone(config, store, mail):
    mail.ensure_labels(config.all_labels)
    e = mail.add(make_email(labels=["UNREAD", config.label_for(Category.FYI)]))
    stats = Pipeline(config, store, mail, None, now=NOW).run_triage()
    assert stats.processed == 0 and stats.skipped == 1
    assert store.get_message(e.id).source == "existing-label"


def test_own_brief_is_skipped(config, store, mail):
    mail.ensure_labels(config.all_labels)
    mail.add(make_email(sender=ME, subject="Your inbox brief", labels=[config.brief_label]))
    assert Pipeline(config, store, mail, None, now=NOW).run_triage().processed == 0


def test_fetch_error_does_not_stop_run(config, store, mail):
    a, n, r, j = seed(mail)
    mail.fail_on = {n.id}
    stats = Pipeline(config, store, mail, None, now=NOW).run_triage()
    assert stats.processed == 3 and stats.errors == 1


def test_drafts_created_for_needs_reply_only_and_capped(store, mail):
    cfg = Config.model_validate({"drafts": {"max_per_run": 2}})
    for i in range(3):
        mail.add(make_email(sender=f"p{i}@corp.example", subject=f"Question {i}", body="Can you send the report?", hours_ago=i))
    mail.add(make_email(sender="news@weekly.example", headers=NEWSLETTER_HEADERS))
    llm = FakeLLM(cfg)
    stats = Pipeline(cfg, store, mail, llm, now=NOW).run_triage()
    assert stats.drafted == 2 and len(mail.drafts) == 2
    for d in mail.drafts:
        assert cfg.drafted_label in labels(mail, d.message_id)
        assert store.get_message(d.message_id).drafted
    assert len(store.drafts()) == 2


def test_no_draft_if_already_replied(config, store, mail):
    q = mail.add(make_email(sender="p@corp.example", subject="Q", body="Can you help?", hours_ago=3, thread_id="tq"))
    mail.add(make_email(sender=ME, subject="Re: Q", body="Sure", hours_ago=1, thread_id="tq", labels=["SENT"]))
    Pipeline(config, store, mail, FakeLLM(config), now=NOW).run_triage()
    assert not any(d.message_id == q.id for d in mail.drafts)


def test_drafts_disabled(store, mail):
    cfg = Config.model_validate({"drafts": {"enabled": False}})
    mail.add(make_email(sender="p@corp.example", body="Can you help?"))
    assert Pipeline(cfg, store, mail, FakeLLM(cfg), now=NOW).run_triage().drafted == 0


def test_run_is_recorded_with_spend(config, store, mail):
    seed(mail)
    Pipeline(config, store, mail, FakeLLM(config, cost_per_call=0.01), now=NOW).run_triage()
    run = store.runs()[0]
    assert run["kind"] == "triage" and run["processed"] == 4 and run["cost_usd"] > 0
    assert store.spend_this_month(NOW) > 0


def test_apply_correction_relabels_gmail(config, store, mail):
    _, n, _, _ = seed(mail)
    Pipeline(config, store, mail, None, now=NOW).run_triage()
    assert apply_correction(config, store, mail, n.id, Category.FYI)
    assert config.label_for(Category.FYI) in labels(mail, n.id)
    assert config.label_for(Category.NEWSLETTER) not in labels(mail, n.id)
    assert not apply_correction(config, store, mail, n.id, Category.FYI)  # no-op
    assert not apply_correction(config, store, mail, "missing", Category.FYI)


def test_classification_json_roundtrip(store):
    from inboxish.models import Deadline, PackageInfo

    e = make_email()
    c = Classification(Category.RECEIPT, 0.8, "llm", deadlines=[Deadline("pay", "2026-12-20")],
                       package=PackageInfo("UPS", "1Z", "shipped", "2026-12-16"))
    store.save_decision(e, c)
    m = store.get_message(e.id)
    assert m.deadlines[0].due_date().isoformat() == "2026-12-20"
    assert m.package.carrier == "UPS" and not m.package.is_delivered()


# ---- review fixes ---------------------------------------------------------------------------

class _SaysNeedsMe(FakeLLM):
    """An LLM that was talked into calling everything urgent (prompt injection)."""

    def classify(self, emails, hints, today):
        return {e.id: Classification(Category.NEEDS_ME, 0.99, "llm", needs_reply=True, summary="urgent") for e in emails}


class _SaysJunk(FakeLLM):
    def classify(self, emails, hints, today):
        return {e.id: Classification(Category.JUNK, 0.99, "llm", summary="junk") for e in emails}


def test_dry_run_does_not_mark_messages_done(config, store, mail):
    seed(mail)
    Pipeline(config, store, mail, FakeLLM(config), dry_run=True, now=NOW).run_triage()
    assert not store.known_ids(list(mail.messages))
    stats = Pipeline(config, store, mail, FakeLLM(config), now=NOW).run_triage()
    assert stats.processed == 4  # the real run still does the work


def test_dry_run_does_not_learn(config, store, mail):
    a, *_ = seed(mail)
    Pipeline(config, store, mail, None, now=NOW).run_triage()
    mail.modify(a.id, add=[config.label_for(Category.FYI)], remove=[config.label_for(Category.NEEDS_ME)])
    Pipeline(config, store, mail, None, dry_run=True, now=NOW).run_triage()
    assert store.corrections() == [] and store.learned_rules() == {}


def test_llm_overrule_cannot_archive_or_draft_bulk_mail(store, mail):
    cfg = Config.model_validate({"triage": {"archive": {"junk": True, "newsletter": True}}})
    n = mail.add(make_email(sender="news@weekly.example", subject="This week", headers=NEWSLETTER_HEADERS))
    p = mail.add(make_email(sender="pal@friend.example", subject="lunch?", body="Are you free Thursday?", to=[ME]))
    Pipeline(cfg, store, mail, _SaysNeedsMe(cfg), now=NOW).run_triage()
    assert cfg.label_for(Category.NEEDS_ME) in labels(mail, n.id)  # label follows Claude...
    assert "INBOX" in labels(mail, n.id)  # ...but it cannot archive on its own say-so
    assert not any(d.thread_id == n.thread_id for d in mail.drafts)  # ...nor buy a draft for bulk mail
    assert "INBOX" in labels(mail, p.id)


def test_llm_overrule_to_junk_does_not_archive(store, mail):
    cfg = Config.model_validate({"triage": {"archive": {"junk": True}}})
    p = mail.add(make_email(sender="pal@friend.example", subject="lunch?", body="Are you free Thursday?", to=[ME]))
    Pipeline(cfg, store, mail, _SaysJunk(cfg), now=NOW).run_triage()
    assert cfg.label_for(Category.JUNK) in labels(mail, p.id)
    assert "INBOX" in labels(mail, p.id)


def test_existing_label_case_insensitive(config, store, mail):
    m = mail.add(make_email(labels=["INBOX", "UNREAD", config.label_for(Category.RECEIPT).upper()]))
    mail.user_labels.add(config.label_for(Category.RECEIPT).upper())
    llm = FakeLLM(config)
    Pipeline(config, store, mail, llm, now=NOW).run_triage()
    assert store.get_message(m.id).category == Category.RECEIPT
    assert all(m.id not in call for call in llm.classify_calls)


def test_backfill_reaches_past_the_first_few_hundred(store, mail):
    cfg = Config.model_validate({"triage": {"max_per_run": 20, "lookback_days": 30}})
    for i in range(450):
        mail.add(make_email(sender=f"n{i}@news.example", headers=NEWSLETTER_HEADERS, hours_ago=1 + i))
    done = 0
    for _ in range(25):
        done += Pipeline(cfg, store, mail, None, now=NOW).run_triage().processed
    assert done == 450


def test_backfill_never_drafts_replies_to_old_mail(config, store, mail):
    old = mail.add(make_email(sender="pal@friend.example", subject="Can you help?", body="Can you help me move?", to=[ME], hours_ago=24 * 30))
    new = mail.add(make_email(sender="pal2@friend.example", subject="Can you help?", body="Can you help me move?", to=[ME], hours_ago=2))
    config.triage.lookback_days = 365
    llm = FakeLLM(config)
    Pipeline(config, store, mail, llm, now=NOW).run_triage()
    assert new.id in llm.draft_calls and old.id not in llm.draft_calls


def test_backfill_works_in_batches_and_stops_when_gmail_keeps_refusing(config, store, mail, monkeypatch):
    import inboxish.pipeline as pl
    from inboxish.pipeline import Pipeline

    monkeypatch.setattr(pl, "BATCH", 5)
    monkeypatch.setattr(pl, "MAX_FAILURES_IN_A_ROW", 3)
    ids = [mail.add(make_email(sender=f"s{i}@x.example", subject="hello", hours_ago=i + 1)).id for i in range(12)]
    real_get = mail.get_message
    refused = set(ids[5:])  # everything after the first batch fails

    def get(mid):
        if mid in refused:
            raise RuntimeError("rate limited")
        return real_get(mid)

    monkeypatch.setattr(mail, "get_message", get)
    stats = Pipeline(config, store, mail, None, now=NOW).run_triage()
    assert stats.processed == 5  # the first batch was sorted and saved
    assert stats.errors == 3  # then it gave up instead of hammering Gmail
    assert all(store.has_message(i) for i in ids[:5]) and not any(store.has_message(i) for i in ids[5:])


def test_backfill_stops_starting_batches_after_time_limit(config, store, mail, monkeypatch):
    import inboxish.pipeline as pl
    from inboxish.pipeline import Pipeline

    monkeypatch.setattr(pl, "BATCH", 4)
    for i in range(10):
        mail.add(make_email(sender=f"s{i}@x.example", subject="hello", hours_ago=i + 1))
    clock = iter(range(0, 100_000, 7200))  # each check is two hours later
    monkeypatch.setattr(pl.time, "monotonic", lambda: next(clock))
    stats = Pipeline(config, store, mail, None, now=NOW).run_triage()
    assert stats.processed == 4  # one batch, then the 60-minute limit


# ------------------------------------------------------------ historical action
HIST = "Inboxish/Historical Action"
NEEDS = "Inboxish/Needs me"


def _vip_cfg(**triage):
    from inboxish.config import Config

    return Config.model_validate({"timezone": "America/New_York", "vip_senders": ["boss@work.example"], "triage": triage})


def test_old_needs_me_mail_gets_historical_action(store, mail):
    from inboxish.pipeline import Pipeline

    cfg = _vip_cfg(lookback_days=60)
    new = mail.add(make_email(sender="boss@work.example", subject="Can you call me?", hours_ago=24 * 3))
    old = mail.add(make_email(sender="boss@work.example", subject="Can you call me?", hours_ago=24 * 45))
    Pipeline(cfg, store, mail, None, now=NOW).run_triage()
    assert NEEDS in mail.messages[new.id].labels and HIST not in mail.messages[new.id].labels
    assert HIST in mail.messages[old.id].labels and NEEDS not in mail.messages[old.id].labels
    assert store.get_message(old.id).effective_category == Category.HISTORICAL
    assert "INBOX" in mail.messages[old.id].labels  # never archived


def test_needs_me_mail_moves_to_historical_once_it_is_old(store, mail):
    from datetime import timedelta

    from inboxish.pipeline import Pipeline

    cfg = _vip_cfg(lookback_days=60)
    e = mail.add(make_email(sender="boss@work.example", subject="Can you call me?", hours_ago=24 * 20))
    Pipeline(cfg, store, mail, None, now=NOW).run_triage()
    assert NEEDS in mail.messages[e.id].labels
    later = NOW + timedelta(days=15)  # now 35 days old
    Pipeline(cfg, store, mail, None, now=later).run_triage()
    assert HIST in mail.messages[e.id].labels and NEEDS not in mail.messages[e.id].labels
    assert store.learned_rules() == {}  # age is not a lesson about the sender
    # you put it back in Needs me: that sticks, and nothing is learned from it either
    mail.modify(e.id, add=[NEEDS], remove=[HIST])
    Pipeline(cfg, store, mail, None, now=later).run_triage()
    Pipeline(cfg, store, mail, None, now=later + timedelta(days=1)).run_triage()
    assert NEEDS in mail.messages[e.id].labels and HIST not in mail.messages[e.id].labels
    assert store.get_message(e.id).effective_category == Category.NEEDS_ME
    assert store.learned_rules() == {}


def test_historical_can_be_turned_off(store, mail):
    from inboxish.pipeline import Pipeline

    cfg = _vip_cfg(needs_me_max_age_days=0, lookback_days=60)
    old = mail.add(make_email(sender="boss@work.example", subject="Can you call me?", hours_ago=24 * 45))
    Pipeline(cfg, store, mail, None, now=NOW).run_triage()
    assert NEEDS in mail.messages[old.id].labels


def test_empty_prefix_gives_plain_label_names():
    cfg = Config.model_validate({"labels": {"prefix": ""}, "tags": [{"name": "Pit Log", "from": ["*@pit.example"]}]})
    assert cfg.label_for(Category.NEEDS_ME) == "Needs me"
    assert cfg.tag_label("Pit Log") == "Pit Log"
    assert cfg.mute_label == "Inboxish/Mute"
    assert Config.model_validate({"labels": {"prefix": " /In box/ "}}).label_for(Category.FYI) == "In box/FYI"


def test_changing_prefix_renames_labels_and_mail_keeps_them(store, mail):
    old_cfg = Config.model_validate({"default_tags": False})
    a, n, r, j = seed(mail)
    Pipeline(old_cfg, store, mail, FakeLLM(old_cfg), now=NOW).run_triage()
    assert "Inboxish/Needs me" in labels(mail, a.id)

    new_cfg = Config.model_validate({"default_tags": False, "labels": {"prefix": ""}})
    Pipeline(new_cfg, store, mail, FakeLLM(new_cfg), now=NOW).run_triage()
    assert "Needs me" in labels(mail, a.id) and "Inboxish/Needs me" not in labels(mail, a.id)
    assert "Newsletter" in labels(mail, n.id)
    assert "Inboxish/Needs me" not in mail.user_labels
    assert store.get("label_prefix") == ""
    # Later runs don't rename again, and a newly sorted email gets the plain label.
    b = mail.add(make_email(sender="boss@corp.example", subject="Can you sign this?", body="Can you sign today?"))
    Pipeline(new_cfg, store, mail, FakeLLM(new_cfg), now=NOW).run_triage()
    assert "Needs me" in labels(mail, b.id)


def test_prefix_rename_skips_when_new_name_is_taken(store, mail):
    old_cfg = Config.model_validate({"default_tags": False})
    a, *_ = seed(mail)
    Pipeline(old_cfg, store, mail, FakeLLM(old_cfg), now=NOW).run_triage()
    mail.user_labels.add("Needs me")  # the user already had a label with that name
    new_cfg = Config.model_validate({"default_tags": False, "labels": {"prefix": ""}})
    Pipeline(new_cfg, store, mail, FakeLLM(new_cfg), now=NOW).run_triage()
    assert "Inboxish/Needs me" in labels(mail, a.id)  # left as it was, nothing lost


def test_empty_prefix_keeps_mute_and_keep_in_a_folder(store, mail):
    # Gmail refuses a label named "Mute", so these two stay "Inboxish/...".
    cfg = Config.model_validate({"default_tags": False, "labels": {"prefix": ""}})
    assert cfg.mute_label == "Inboxish/Mute" and cfg.keep_label == "Inboxish/Keep"
    assert ("Inboxish/Mute", "Inboxish/Mute") not in cfg.label_renames("Inboxish")
    assert all("Mute" not in pair[0] for pair in cfg.label_renames("Inboxish"))
    assert "Inboxish/Mute" in cfg.label_colors()[0]
