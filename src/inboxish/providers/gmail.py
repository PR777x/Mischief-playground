"""Real Gmail implementation of :class:`~inboxish.providers.base.MailProvider`.

Privacy note: this repo's CI logs are public, so message subjects, bodies and
addresses are only ever logged at DEBUG level.
"""

from __future__ import annotations

import base64
import binascii
import codecs
import email.message
import email.utils
import html as htmllib
import logging
import re
import time
from collections.abc import Callable, Iterable
from datetime import UTC, datetime, timedelta
from email.message import EmailMessage
from html.parser import HTMLParser
from typing import Any

from googleapiclient.errors import HttpError

from ..models import Email
from ._google import DEFAULT_MAX_TRIES, execute_with_retry, http_status

log = logging.getLogger(__name__)

# Gmail system labels: their id is the same as their name.
SYSTEM_LABELS = frozenset(
    {
        "INBOX",
        "UNREAD",
        "SENT",
        "STARRED",
        "IMPORTANT",
        "SPAM",
        "TRASH",
        "DRAFT",
        "CHAT",
        "CATEGORY_PERSONAL",
        "CATEGORY_SOCIAL",
        "CATEGORY_PROMOTIONS",
        "CATEGORY_UPDATES",
        "CATEGORY_FORUMS",
    }
)

_PAGE_SIZE = 500  # Gmail's maximum for messages.list


# --------------------------------------------------------------------------- #
# MIME / header parsing helpers (pure functions, easy to unit test)
# --------------------------------------------------------------------------- #

_BLOCK_TAGS = frozenset(
    {
        "p", "div", "br", "li", "tr", "h1", "h2", "h3", "h4", "h5", "h6",
        "table", "ul", "ol", "blockquote", "pre", "hr", "section", "article",
        "header", "footer", "dd", "dt", "td", "th",
    }
)  # fmt: skip
_SKIP_TAGS = frozenset({"script", "style", "head", "title", "noscript"})


class _HTMLToText(HTMLParser):
    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self.chunks: list[str] = []
        self._skip = 0

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        if tag in _SKIP_TAGS:
            self._skip += 1
        elif tag in _BLOCK_TAGS:
            self.chunks.append("\n")

    def handle_startendtag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        if tag in _BLOCK_TAGS:
            self.chunks.append("\n")

    def handle_endtag(self, tag: str) -> None:
        if tag in _SKIP_TAGS:
            self._skip = max(0, self._skip - 1)
        elif tag in _BLOCK_TAGS:
            self.chunks.append("\n")

    def handle_data(self, data: str) -> None:
        if not self._skip:
            self.chunks.append(data)


def html_to_text(markup: str) -> str:
    """Convert HTML to readable plain text using only the stdlib.

    Drops script/style, puts block-level elements on their own lines,
    collapses whitespace and unescapes entities.
    """
    parser = _HTMLToText()
    try:
        parser.feed(markup)
        parser.close()
    except Exception:  # pragma: no cover - HTMLParser is very lenient
        log.debug("HTML parsing failed; falling back to tag stripping", exc_info=True)
        return " ".join(htmllib.unescape(re.sub(r"<[^>]+>", " ", markup)).split())
    text = "".join(parser.chunks).replace("\xa0", " ")
    lines = [" ".join(line.split()) for line in text.split("\n")]
    out: list[str] = []
    for line in lines:
        if line or (out and out[-1]):
            out.append(line)
    return "\n".join(out).strip()


def b64url_decode(data: str) -> bytes:
    """Decode Gmail's base64url data, tolerating missing padding."""
    data = data.strip()
    data += "=" * (-len(data) % 4)
    try:
        return base64.urlsafe_b64decode(data)
    except (binascii.Error, ValueError):
        log.debug("invalid base64url data in message part")
        return b""


def _part_headers(part: dict[str, Any]) -> dict[str, str]:
    out: dict[str, str] = {}
    for h in part.get("headers") or []:
        name = str(h.get("name", "")).lower()
        if name and name not in out:
            out[name] = str(h.get("value", ""))
    return out


def _charset(content_type: str) -> str:
    msg = email.message.Message()
    msg["Content-Type"] = content_type or "text/plain"
    cs = msg.get_content_charset() or "utf-8"
    try:
        codecs.lookup(cs)
    except LookupError:
        return "utf-8"
    return cs


def _decode_part(part: dict[str, Any]) -> str:
    data = (part.get("body") or {}).get("data")
    if not data:
        return ""
    raw = b64url_decode(data)
    cs = _charset(_part_headers(part).get("content-type", ""))
    return raw.decode(cs, errors="replace")


