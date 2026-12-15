from __future__ import annotations

import base64
import email
import email.policy
import email.utils
from datetime import UTC, datetime, timedelta

import pytest
from google_fakes import FakeGmailService, b64, http_error
from googleapiclient.errors import HttpError

from inboxish.models import Email
from inboxish.providers.base import MailProvider
from inboxish.providers.gmail import GmailProvider, html_to_text


def hdrs(**kw: str) -> list[dict[str, str]]:
    return [{"name": k.replace("_", "-"), "value": v} for k, v in kw.items()]


def make_provider(svc: FakeGmailService | None = None) -> tuple[GmailProvider, FakeGmailService, list[float]]:
    svc = svc or FakeGmailService()
    sleeps: list[float] = []
    return GmailProvider(service=svc, sleep=sleeps.append), svc, sleeps


def ms(dt: datetime) -> str:
    return str(int(dt.timestamp() * 1000))


def decode_raw(raw: str) -> email.message.EmailMessage:
    data = base64.urlsafe_b64decode(raw + "=" * (-len(raw) % 4))
    return email.message_from_bytes(data, policy=email.policy.default)


def test_satisfies_protocol() -> None:
    p, _, _ = make_provider()
    assert isinstance(p, MailProvider)


def test_requires_credentials_or_service() -> None:
    with pytest.raises(ValueError):
        GmailProvider()


# ---------------------------------------------------------------- parsing ---


def test_plain_message_headers_and_display_names() -> None:
    p, svc, _ = make_provider()
    lid = svc.add_user_label("Inboxish/Needs me")
    svc.messages["m1"] = {
        "id": "m1",
        "threadId": "t1",
        "labelIds": ["INBOX", "UNREAD", lid],
        "snippet": "Hi &amp; hello &#39;there&#39;",
        "internalDate": ms(datetime(2026, 12, 14, 14, 30, tzinfo=UTC)),
        "payload": {
            "mimeType": "text/plain",
            "headers": hdrs(
                From='"Doe, Jane" <Jane.Doe@Example.COM>',
                To="Me <me@example.com>, other@x.org",
                Cc="A B <ab@x.org>",
                Subject="Lunch?",
                Date="Mon, 14 Dec 2026 09:30:00 -0500",
                Message_ID="<abc@mail>",
            )
            + [{"name": "Received", "value": "first"}, {"name": "received", "value": "second"}],
            "body": {"data": b64("Hello there\r\nSee you")},
        },
    }
    e = p.get_message("m1")
    assert e.id == "m1" and e.thread_id == "t1"
    assert e.sender == "jane.doe@example.com"
    assert e.sender_name == "Doe, Jane"
    assert e.to == ["me@example.com", "other@x.org"]
    assert e.cc == ["ab@x.org"]
    assert e.subject == "Lunch?"
    assert e.date == datetime(2026, 12, 14, 14, 30, tzinfo=UTC)
    assert e.date.tzinfo is not None
    assert e.snippet == "Hi & hello 'there'"
    assert e.body_text == "Hello there\nSee you"
    assert e.labels == ["INBOX", "UNREAD", "Inboxish/Needs me"]
    assert e.headers["message-id"] == "<abc@mail>"
    assert e.headers["received"] == "first"  # first occurrence wins
    assert e.header("Subject") == "Lunch?"
    assert e.has_attachments is False
    assert e.is_unread and e.in_inbox


def test_date_falls_back_to_internal_date() -> None:
    p, svc, _ = make_provider()
    when = datetime(2026, 1, 2, 3, 4, 5, tzinfo=UTC)
    svc.messages["m"] = {
        "id": "m",
        "threadId": "t",
        "internalDate": ms(when),
        "payload": {"mimeType": "text/plain", "headers": hdrs(From="x@y.z", Date="not a date"), "body": {}},
    }
    e = p.get_message("m")
    assert e.date == when
    assert e.body_text == ""


