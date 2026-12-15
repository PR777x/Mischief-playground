from datetime import timedelta

from conftest import ME, NOW, make_email

from inboxish.config import Config
from inboxish.waiting import expects_reply, new_text, stop_waiting, track_waiting


def sent(mail, body="Can you send the contract?", hours_ago=24 * 4, to=("jane@acme.example",), **kw):
    e = make_email(sender=ME, body=body, hours_ago=hours_ago, to=list(to), labels=["SENT"], **kw)
    e.labels = ["SENT"]
    return mail.add(e)


def reply(mail, to_msg, sender="jane@acme.example", hours_ago=1):
    return mail.add(make_email(sender=sender, thread_id=to_msg.thread_id, hours_ago=hours_ago))


def test_expects_reply_reads_only_new_text():
    assert expects_reply(make_email(body="Thanks!\n\nOn Mon, Jane wrote:\n> Can you call me?")) is False
    assert expects_reply(make_email(body="Let me know what works.")) is True
    assert expects_reply(make_email(body="Sounds good.", subject="Accepted: Lunch?")) is False
    assert new_text("Hi\n> quoted") == "Hi\n"


def test_labels_after_after_days_and_clears_on_reply(config, store, mail):
    s = sent(mail)
    st = track_waiting(mail, store, config, NOW)
    assert st.tracked == 1 and st.now_waiting == 1
    assert config.waiting_label in mail.messages[s.id].labels
    # Run again: nothing new
    assert track_waiting(mail, store, config, NOW).now_waiting == 0
    reply(mail, s)
    st = track_waiting(mail, store, config, NOW + timedelta(minutes=15))
    assert st.replied == 1
    assert config.waiting_label not in mail.messages[s.id].labels
    assert store.sent_item(s.id)["state"] == "replied"


def test_not_yet_due_and_statements_are_not_tracked(config, store, mail):
    recent = sent(mail, hours_ago=5)
    statement = sent(mail, body="Here are the files, all done.")
    track_waiting(mail, store, config, NOW)
    assert config.waiting_label not in mail.messages[recent.id].labels
    assert store.sent_item(recent.id)["state"] == "pending"
    assert store.sent_item(statement.id)["state"] == "ignored"


def test_follow_up_supersedes_and_removing_label_dismisses(config, store, mail):
    a = sent(mail, hours_ago=24 * 6)
    track_waiting(mail, store, config, NOW)
    assert config.waiting_label in mail.messages[a.id].labels
    b = sent(mail, body="Any update?", hours_ago=24 * 3.5, thread_id=a.thread_id)
    st = track_waiting(mail, store, config, NOW)
    assert st.superseded == 1 and config.waiting_label not in mail.messages[a.id].labels
    assert config.waiting_label in mail.messages[b.id].labels
    mail.modify(b.id, remove=[config.waiting_label])  # you took it off in Gmail
    assert track_waiting(mail, store, config, NOW).dismissed == 1
    assert store.sent_item(b.id)["state"] == "dismissed"


def test_noreply_and_self_are_skipped(config, store, mail):
    s = sent(mail, to=("no-reply@shop.example", ME))
    track_waiting(mail, store, config, NOW)
    assert store.sent_item(s.id)["state"] == "ignored"


def test_dry_run_and_disabled(store, mail):
    s = sent(mail)
    c = Config.model_validate({"waiting": {"enabled": False}})
    assert track_waiting(mail, store, c, NOW).tracked == 0
    c2 = Config.model_validate({})
    assert track_waiting(mail, store, c2, NOW, dry_run=True).tracked == 1
    assert store.sent_item(s.id) is None and c2.waiting_label not in mail.messages[s.id].labels


def test_stop_waiting(config, store, mail):
    s = sent(mail)
    track_waiting(mail, store, config, NOW)
    assert stop_waiting(mail, store, config, s.id, NOW) is True
    assert config.waiting_label not in mail.messages[s.id].labels
    assert stop_waiting(mail, store, config, s.id, NOW) is False