def _walk(part: dict[str, Any]) -> Iterable[dict[str, Any]]:
    yield part
    for sub in part.get("parts") or []:
        yield from _walk(sub)


def _is_attachment(part: dict[str, Any]) -> bool:
    if part.get("filename"):
        return True
    disp = _part_headers(part).get("content-disposition", "")
    return disp.strip().lower().startswith("attachment")


def extract_body(payload: dict[str, Any]) -> tuple[str, bool]:
    """Return (plain-text body, has_attachments) for a Gmail message payload."""
    plain: list[str] = []
    htmls: list[str] = []
    has_attachments = False
    for part in _walk(payload):
        if part.get("filename"):
            has_attachments = True
        if _is_attachment(part):
            continue
        mime = str(part.get("mimeType", "")).lower()
        if mime == "text/plain":
            plain.append(_decode_part(part))
        elif mime == "text/html":
            htmls.append(_decode_part(part))
    if any(p.strip() for p in plain):
        body = "\n".join(p for p in plain if p.strip())
    elif htmls:
        body = "\n".join(html_to_text(h) for h in htmls if h.strip())
    else:
        body = ""
    return body.replace("\r\n", "\n").strip(), has_attachments


def _internal_date(msg: dict[str, Any]) -> datetime | None:
    try:
        return datetime.fromtimestamp(int(msg["internalDate"]) / 1000, tz=UTC)
    except (KeyError, TypeError, ValueError, OverflowError, OSError):
        return None


_MIN_DATE = datetime(1990, 1, 1, tzinfo=UTC)
_MAX_DATE = datetime(2200, 1, 1, tzinfo=UTC)


def parse_date(value: str, fallback: datetime | None) -> datetime:
    """Parse an RFC 2822 Date header into an aware datetime (UTC).

    Senders control the Date header, so it is only used when Gmail's own
    receive time (``fallback`` = internalDate) is unavailable, and it is
    clamped to a sane range so it can't break storage or sorting."""
    if fallback is not None:
        return fallback
    if value:
        try:
            dt = email.utils.parsedate_to_datetime(value)
        except (TypeError, ValueError, IndexError, OverflowError):
            dt = None
        if dt is not None:
            try:
                dt = (dt if dt.tzinfo else dt.replace(tzinfo=UTC)).astimezone(UTC)
            except (OverflowError, ValueError):
                dt = None
        if dt is not None and _MIN_DATE <= dt <= min(_MAX_DATE, datetime.now(UTC) + timedelta(days=1)):
            return dt
    return datetime.now(UTC)


def _addresses(value: str) -> list[str]:
    return [addr.lower() for _, addr in email.utils.getaddresses([value]) if addr]


def _one_line(value: str) -> str:
    """Unfold a header value and strip anything that could inject headers."""
    return " ".join(value.split())


def _encode_raw(msg: EmailMessage) -> str:
    return base64.urlsafe_b64encode(msg.as_bytes()).decode("ascii")


# --------------------------------------------------------------------------- #
# Provider
# --------------------------------------------------------------------------- #


