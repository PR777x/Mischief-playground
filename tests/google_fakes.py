"""Hand-written stand-ins for googleapiclient service objects.

They mimic the chainable ``service.users().messages().get(...).execute()``
shape, record every call and never touch the network.
"""

from __future__ import annotations

import base64
from collections import defaultdict
from collections.abc import Callable
from typing import Any

import httplib2
from googleapiclient.errors import HttpError


def http_error(status: int) -> HttpError:
    return HttpError(httplib2.Response({"status": status}), b"{}", uri="https://fake")


def b64(data: bytes | str) -> str:
    if isinstance(data, str):
        data = data.encode("utf-8")
    return base64.urlsafe_b64encode(data).decode().rstrip("=")  # Gmail omits padding


class FakeRequest:
    def __init__(self, fn: Callable[[], Any]) -> None:
        self._fn = fn
        self.executions = 0

    def execute(self) -> Any:
        self.executions += 1
        return self._fn()


class _Resource:
    """Generic resource whose methods are dispatched to the service."""

    def __init__(self, service: FakeService, prefix: str) -> None:
        self._service = service
        self._prefix = prefix

    def __getattr__(self, name: str) -> Callable[..., FakeRequest]:
        def method(**kwargs: Any) -> FakeRequest:
            key = f"{self._prefix}.{name}"
            self._service.calls.append((key, kwargs))
            handler = getattr(self._service, "h_" + key.replace(".", "_"))
            return FakeRequest(lambda: self._service._run(key, handler, kwargs))

        return method


class FakeService:
    """Base: a queue of exceptions per method lets tests inject failures."""

    def __init__(self) -> None:
        self.calls: list[tuple[str, dict[str, Any]]] = []
        self.errors: dict[str, list[Exception]] = defaultdict(list)

    def _run(self, key: str, handler: Callable[..., Any], kwargs: dict[str, Any]) -> Any:
        if self.errors[key]:
            raise self.errors[key].pop(0)
        return handler(**kwargs)

    def calls_to(self, key: str) -> list[dict[str, Any]]:
        return [kw for k, kw in self.calls if k == key]


class _Users:
    def __init__(self, service: FakeGmailService) -> None:
        self._s = service

    def labels(self) -> _Resource:
        return _Resource(self._s, "labels")

    def messages(self) -> _Resource:
        return _Resource(self._s, "messages")

    def threads(self) -> _Resource:
        return _Resource(self._s, "threads")

    def drafts(self) -> _Resource:
        return _Resource(self._s, "drafts")

    def getProfile(self, **kwargs: Any) -> FakeRequest:
        self._s.calls.append(("getProfile", kwargs))
        return FakeRequest(lambda: self._s._run("getProfile", lambda **_: {"emailAddress": self._s.address}, kwargs))


SYSTEM = ["INBOX", "UNREAD", "SENT", "STARRED", "IMPORTANT", "SPAM", "TRASH", "DRAFT"]


class FakeGmailService(FakeService):
    def __init__(self, address: str = "Me@Example.com") -> None:
        super().__init__()
        self.address = address
        self.labels: list[dict[str, str]] = [{"id": n, "name": n, "type": "system"} for n in SYSTEM]
        self.messages: dict[str, dict[str, Any]] = {}
        self.threads: dict[str, dict[str, Any]] = {}
        self.list_pages: list[dict[str, Any]] = []  # responses for messages.list, by page
        self.drafts: list[dict[str, Any]] = []
        self.sent: list[dict[str, Any]] = []
        self._n = 0

    def users(self) -> _Users:
        return _Users(self)

    def add_user_label(self, name: str, lid: str | None = None) -> str:
        lid = lid or f"Label_{len(self.labels)}"
        self.labels.append({"id": lid, "name": name, "type": "user"})
        return lid

    # ---- handlers ----------------------------------------------------------
    def h_labels_list(self, userId: str) -> dict[str, Any]:
        return {"labels": [dict(lab) for lab in self.labels]}

    def h_labels_create(self, userId: str, body: dict[str, Any]) -> dict[str, Any]:
        lid = self.add_user_label(body["name"])
        return {"id": lid, **body}

    def h_labels_patch(self, userId: str, id: str, body: dict[str, Any]) -> dict[str, Any]:
        lab = next(lab for lab in self.labels if lab["id"] == id)
        lab.update(body)
        return dict(lab)

    def h_messages_trash(self, userId: str, id: str) -> dict[str, Any]:
        msg = self.messages.setdefault(id, {"id": id, "labelIds": []})
        msg["labelIds"] = [lab for lab in msg.get("labelIds", []) if lab != "INBOX"] + ["TRASH"]
        return {"id": id, "labelIds": msg["labelIds"]}

    def h_messages_list(self, userId: str, maxResults: int, pageToken: str | None = None, **kw: Any) -> dict[str, Any]:
        idx = int(pageToken) if pageToken else 0
        return self.list_pages[idx] if idx < len(self.list_pages) else {}

    def h_messages_get(self, userId: str, id: str, format: str) -> dict[str, Any]:
        if id not in self.messages:
            raise http_error(404)
        msg = self.messages[id]
        if format == "minimal":
            return {"id": id, "threadId": msg.get("threadId"), "labelIds": list(msg.get("labelIds", []))}
        return msg

    def h_messages_modify(self, userId: str, id: str, body: dict[str, Any]) -> dict[str, Any]:
        msg = self.messages.setdefault(id, {"id": id, "labelIds": []})
        labels = [lab for lab in msg.get("labelIds", []) if lab not in body.get("removeLabelIds", [])]
        labels += [lab for lab in body.get("addLabelIds", []) if lab not in labels]
        msg["labelIds"] = labels
        return {"id": id, "labelIds": labels}

    def h_messages_batchModify(self, userId: str, body: dict[str, Any]) -> dict[str, Any]:
        self.batch_calls = getattr(self, "batch_calls", []) + [len(body["ids"])]
        for mid in body["ids"]:
            self.h_messages_modify(userId, mid, {"addLabelIds": body.get("addLabelIds", []),
                                                  "removeLabelIds": body.get("removeLabelIds", [])})
        return {}

    def h_threads_modify(self, userId: str, id: str, body: dict[str, Any]) -> dict[str, Any]:
        return {"id": id}

    def h_messages_send(self, userId: str, body: dict[str, Any]) -> dict[str, Any]:
        self._n += 1
        mid = f"sent{self._n}"
        self.sent.append(body)
        self.messages[mid] = {"id": mid, "threadId": mid, "labelIds": ["SENT"]}
        return {"id": mid, "threadId": mid, "labelIds": ["SENT"]}

    def h_drafts_create(self, userId: str, body: dict[str, Any]) -> dict[str, Any]:
        self._n += 1
        self.drafts.append(body)
        return {"id": f"r{self._n}", "message": {"id": f"m{self._n}", "threadId": body["message"].get("threadId")}}

    def h_threads_get(self, userId: str, id: str, format: str, **kw: Any) -> dict[str, Any]:
        if id not in self.threads:
            raise http_error(404)
        return self.threads[id]


class FakeCalendarService(FakeService):
    def __init__(self) -> None:
        super().__init__()
        self.pages: list[dict[str, Any]] = []

    def events(self) -> _Resource:
        return _Resource(self, "events")

    def h_events_list(self, pageToken: str | None = None, **kw: Any) -> dict[str, Any]:
        idx = int(pageToken) if pageToken else 0
        return self.pages[idx] if idx < len(self.pages) else {}