def test_html_only_message_converted_to_text() -> None:
    p, svc, _ = make_provider()
    page = (
        "<html><head><title>T</title><style>p{color:red}</style></head><body>"
        "<h1>Big&nbsp;news</h1><p>Hello   <b>world</b> &amp; friends</p>"
        "<script>alert('x')</script><ul><li>one</li><li>two</li></ul>line<br>break</body></html>"
    )
    svc.messages["h"] = {
        "id": "h",
        "threadId": "h",
        "payload": {
            "mimeType": "text/html",
            "headers": hdrs(From="a@b.c", Content_Type='text/html; charset="utf-8"'),
            "body": {"data": b64(page)},
        },
    }
    body = p.get_message("h").body_text
    assert "alert" not in body and "color" not in body and "T\n" not in body
    assert body == "Big news\n\nHello world & friends\n\none\n\ntwo\n\nline\nbreak"


def test_html_to_text_collapses_blank_lines() -> None:
    assert html_to_text("<div><div><p>a</p></div></div><p>b</p>") == "a\n\nb"
    assert html_to_text("x &lt;y&gt; &#x27;z&#x27;") == "x <y> 'z'"


def test_nested_multipart_prefers_plain_and_detects_attachment() -> None:
    p, svc, _ = make_provider()
    svc.messages["n"] = {
        "id": "n",
        "threadId": "n",
        "payload": {
            "mimeType": "multipart/mixed",
            "headers": hdrs(From="Bob <bob@x.org>", Subject="Report"),
            "body": {"size": 0},
            "parts": [
                {
                    "mimeType": "multipart/alternative",
                    "filename": "",
                    "headers": [],
                    "body": {"size": 0},
                    "parts": [
                        {"mimeType": "text/plain", "filename": "", "headers": [], "body": {"data": b64("Plain body")}},
                        {"mimeType": "text/html", "filename": "", "headers": [], "body": {"data": b64("<p>HTML body</p>")}},
                    ],
                },
                {
                    "mimeType": "text/plain",
                    "filename": "notes.txt",
                    "headers": hdrs(Content_Disposition='attachment; filename="notes.txt"'),
                    "body": {"attachmentId": "att1", "size": 10},
                },
            ],
        },
    }
    e = p.get_message("n")
    assert e.body_text == "Plain body"
    assert e.has_attachments is True


def test_non_utf8_charset_decoded() -> None:
    p, svc, _ = make_provider()
    text = "Grüße aus Köln – ça va?"
    svc.messages["c"] = {
        "id": "c",
        "threadId": "c",
        "payload": {
            "mimeType": "multipart/alternative",
            "headers": hdrs(From="k@de.de"),
            "parts": [
                {
                    "mimeType": "text/plain",
                    "headers": hdrs(Content_Type="text/plain; charset=windows-1252"),
                    "body": {"data": b64(text.encode("cp1252"))},
                },
                {
                    "mimeType": "text/plain",
                    "headers": hdrs(Content_Type="text/plain; charset=x-bogus-charset"),
                    "body": {"data": b64(b"ok \xff")},
                },
            ],
        },
    }
    body = p.get_message("c").body_text
    assert body.startswith(text)
    assert "ok �" in body  # unknown charset -> utf-8 with replacement


# ----------------------------------------------------------------- labels ---


def test_ensure_labels_creates_only_missing() -> None:
    p, svc, _ = make_provider()
    svc.add_user_label("Inboxish")
    svc.add_user_label("Inboxish/FYI")
    p.ensure_labels(["Inboxish/FYI", "Inboxish/Needs me", "INBOX", "Other/Deep/Leaf"])
    created = [kw["body"] for kw in svc.calls_to("labels.create")]
    assert [b["name"] for b in created] == ["Inboxish/Needs me", "Other", "Other/Deep", "Other/Deep/Leaf"]
    assert all(b["labelListVisibility"] == "labelShow" and b["messageListVisibility"] == "show" for b in created)
    # second call is a no-op and served from the refreshed cache
    n_calls = len(svc.calls)
    p.ensure_labels(["Inboxish/Needs me", "Other/Deep/Leaf"])
    assert len(svc.calls) == n_calls


def test_ensure_labels_tolerates_conflict() -> None:
    p, svc, _ = make_provider()
    svc.errors["labels.create"].append(http_error(409))
    p.ensure_labels(["Solo"])  # should not raise