class GmailProvider:
    """MailProvider backed by the Gmail REST API (v1).

    Pass either ``credentials`` (google-auth credentials; the service is built
    with ``googleapiclient.discovery.build``) or a pre-built ``service`` object
    (used by tests). This provider never sends anything except via
    :meth:`send_email`, which the pipeline only uses for mail to yourself.
    """

    def __init__(
        self,
        credentials: Any = None,
        service: Any = None,
        *,
        sleep: Callable[[float], None] = time.sleep,
        max_tries: int = DEFAULT_MAX_TRIES,
    ) -> None:
        if service is None:
            if credentials is None:
                raise ValueError("GmailProvider needs either credentials or a service")
            from googleapiclient.discovery import build

            service = build("gmail", "v1", credentials=credentials, cache_discovery=False)
        self._service = service
        self._sleep = sleep
        self._max_tries = max_tries
        self._address: str | None = None
        self._name_to_id: dict[str, str] | None = None
        self._id_to_name: dict[str, str] = {}
        self._colors: dict[str, tuple[str, str] | None] = {}
        self._unresolvable: set[str] = set()  # label ids not in labels.list (don't refetch)

    # ---- plumbing -----------------------------------------------------------
    def _exec(self, request: Any) -> Any:
        return execute_with_retry(request, sleep=self._sleep, max_tries=self._max_tries)

    @property
    def _users(self) -> Any:
        return self._service.users()

    # ---- labels -------------------------------------------------------------
    def _refresh_labels(self) -> None:
        resp = self._exec(self._users.labels().list(userId="me"))
        name_to_id: dict[str, str] = {}
        id_to_name: dict[str, str] = {}
        colors: dict[str, tuple[str, str] | None] = {}
        for lab in resp.get("labels", []) or []:
            lid, name = lab.get("id"), lab.get("name")
            if lid and name:
                name_to_id[name] = lid
                id_to_name[lid] = name
                col = lab.get("color") or {}
                bg, fg = col.get("backgroundColor"), col.get("textColor")
                colors[name] = (str(bg).lower(), str(fg).lower()) if bg and fg else None
        self._colors = colors
        self._name_to_id = name_to_id
        self._id_to_name = id_to_name
        log.debug("loaded %d Gmail labels", len(name_to_id))

    def _labels(self) -> dict[str, str]:
        if self._name_to_id is None:
            self._refresh_labels()
        assert self._name_to_id is not None
        return self._name_to_id

    def _find_label_id(self, name: str) -> str | None:
        labels = self._labels()
        if name in labels:
            return labels[name]
        if name in SYSTEM_LABELS:
            return name
        lowered = name.lower()  # Gmail label names are unique case-insensitively
        for existing, lid in labels.items():
            if existing.lower() == lowered:
                return lid
        return None

    def _label_id(self, name: str, *, refresh: bool = True) -> str | None:
        lid = self._find_label_id(name)
        if lid is None and refresh:
            self._refresh_labels()
            lid = self._find_label_id(name)
        return lid

    def _label_names(self, ids: list[str]) -> list[str]:
        if self._name_to_id is None:
            self._refresh_labels()
        unknown = {i for i in ids if i not in self._id_to_name and i not in SYSTEM_LABELS}
        if unknown - self._unresolvable:
            self._refresh_labels()  # a label was created elsewhere since we cached
            self._unresolvable |= {i for i in unknown if i not in self._id_to_name}
        return [self._id_to_name.get(i, i) for i in ids]

    def ensure_labels(self, names: list[str]) -> None:
        """Create any missing user labels. Missing parents of nested names
        ("Inboxish" for "Inboxish/Needs me") are created too, so Gmail shows
        them nested."""
        wanted: list[str] = []
        for name in names:
            parts = name.split("/")
            for i in range(1, len(parts) + 1):
                candidate = "/".join(parts[:i])
                if candidate and candidate not in wanted:
                    wanted.append(candidate)
        missing = [n for n in wanted if self._find_label_id(n) is None]
        if not missing:
            return
        self._refresh_labels()  # make sure we're not working from a stale cache
        missing = [n for n in missing if self._find_label_id(n) is None]
        created = 0
        for name in missing:
            body = {"name": name, "labelListVisibility": "labelShow", "messageListVisibility": "show"}
            try:
                self._exec(self._users.labels().create(userId="me", body=body))
                created += 1
            except HttpError as exc:
                if http_status(exc) != 409:  # 409: already exists (race) - fine
                    raise
        if created:
            log.info("created %d Gmail label(s)", created)
        self._refresh_labels()

    def rename_label(self, old: str, new: str) -> bool:
        lid = self._label_id(old)
        if lid is None or lid in SYSTEM_LABELS or self._find_label_id(new) is not None:
            return False
        try:
            self._exec(self._users.labels().patch(userId="me", id=lid, body={"name": new}))
        except HttpError as exc:
            if http_status(exc) in (404, 409):  # gone, or the new name is taken
                return False
            raise
        self._refresh_labels()
        return True

    def set_label_colors(self, colors: dict[str, tuple[str, str]], force: set[str] | None = None) -> int:
        force = force or set()
        labels = self._labels()
        changed = 0
        for name, (bg, fg) in colors.items():
            lid = labels.get(name)
            if lid is None:
                continue
            current = self._colors.get(name)
            if current == (bg, fg) or (current is not None and name not in force):
                continue
            body = {"color": {"backgroundColor": bg, "textColor": fg}}
            try:
                self._exec(self._users.labels().patch(userId="me", id=lid, body=body))
            except HttpError as exc:
                log.warning("could not color a label (HTTP %s)", http_status(exc))
                continue
            self._colors[name] = (bg, fg)
            changed += 1
        if changed:
            log.info("colored %d Gmail label(s)", changed)
        return changed

    # ---- identity -----------------------------------------------------------
    def my_address(self) -> str:
        if self._address is None:
            profile = self._exec(self._users.getProfile(userId="me"))
            self._address = str(profile["emailAddress"]).lower()
        return self._address

    # ---- listing ------------------------------------------------------------
    def _list_ids(self, max_results: int, **params: Any) -> list[str]:
        ids: list[str] = []
        page_token: str | None = None
        while len(ids) < max_results:
            kwargs = dict(params, userId="me", maxResults=min(_PAGE_SIZE, max_results - len(ids)))
            if page_token:
                kwargs["pageToken"] = page_token
            resp = self._exec(self._users.messages().list(**kwargs))
            ids.extend(m["id"] for m in resp.get("messages", []) or [])
            page_token = resp.get("nextPageToken")
            if not page_token:
                break
        return ids[:max_results]

    def list_inbox_ids(self, newer_than_days: int, max_results: int = 200) -> list[str]:
        return self._list_ids(max_results, q=f"in:inbox newer_than:{int(newer_than_days)}d")

    def search_ids(self, query: str, max_results: int = 500) -> list[str]:
        return self._list_ids(max_results, q=query)

    def list_ids_with_label(
        self, label: str, newer_than_days: int, unread: bool | None = None, max_results: int = 500,
        *, older_than_days: int = 0, inbox_only: bool = False,
    ) -> list[str]:
        lid = self._label_id(label)
        if lid is None:
            log.debug("label %r does not exist; nothing to list", label)
            return []
        q = f"newer_than:{int(newer_than_days)}d"
        if older_than_days:
            q += f" older_than:{int(older_than_days)}d"
        if unread is True:
            q += " is:unread"
        elif unread is False:
            q += " -is:unread"
        label_ids = [lid, "INBOX"] if inbox_only else [lid]
        return self._list_ids(max_results, labelIds=label_ids, q=q)

    # ---- reading ------------------------------------------------------------
    def _parse(self, msg: dict[str, Any]) -> Email:
        payload = msg.get("payload") or {}
        headers = _part_headers(payload)
        sender_name, sender = email.utils.parseaddr(headers.get("from", ""))
        body, has_attachments = extract_body(payload)
        return Email(
            id=msg["id"],
            thread_id=msg.get("threadId", msg["id"]),
            sender=sender.lower(),
            sender_name=sender_name,
            subject=headers.get("subject", ""),
            date=parse_date(headers.get("date", ""), _internal_date(msg)),
            to=_addresses(headers.get("to", "")),
            cc=_addresses(headers.get("cc", "")),
            snippet=htmllib.unescape(msg.get("snippet", "") or ""),
            body_text=body,
            labels=self._label_names(msg.get("labelIds", []) or []),
            headers=headers,
            has_attachments=has_attachments,
        )

    def get_message(self, msg_id: str) -> Email:
        msg = self._exec(self._users.messages().get(userId="me", id=msg_id, format="full"))
        return self._parse(msg)

    def get_labels(self, msg_ids: list[str]) -> dict[str, list[str]]:
        out: dict[str, list[str]] = {}
        for mid in msg_ids:
            try:
                msg = self._exec(self._users.messages().get(userId="me", id=mid, format="minimal"))
            except HttpError as exc:
                if http_status(exc) == 404:
                    log.debug("message %s no longer exists", mid)
                    continue
                raise
            out[mid] = self._label_names(msg.get("labelIds", []) or [])
        return out

    def get_thread(self, thread_id: str) -> list[Email]:
        thread = self._exec(self._users.threads().get(userId="me", id=thread_id, format="full"))
        emails = [self._parse(m) for m in thread.get("messages", []) or []]
        emails.sort(key=lambda e: e.date)
        return emails

    def thread_has_reply_from_me(self, thread_id: str, after: datetime) -> bool:
        if after.tzinfo is None:
            after = after.replace(tzinfo=UTC)
        thread = self._exec(
            self._users.threads().get(
                userId="me", id=thread_id, format="metadata", metadataHeaders=["From", "Date"]
            )
        )
        for msg in thread.get("messages", []) or []:
            if "SENT" not in (msg.get("labelIds") or []):
                continue
            sent_at = _internal_date(msg)
            if sent_at is not None and sent_at > after:
                return True
        return False

    def thread_activity(self, thread_id: str) -> list[tuple[str, bool, datetime]]:
        thread = self._exec(
            self._users.threads().get(userId="me", id=thread_id, format="minimal")
        )
        out: list[tuple[str, bool, datetime]] = []
        for msg in thread.get("messages", []) or []:
            labels = msg.get("labelIds") or []
            if "TRASH" in labels:
                continue
            at = _internal_date(msg)
            if at is None:
                continue
            out.append((str(msg.get("id")), "SENT" in labels, at))
        out.sort(key=lambda t: t[2])
        return out

    # ---- writing ------------------------------------------------------------
    def batch_modify(self, msg_ids: list[str], add: list[str] | None = None, remove: list[str] | None = None) -> None:
        add_ids: list[str] = []
        for name in add or []:
            lid = self._label_id(name)
            if lid is None:
                raise KeyError(f"label {name!r} does not exist (call ensure_labels first)")
            add_ids.append(lid)
        remove_ids = [lid for lid in (self._label_id(n) for n in remove or []) if lid is not None]
        if not msg_ids or (not add_ids and not remove_ids):
            return
        for i in range(0, len(msg_ids), 1000):  # the API's limit per call
            body = {"ids": list(msg_ids[i:i + 1000]), "addLabelIds": add_ids, "removeLabelIds": remove_ids}
            self._exec(self._users.messages().batchModify(userId="me", body=body))

    def modify(self, msg_id: str, add: list[str] | None = None, remove: list[str] | None = None) -> None:
        add_ids: list[str] = []
        for name in add or []:
            lid = self._label_id(name)
            if lid is None:
                raise KeyError(f"label {name!r} does not exist (call ensure_labels first)")
            add_ids.append(lid)
        # Removing a label that doesn't exist is a no-op (it can't be on the
        # message), matching FakeMailProvider.
        remove_ids = [lid for lid in (self._label_id(n) for n in remove or []) if lid is not None]
        if not add_ids and not remove_ids:
            return
        body = {"addLabelIds": add_ids, "removeLabelIds": remove_ids}
        self._exec(self._users.messages().modify(userId="me", id=msg_id, body=body))
        log.debug("modified %s: +%s -%s", msg_id, add or [], remove or [])

    def modify_thread(self, thread_id: str, add: list[str] | None = None, remove: list[str] | None = None) -> None:
        add_ids: list[str] = []
        for name in add or []:
            lid = self._label_id(name)
            if lid is None:
                raise KeyError(f"label {name!r} does not exist (call ensure_labels first)")
            add_ids.append(lid)
        remove_ids = [lid for lid in (self._label_id(n) for n in remove or []) if lid is not None]
        if not add_ids and not remove_ids:
            return
        body = {"addLabelIds": add_ids, "removeLabelIds": remove_ids}
        self._exec(self._users.threads().modify(userId="me", id=thread_id, body=body))

    def trash(self, msg_id: str) -> None:
        self._exec(self._users.messages().trash(userId="me", id=msg_id))

    def create_draft(self, reply_to: Email, body_text: str, from_address: str = "") -> str:
        """Create a reply draft in the original thread. Never sends. With
        ``from_address`` (a send-as alias set up in Gmail), the draft is from it."""
        msg = EmailMessage()
        sender = _one_line(from_address)
        if sender:
            msg["From"] = sender
        reply_addr = _one_line(reply_to.header("reply-to"))
        if reply_addr:
            msg["To"] = reply_addr
        else:
            msg["To"] = email.utils.formataddr((reply_to.sender_name, reply_to.sender))
        subject = _one_line(reply_to.subject)
        if not subject.lower().startswith("re:"):
            subject = f"Re: {subject}".rstrip()
        msg["Subject"] = subject
        message_id = _one_line(reply_to.header("message-id"))
        if message_id:
            msg["In-Reply-To"] = message_id
            refs = _one_line(reply_to.header("references"))
            msg["References"] = f"{refs} {message_id}".strip()
        msg.set_content(body_text)
        body = {"message": {"raw": _encode_raw(msg), "threadId": reply_to.thread_id}}
        draft = self._exec(self._users.drafts().create(userId="me", body=body))
        log.debug("created draft %s in thread %s", draft.get("id"), reply_to.thread_id)
        return str(draft["id"])

    def send_email(self, to: str, subject: str, html: str, text: str, labels: list[str] | None = None) -> str:
        """Send a multipart/alternative email (used only for mail to yourself)."""
        msg = EmailMessage()
        msg["From"] = self.my_address()
        msg["To"] = _one_line(to)
        msg["Subject"] = _one_line(subject)
        msg.set_content(text)
        msg.add_alternative(html, subtype="html")
        sent = self._exec(self._users.messages().send(userId="me", body={"raw": _encode_raw(msg)}))
        mid = str(sent["id"])
        log.debug("sent message %s", mid)
        if labels:
            # Best effort: the mail is already sent, so a labeling hiccup must not
            # make the caller think it failed (that would re-send it next run).
            try:
                self.ensure_labels(list(labels))
                self.modify(mid, add=list(labels))
            except Exception as e:  # noqa: BLE001
                log.warning("sent, but could not label the message: %s", type(e).__name__)
        return mid