def test_modify_maps_names_to_ids_and_unknown_raises() -> None:
    p, svc, _ = make_provider()
    lid = svc.add_user_label("Inboxish/Junk-ish", "Label_9")
    svc.messages["m"] = {"id": "m", "labelIds": ["INBOX", "UNREAD"]}
    p.modify("m", add=["Inboxish/Junk-ish"], remove=["INBOX", "UNREAD", "Never/Existed"])
    body = svc.calls_to("messages.modify")[-1]["body"]
    assert body == {"addLabelIds": [lid], "removeLabelIds": ["INBOX", "UNREAD"]}
    assert svc.messages["m"]["labelIds"] == [lid]
    with pytest.raises(KeyError):
        p.modify("m", add=["Nope"])


def test_label_cache_refreshes_when_label_created_elsewhere() -> None:
    p, svc, _ = make_provider()
    p.ensure_labels([])  # nothing
    assert p.list_ids_with_label("Later", 7) == []
    svc.add_user_label("Later", "Label_L")
    svc.list_pages = [{"messages": [{"id": "x"}]}]
    assert p.list_ids_with_label("Later", 7) == ["x"]


def test_get_labels_skips_404() -> None:
    p, svc, _ = make_provider()
    lid = svc.add_user_label("Inboxish/FYI")
    svc.messages["a"] = {"id": "a", "labelIds": ["INBOX", lid]}
    svc.messages["b"] = {"id": "b", "labelIds": ["SENT"]}
    out = p.get_labels(["a", "gone", "b"])
    assert out == {"a": ["INBOX", "Inboxish/FYI"], "b": ["SENT"]}
    assert all(kw["format"] == "minimal" for kw in svc.calls_to("messages.get"))


def test_get_labels_reraises_other_errors() -> None:
    p, svc, _ = make_provider()
    svc.messages["a"] = {"id": "a", "labelIds": []}
    svc.errors["messages.get"].append(http_error(403))
    with pytest.raises(HttpError):
        p.get_labels(["a"])


# ---------------------------------------------------------------- listing ---


def test_list_inbox_ids_paginates_and_caps() -> None:
    p, svc, _ = make_provider()
    svc.list_pages = [
        {"messages": [{"id": "1"}, {"id": "2"}], "nextPageToken": "1"},
        {"messages": [{"id": "3"}, {"id": "4"}], "nextPageToken": "2"},
        {"messages": [{"id": "5"}]},
    ]
    assert p.list_inbox_ids(3) == ["1", "2", "3", "4", "5"]
    calls = svc.calls_to("messages.list")
    assert calls[0]["q"] == "in:inbox newer_than:3d"
    assert "pageToken" not in calls[0] and calls[1]["pageToken"] == "1" and calls[2]["pageToken"] == "2"

    svc.calls.clear()
    assert p.list_inbox_ids(3, max_results=3) == ["1", "2", "3"]
    calls = svc.calls_to("messages.list")
    assert len(calls) == 2
    assert calls[0]["maxResults"] == 3 and calls[1]["maxResults"] == 1


@pytest.mark.parametrize(
    ("unread", "q"), [(None, "newer_than:14d"), (True, "newer_than:14d is:unread"), (False, "newer_than:14d -is:unread")]
)
def test_list_ids_with_label_uses_label_ids(unread: bool | None, q: str) -> None:
    p, svc, _ = make_provider()
    lid = svc.add_user_label("Inboxish/Needs me", "Label_42")
    svc.list_pages = [{"messages": [{"id": "a"}]}]
    assert p.list_ids_with_label("Inboxish/Needs me", 14, unread=unread) == ["a"]
    call = svc.calls_to("messages.list")[0]
    assert call["labelIds"] == [lid]
    assert call["q"] == q


def test_list_ids_with_missing_label_returns_empty() -> None:
    p, svc, _ = make_provider()
    assert p.list_ids_with_label("Inboxish/Nope", 14) == []
    assert svc.calls_to("messages.list") == []


def test_list_ids_with_system_label() -> None:
    p, svc, _ = make_provider()
    svc.list_pages = [{"messages": [{"id": "s"}]}]
    assert p.list_ids_with_label("STARRED", 30, unread=True) == ["s"]
    assert svc.calls_to("messages.list")[0]["labelIds"] == ["STARRED"]


# ---------------------------------------------------------------- threads ---


def test_thread_has_reply_from_me() -> None:
    p, svc, _ = make_provider()
    t0 = datetime(2026, 12, 1, 12, tzinfo=UTC)
    svc.threads["t"] = {
        "id": "t",
        "messages": [
            {"id": "1", "labelIds": ["INBOX"], "internalDate": ms(t0)},
            {"id": "2", "labelIds": ["SENT"], "internalDate": ms(t0 + timedelta(hours=1))},
            {"id": "3", "labelIds": ["INBOX"], "internalDate": ms(t0 + timedelta(hours=5))},
        ],
    }
    assert p.thread_has_reply_from_me("t", t0) is True
    assert p.thread_has_reply_from_me("t", t0 + timedelta(hours=1)) is False  # strictly after
    assert p.thread_has_reply_from_me("t", (t0 - timedelta(days=1)).replace(tzinfo=None)) is True
    call = svc.calls_to("threads.get")[0]
    assert call["format"] == "metadata" and call["metadataHeaders"] == ["From", "Date"]


def test_get_thread_oldest_first() -> None:
    p, svc, _ = make_provider()

    def msg(mid: str, date: str) -> dict:
        return {
            "id": mid,
            "threadId": "t",
            "labelIds": ["INBOX"],
            "internalDate": ms(email.utils.parsedate_to_datetime(date)),
            "payload": {"mimeType": "text/plain", "headers": hdrs(From="a@b.c", Date=date), "body": {"data": b64(mid)}},
        }

    svc.threads["t"] = {
        "id": "t",
        "messages": [msg("late", "Tue, 15 Dec 2026 10:00:00 +0000"), msg("early", "Mon, 14 Dec 2026 10:00:00 +0000")],
    }
    emails = p.get_thread("t")
    assert [e.id for e in emails] == ["early", "late"]
    assert emails[0].body_text == "early"
    assert svc.calls_to("threads.get")[0]["format"] == "full"


# ----------------------------------------------------------------- drafts ---


def _original(**headers: str) -> Email:
    return Email(
        id="m1",
        thread_id="thread-1",
        sender="jane@example.com",
        sender_name="Jane Doe",
        subject="Quarterly plan",
        date=datetime(2026, 12, 14, tzinfo=UTC),
        headers={k.lower(): v for k, v in headers.items()},
    )


def test_create_draft_builds_proper_reply() -> None:
    p, svc, _ = make_provider()
    orig = _original(**{"Message-ID": "<orig@mail>", "References": "<a@mail> <b@mail>"})
    draft_id = p.create_draft(orig, "Sounds good — see you then.")
    assert draft_id == "r1"
    assert svc.sent == []  # never sends
    body = svc.drafts[0]
    assert body["message"]["threadId"] == "thread-1"
    m = decode_raw(body["message"]["raw"])
    assert m["To"] == "Jane Doe <jane@example.com>"
    assert m["Subject"] == "Re: Quarterly plan"
    assert m["In-Reply-To"] == "<orig@mail>"
    assert m["References"] == "<a@mail> <b@mail> <orig@mail>"
    assert m.get_content().strip() == "Sounds good — see you then."


def test_create_draft_uses_reply_to_and_keeps_re_prefix() -> None:
    p, svc, _ = make_provider()
    orig = _original(**{"Reply-To": "team@lists.example.com", "Message-ID": "<x@y>"})
    orig.subject = "RE: Quarterly plan"
    p.create_draft(orig, "ok")
    m = decode_raw(svc.drafts[0]["message"]["raw"])
    assert m["To"] == "team@lists.example.com"
    assert m["Subject"] == "RE: Quarterly plan"
    assert m["References"] == "<x@y>"


def test_create_draft_without_message_id() -> None:
    p, svc, _ = make_provider()
    p.create_draft(_original(), "ok")
    m = decode_raw(svc.drafts[0]["message"]["raw"])
    assert m["In-Reply-To"] is None and m["References"] is None


# ------------------------------------------------------------------- send ---


def test_send_email_multipart_and_labels() -> None:
    p, svc, _ = make_provider()
    mid = p.send_email("me@example.com", "Your morning brief", "<p>Hi</p>", "Hi", labels=["Inboxish/Brief"])
    assert mid == "sent1"
    m = decode_raw(svc.sent[0]["raw"])
    assert m["From"] == "me@example.com"  # lower-cased from profile
    assert m["To"] == "me@example.com"
    assert m["Subject"] == "Your morning brief"
    assert m.get_content_type() == "multipart/alternative"
    types = [part.get_content_type() for part in m.iter_parts()]
    assert types == ["text/plain", "text/html"]
    # label was created, then applied to the sent message
    assert [kw["body"]["name"] for kw in svc.calls_to("labels.create")] == ["Inboxish", "Inboxish/Brief"]
    brief_id = next(lab["id"] for lab in svc.labels if lab["name"] == "Inboxish/Brief")
    assert svc.calls_to("messages.modify")[-1] == {
        "userId": "me",
        "id": "sent1",
        "body": {"addLabelIds": [brief_id], "removeLabelIds": []},
    }


def test_send_email_without_labels_does_not_modify() -> None:
    p, svc, _ = make_provider()
    p.send_email("me@example.com", "s", "<p>h</p>", "t")
    assert svc.calls_to("messages.modify") == []


def test_my_address_cached_and_lowercased() -> None:
    p, svc, _ = make_provider()
    assert p.my_address() == "me@example.com"
    assert p.my_address() == "me@example.com"
    assert len(svc.calls_to("getProfile")) == 1


# ------------------------------------------------------------------ retry ---


def test_retry_on_429_then_success() -> None:
    p, svc, sleeps = make_provider()
    svc.errors["getProfile"] += [http_error(429), http_error(503)]
    assert p.my_address() == "me@example.com"
    assert sleeps == [1.0, 2.0]


def test_retry_gives_up_after_max_tries() -> None:
    p, svc, sleeps = make_provider()
    svc.errors["getProfile"] += [http_error(500)] * 4
    with pytest.raises(HttpError):
        p.my_address()
    assert sleeps == [1.0, 2.0, 4.0]


def test_no_retry_on_client_error() -> None:
    p, svc, sleeps = make_provider()
    svc.errors["messages.get"].append(http_error(400))
    with pytest.raises(HttpError):
        p.get_message("x")
    assert sleeps == []


def test_date_prefers_gmail_receive_time_over_forged_header() -> None:
    from inboxish.providers.gmail import parse_date

    received = datetime(2026, 12, 14, 9, 0, tzinfo=UTC)
    assert parse_date("Fri, 31 Dec 9999 23:00:00 -1200", received) == received
    # Without internalDate, absurd header dates are rejected instead of crashing
    for bad in ("Fri, 31 Dec 9999 23:00:00 -1200", "Mon, 01 Jan 1900 00:00:00 +0000", "garbage"):
        d = parse_date(bad, None)
        assert d.tzinfo is not None and d.year >= 2025
    assert parse_date("Mon, 14 Dec 2026 10:00:00 +0100", None) == datetime(2026, 12, 14, 9, 0, tzinfo=UTC)


def test_label_colors_trash_and_search() -> None:
    svc = FakeGmailService()
    mine = svc.add_user_label("Inboxish/Needs me")
    svc.add_user_label("Inboxish/FYI")
    svc.labels[-1]["color"] = {"backgroundColor": "#000000", "textColor": "#FFFFFF"}  # you colored it
    gp = GmailProvider(service=svc)
    colors = {"Inboxish/Needs me": ("#fb4c2f", "#ffffff"), "Inboxish/FYI": ("#4a86e8", "#ffffff"), "Nope": ("#000000", "#ffffff")}
    assert gp.set_label_colors(colors) == 1
    patch = svc.calls_to("labels.patch")
    assert len(patch) == 1 and patch[0]["id"] == mine
    assert patch[0]["body"] == {"color": {"backgroundColor": "#fb4c2f", "textColor": "#ffffff"}}
    assert gp.set_label_colors(colors) == 0  # already done
    assert gp.set_label_colors(colors, force={"Inboxish/FYI"}) == 1  # your custom_colors win

    svc.list_pages = [{"messages": [{"id": "a"}, {"id": "b"}]}]
    assert gp.search_ids("in:inbox from:x@y.example", 10) == ["a", "b"]
    assert svc.calls_to("messages.list")[-1]["q"] == "in:inbox from:x@y.example"
    gp.trash("a")
    assert "TRASH" in svc.messages["a"]["labelIds"]


def test_403_rate_limit_is_retried_but_other_403_is_not() -> None:
    import httplib2
    from googleapiclient.errors import HttpError

    from inboxish.providers._google import execute_with_retry

    limited = HttpError(httplib2.Response({"status": 403}), b'{"error": {"errors": [{"reason": "rateLimitExceeded"}]}}', uri="x")

    class Req:
        def __init__(self, errs):
            self.errs = list(errs)

        def execute(self):
            if self.errs:
                raise self.errs.pop(0)
            return "ok"

    waits: list[float] = []
    assert execute_with_retry(Req([limited, limited]), sleep=waits.append) == "ok"
    assert waits == [2.0, 4.0]
    with pytest.raises(HttpError):
        execute_with_retry(Req([http_error(403)]), sleep=waits.append)
    assert waits == [2.0, 4.0]  # a plain 403 (no permission) isn't retried


def test_rename_label() -> None:
    p, svc, _ = make_provider()
    svc.add_user_label("Inboxish/Needs me", "L1")
    svc.add_user_label("Taken", "L2")
    svc.add_user_label("Inboxish/FYI", "L3")
    assert p.rename_label("Inboxish/Needs me", "Needs me") is True
    assert svc.calls_to("labels.patch")[-1]["body"] == {"name": "Needs me"}
    assert p.rename_label("Inboxish/Nope", "Nope") is False  # doesn't exist
    assert p.rename_label("Inboxish/FYI", "taken") is False  # name taken (case-insensitive)
    assert p.rename_label("INBOX", "Box") is False  # system labels are never renamed


def test_describe_error_shows_status_and_reason_only() -> None:
    import json

    from googleapiclient.errors import HttpError

    from inboxish.providers._google import describe_error

    class Resp(dict):
        status = 400
        reason = "Bad Request"

    body = {"error": {"message": "secret subject line", "errors": [{"reason": "invalidArgument"}]}}
    e = HttpError(Resp(), json.dumps(body).encode())
    assert describe_error(e) == "HttpError 400 invalidArgument"
    assert describe_error(ValueError("x")) == "ValueError"


def test_list_ids_with_label_window_and_inbox_only() -> None:
    p, svc, _ = make_provider()
    svc.add_user_label("Newsletter", "L9")
    p.list_ids_with_label("Newsletter", newer_than_days=10, older_than_days=3, inbox_only=True)
    call = svc.calls_to("messages.list")[-1]
    assert call["labelIds"] == ["L9", "INBOX"]
    assert "newer_than:10d" in call["q"] and "older_than:3d" in call["q"]


def test_modify_thread() -> None:
    p, svc, _ = make_provider()
    svc.add_user_label("Handled", "L7")
    p.modify_thread("T1", add=["Handled"], remove=["INBOX"])
    call = svc.calls_to("threads.modify")[-1]
    assert call["id"] == "T1" and call["body"] == {"addLabelIds": ["L7"], "removeLabelIds": ["INBOX"]}


def test_thread_activity() -> None:
    p, svc, _ = make_provider()
    t0 = datetime(2026, 12, 1, 12, tzinfo=UTC)
    svc.threads["t"] = {
        "id": "t",
        "messages": [
            {"id": "2", "labelIds": ["SENT"], "internalDate": ms(t0 + timedelta(hours=1))},
            {"id": "1", "labelIds": ["INBOX"], "internalDate": ms(t0)},
            {"id": "x", "labelIds": ["TRASH"], "internalDate": ms(t0)},
        ],
    }
    assert p.thread_activity("t") == [("1", False, t0), ("2", True, t0 + timedelta(hours=1))]
    assert svc.calls_to("threads.get")[0]["format"] == "minimal"


def test_batch_modify_chunks_by_1000() -> None:
    p, svc, _ = make_provider()
    ids = [f"m{i}" for i in range(2500)]
    p.batch_modify(ids, remove=["INBOX"])
    assert svc.batch_calls == [1000, 1000, 500]
    assert "INBOX" not in svc.messages["m2499"]["labelIds"]
    p.batch_modify([], remove=["INBOX"])
    assert svc.batch_calls == [1000, 1000, 500]


def test_create_draft_from_alias() -> None:
    import base64

    p, svc, _ = make_provider()
    from conftest import make_email

    e = make_email()
    p.create_draft(e, "Thanks!", from_address="Support <support@shop.example>")
    raw = base64.urlsafe_b64decode(svc.drafts[-1]["message"]["raw"]).decode()
    assert "From: Support <support@shop.example>" in raw
