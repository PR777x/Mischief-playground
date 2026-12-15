"""SQLite state: what was decided, what you corrected, what it cost.

The database is small (metadata + one-line summaries, never full bodies) and,
when running on GitHub Actions, is encrypted at rest between runs
(see crypto.py).
"""

from __future__ import annotations

import json
import sqlite3
from contextlib import contextmanager
from dataclasses import dataclass, field
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Iterator

from .models import Category, Classification, Deadline, Email, PackageInfo, RunStats

SCHEMA = """
CREATE TABLE IF NOT EXISTS messages (
    id TEXT PRIMARY KEY,
    thread_id TEXT NOT NULL,
    sender TEXT NOT NULL,
    sender_name TEXT DEFAULT '',
    subject TEXT DEFAULT '',
    date TEXT NOT NULL,
    category TEXT NOT NULL,
    confidence REAL NOT NULL,
    source TEXT NOT NULL,
    reason TEXT DEFAULT '',
    needs_reply INTEGER DEFAULT 0,
    summary TEXT DEFAULT '',
    deadlines_json TEXT DEFAULT '[]',
    package_json TEXT DEFAULT '',
    list_unsubscribe TEXT DEFAULT '',
    unread_at_classify INTEGER DEFAULT 1,
    archived INTEGER DEFAULT 0,
    drafted INTEGER DEFAULT 0,
    corrected_to TEXT DEFAULT NULL,
    processed_at TEXT NOT NULL,
    tags_json TEXT DEFAULT '[]',
    one_click INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_messages_date ON messages(date);
CREATE INDEX IF NOT EXISTS idx_messages_category ON messages(category);
CREATE INDEX IF NOT EXISTS idx_messages_sender ON messages(sender);
CREATE INDEX IF NOT EXISTS idx_messages_thread ON messages(thread_id);

CREATE TABLE IF NOT EXISTS learned_rules (
    key TEXT PRIMARY KEY,          -- "sender:jane@x.com" or "domain:x.com"
    category TEXT NOT NULL,
    hits INTEGER DEFAULT 0,        -- times the rule was applied
    source TEXT DEFAULT 'feedback',
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS corrections (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    message_id TEXT NOT NULL,
    sender TEXT NOT NULL,
    from_category TEXT NOT NULL,
    to_category TEXT NOT NULL,
    source TEXT DEFAULT 'gmail',
    at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS runs (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    kind TEXT NOT NULL,
    started_at TEXT NOT NULL,
    finished_at TEXT,
    processed INTEGER DEFAULT 0,
    archived INTEGER DEFAULT 0,
    drafted INTEGER DEFAULT 0,
    corrections_learned INTEGER DEFAULT 0,
    llm_calls INTEGER DEFAULT 0,
    input_tokens INTEGER DEFAULT 0,
    output_tokens INTEGER DEFAULT 0,
    cost_usd REAL DEFAULT 0,
    errors INTEGER DEFAULT 0,
    by_category TEXT DEFAULT '{}',
    dry_run INTEGER DEFAULT 0
);

CREATE TABLE IF NOT EXISTS drafts (
    message_id TEXT PRIMARY KEY,
    draft_id TEXT NOT NULL,
    model TEXT DEFAULT '',
    created_at TEXT NOT NULL
);

-- Messages you put the Mute label on, and their sender: that sender is muted
-- for as long as at least one of their messages still carries the label.
CREATE TABLE IF NOT EXISTS mute_marks (
    message_id TEXT PRIMARY KEY,
    sender TEXT NOT NULL,
    seen_at TEXT NOT NULL
);

-- Messages you put the Keep label on: that sender stays off the unsubscribe
-- list until recheck_days after the newest mark was first seen.
CREATE TABLE IF NOT EXISTS keep_marks (
    message_id TEXT PRIMARY KEY,
    sender TEXT NOT NULL,
    seen_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS kv (
    key TEXT PRIMARY KEY,
    value TEXT NOT NULL
);

-- Push notifications already sent (and other once-only marks), so nothing
-- is pushed twice: kind ("security", "support_new", ...) + key (message id).
CREATE TABLE IF NOT EXISTS notifications (
    kind TEXT NOT NULL,
    key TEXT NOT NULL,
    at TEXT NOT NULL,
    PRIMARY KEY (kind, key)
);

-- Mail you sent, for "Waiting on" tracking. state: pending (not due yet or
-- not a question), waiting (labeled), replied, superseded (you wrote again),
-- dismissed (you took the label off), ignored (doesn't need an answer).
CREATE TABLE IF NOT EXISTS sent_tracking (
    message_id TEXT PRIMARY KEY,
    thread_id TEXT NOT NULL,
    recipient TEXT NOT NULL DEFAULT '',
    recipient_name TEXT NOT NULL DEFAULT '',
    subject TEXT NOT NULL DEFAULT '',
    sent_at TEXT NOT NULL,
    state TEXT NOT NULL,
    state_at TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_sent_state ON sent_tracking(state);

-- Mail to your support addresses. state: open, answered (you replied), closed
-- (Handled, or older than the follow-up window).
CREATE TABLE IF NOT EXISTS support_mail (
    message_id TEXT PRIMARY KEY,
    thread_id TEXT NOT NULL,
    site TEXT NOT NULL,
    received_at TEXT NOT NULL,
    state TEXT NOT NULL DEFAULT 'open',
    state_at TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_support_state ON support_mail(state);
"""


def utcnow() -> datetime:
    return datetime.now(timezone.utc)


def _iso(dt: datetime) -> str:
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    try:
        return dt.astimezone(timezone.utc).isoformat()
    except (OverflowError, ValueError):  # e.g. year 1 or 9999 with an offset
        return (datetime.min if dt.year < 1000 else datetime.max).replace(tzinfo=timezone.utc).isoformat()


def _parse_iso(value: str) -> datetime:
    dt = datetime.fromisoformat(value)
    return dt if dt.tzinfo else dt.replace(tzinfo=timezone.utc)


@dataclass
class StoredMessage:
    id: str
    thread_id: str
    sender: str
    sender_name: str
    subject: str
    date: datetime
    category: Category
    confidence: float
    source: str
    reason: str
    needs_reply: bool
    summary: str
    deadlines: list[Deadline]
    package: PackageInfo | None
    list_unsubscribe: str
    unread_at_classify: bool
    archived: bool
    drafted: bool
    corrected_to: Category | None
    processed_at: datetime
    tags: list[str] = field(default_factory=list)
    one_click: bool = False  # sender supports RFC 8058 one-click unsubscribe

    @property
    def effective_category(self) -> Category:
        return self.corrected_to or self.category

    @property
    def gmail_url(self) -> str:
        return f"https://mail.google.com/mail/u/0/#all/{self.thread_id}"


def _category(value: str) -> Category:
    """A stored category; one this version doesn't know (state saved by a newer
    inboxish) reads as FYI instead of crashing."""
    try:
        return Category(value)
    except ValueError:
        return Category.FYI


def _row_to_msg(r: sqlite3.Row) -> StoredMessage:
    deadlines = [Deadline(**d) for d in json.loads(r["deadlines_json"] or "[]")]
    pkg = PackageInfo(**json.loads(r["package_json"])) if r["package_json"] else None
    return StoredMessage(
        id=r["id"],
        thread_id=r["thread_id"],
        sender=r["sender"],
        sender_name=r["sender_name"] or "",
        subject=r["subject"] or "",
        date=datetime.fromisoformat(r["date"]),
        category=_category(r["category"]),
        confidence=r["confidence"],
        source=r["source"],
        reason=r["reason"] or "",
        needs_reply=bool(r["needs_reply"]),
        summary=r["summary"] or "",
        deadlines=deadlines,
        package=pkg,
        list_unsubscribe=r["list_unsubscribe"] or "",
        unread_at_classify=bool(r["unread_at_classify"]),
        archived=bool(r["archived"]),
        drafted=bool(r["drafted"]),
        corrected_to=_category(r["corrected_to"]) if r["corrected_to"] else None,
        processed_at=datetime.fromisoformat(r["processed_at"]),
        tags=_tags(r),
        one_click=bool(r["one_click"]) if "one_click" in r.keys() else False,
    )


def _tags(r: sqlite3.Row) -> list[str]:
    try:
        v = json.loads(r["tags_json"] or "[]")
    except (IndexError, KeyError, ValueError):
        return []
    return [str(x) for x in v] if isinstance(v, list) else []


class Store:
    def __init__(self, path: str | Path = "inboxish.db"):
        self.path = str(path)
        if self.path != ":memory:":
            Path(self.path).parent.mkdir(parents=True, exist_ok=True)
        self.conn = sqlite3.connect(self.path, check_same_thread=False)
        self.conn.row_factory = sqlite3.Row
        self.conn.executescript(SCHEMA)
        self._migrate()
        self.conn.commit()

    def _migrate(self) -> None:
        """Add columns introduced after a state file was first created."""
        cols = {r["name"] for r in self.conn.execute("PRAGMA table_info(messages)")}
        if "tags_json" not in cols:
            self.conn.execute("ALTER TABLE messages ADD COLUMN tags_json TEXT DEFAULT '[]'")
        if "one_click" not in cols:
            self.conn.execute("ALTER TABLE messages ADD COLUMN one_click INTEGER DEFAULT 0")

    def close(self) -> None:
        self.conn.close()

    @contextmanager
    def tx(self) -> Iterator[sqlite3.Connection]:
        try:
            yield self.conn
            self.conn.commit()
        except Exception:
            self.conn.rollback()
            raise

    # ---- kv ---------------------------------------------------------------
    def get(self, key: str, default: str | None = None) -> str | None:
        r = self.conn.execute("SELECT value FROM kv WHERE key=?", (key,)).fetchone()
        return r["value"] if r else default

    def set(self, key: str, value: str) -> None:
        with self.tx() as c:
            c.execute(
                "INSERT INTO kv(key,value) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value",
                (key, value),
            )

    # ---- notifications ------------------------------------------------------
    def was_notified(self, kind: str, key: str) -> bool:
        return self.conn.execute("SELECT 1 FROM notifications WHERE kind=? AND key=?", (kind, key)).fetchone() is not None

    def mark_notified(self, kind: str, key: str, when: datetime | None = None) -> None:
        with self.tx() as c:
            c.execute(
                "INSERT OR IGNORE INTO notifications(kind,key,at) VALUES(?,?,?)", (kind, key, _iso(when or utcnow()))
            )

    def notified_since(self, kind: str, since: datetime) -> list[str]:
        rows = self.conn.execute("SELECT key FROM notifications WHERE kind=? AND at>=? ORDER BY at DESC", (kind, _iso(since)))
        return [r["key"] for r in rows]

    # ---- sent mail ("Waiting on") ------------------------------------------
    def sent_known(self) -> set[str]:
        return {r["message_id"] for r in self.conn.execute("SELECT message_id FROM sent_tracking")}

    def add_sent(
        self, msg_id: str, thread_id: str, recipient: str, recipient_name: str, subject: str, sent_at: datetime,
        state: str, now: datetime | None = None,
    ) -> None:
        with self.tx() as c:
            c.execute(
                "INSERT OR IGNORE INTO sent_tracking(message_id,thread_id,recipient,recipient_name,subject,sent_at,state,state_at) "
                "VALUES(?,?,?,?,?,?,?,?)",
                (msg_id, thread_id, recipient, recipient_name, subject, _iso(sent_at), state, _iso(now or utcnow())),
            )

    def set_sent_state(self, msg_id: str, state: str, now: datetime | None = None) -> None:
        with self.tx() as c:
            c.execute("UPDATE sent_tracking SET state=?, state_at=? WHERE message_id=?", (state, _iso(now or utcnow()), msg_id))

    def sent_items(self, states: tuple[str, ...], sent_before: datetime | None = None, limit: int = 500) -> list[dict]:
        marks = ",".join("?" for _ in states)
        q = f"SELECT * FROM sent_tracking WHERE state IN ({marks})"
        args: list = list(states)
        if sent_before is not None:
            q += " AND sent_at <= ?"
            args.append(_iso(sent_before))
        q += " ORDER BY sent_at DESC LIMIT ?"
        args.append(limit)
        out = []
        for r in self.conn.execute(q, args):
            d = dict(r)
            d["sent_at"] = datetime.fromisoformat(d["sent_at"])
            d["state_at"] = datetime.fromisoformat(d["state_at"])
            out.append(d)
        return out

    def sent_item(self, msg_id: str) -> dict | None:
        r = self.conn.execute("SELECT * FROM sent_tracking WHERE message_id=?", (msg_id,)).fetchone()
        if r is None:
            return None
        d = dict(r)
        d["sent_at"] = datetime.fromisoformat(d["sent_at"])
        d["state_at"] = datetime.fromisoformat(d["state_at"])
        return d

    # ---- support mail ---------------------------------------------------------
    def add_support(self, msg_id: str, thread_id: str, site: str, received_at: datetime, now: datetime | None = None) -> None:
        with self.tx() as c:
            c.execute(
                "INSERT OR IGNORE INTO support_mail(message_id,thread_id,site,received_at,state,state_at) VALUES (?,?,?,?,?,?)",
                (msg_id, thread_id, site, _iso(received_at), "open", _iso(now or utcnow())),
            )

    def set_support_state(self, msg_id: str, state: str, now: datetime | None = None) -> None:
        with self.tx() as c:
            c.execute("UPDATE support_mail SET state=?, state_at=? WHERE message_id=?", (state, _iso(now or utcnow()), msg_id))

    def support_items(self, states: tuple[str, ...] = ("open",), since: datetime | None = None, limit: int = 300) -> list[dict]:
        """Support mail joined with what triage stored about it, newest first."""
        marks = ",".join("?" for _ in states)
        q = (f"SELECT s.*, m.sender, m.sender_name, m.subject, m.summary, COALESCE(m.corrected_to, m.category) AS cat "
             f"FROM support_mail s LEFT JOIN messages m ON m.id = s.message_id WHERE s.state IN ({marks})")
        args: list = list(states)
        if since is not None:
            q += " AND s.received_at >= ?"
            args.append(_iso(since))
        q += " ORDER BY s.received_at DESC LIMIT ?"
        args.append(limit)
        out = []
        for r in self.conn.execute(q, args):
            d = dict(r)
            d["received_at"] = datetime.fromisoformat(d["received_at"])
            d["state_at"] = datetime.fromisoformat(d["state_at"])
            out.append(d)
        return out

    # ---- messages ---------------------------------------------------------
    def has_message(self, msg_id: str) -> bool:
        return self.conn.execute("SELECT 1 FROM messages WHERE id=?", (msg_id,)).fetchone() is not None

    def known_ids(self, ids: list[str]) -> set[str]:
        if not ids:
            return set()
        out: set[str] = set()
        for i in range(0, len(ids), 500):
            chunk = ids[i : i + 500]
            q = f"SELECT id FROM messages WHERE id IN ({','.join('?' * len(chunk))})"
            out.update(r["id"] for r in self.conn.execute(q, chunk))
        return out

    def save_decision(
        self,
        email: Email,
        cls: Classification,
        archived: bool = False,
        drafted: bool = False,
    ) -> None:
        f = cls.to_json_fields()
        with self.tx() as c:
            c.execute(
                """INSERT INTO messages(id,thread_id,sender,sender_name,subject,date,category,confidence,source,
                       reason,needs_reply,summary,deadlines_json,package_json,list_unsubscribe,unread_at_classify,
                       archived,drafted,processed_at,tags_json,one_click)
                   VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                   ON CONFLICT(id) DO UPDATE SET category=excluded.category, confidence=excluded.confidence,
                       source=excluded.source, reason=excluded.reason, needs_reply=excluded.needs_reply,
                       summary=excluded.summary, deadlines_json=excluded.deadlines_json,
                       package_json=excluded.package_json, archived=excluded.archived,
                       drafted=MAX(drafted, excluded.drafted), processed_at=excluded.processed_at,
                       tags_json=excluded.tags_json""",
                (
                    email.id,
                    email.thread_id,
                    email.sender,
                    email.sender_name,
                    email.subject,
                    _iso(email.date),
                    cls.category.value,
                    float(cls.confidence),
                    cls.source,
                    cls.reason,
                    int(cls.needs_reply),
                    cls.summary,
                    f["deadlines_json"],
                    f["package_json"],
                    email.list_unsubscribe,
                    int(email.is_unread),
                    int(archived),
                    int(drafted),
                    _iso(utcnow()),
                    f["tags_json"],
                    int(email.one_click_unsubscribe),
                ),
            )

    def mark_drafted(self, msg_id: str, draft_id: str, model: str) -> None:
        with self.tx() as c:
            c.execute("UPDATE messages SET drafted=1 WHERE id=?", (msg_id,))
            c.execute(
                "INSERT OR REPLACE INTO drafts(message_id,draft_id,model,created_at) VALUES(?,?,?,?)",
                (msg_id, draft_id, model, _iso(utcnow())),
            )

    def get_message(self, msg_id: str) -> StoredMessage | None:
        r = self.conn.execute("SELECT * FROM messages WHERE id=?", (msg_id,)).fetchone()
        return _row_to_msg(r) if r else None

    def messages(
        self,
        since: datetime | None = None,
        category: Category | None = None,
        sender: str | None = None,
        limit: int = 500,
        search: str | None = None,
        offset: int = 0,
        tag: str | None = None,
    ) -> list[StoredMessage]:
        q = "SELECT * FROM messages WHERE 1=1"
        args: list = []
        if tag:
            q += " AND EXISTS (SELECT 1 FROM json_each(COALESCE(tags_json,'[]')) WHERE lower(value) = lower(?))"
            args.append(tag)
        if since:
            q += " AND date >= ?"
            args.append(_iso(since))
        if category:
            q += " AND COALESCE(corrected_to, category) = ?"
            args.append(category.value)
        if sender:
            q += " AND sender = ?"
            args.append(sender.lower())
        if search:
            q += " AND (subject LIKE ? OR sender LIKE ? OR summary LIKE ?)"
            like = f"%{search}%"
            args += [like, like, like]
        q += " ORDER BY date DESC LIMIT ? OFFSET ?"
        args += [limit, max(0, int(offset))]
        return [_row_to_msg(r) for r in self.conn.execute(q, args)]

    # ---- mutes ------------------------------------------------------------
    def mute_marks(self) -> dict[str, str]:
        return {r["message_id"]: r["sender"] for r in self.conn.execute("SELECT message_id, sender FROM mute_marks")}

    def set_mute_marks(self, marks: dict[str, str]) -> None:
        """Replace the marks with exactly these {message id: sender}."""
        with self.tx() as c:
            c.execute(
                f"DELETE FROM mute_marks WHERE message_id NOT IN ({','.join('?' * len(marks))})" if marks else "DELETE FROM mute_marks",
                list(marks),
            )
            for mid, sender in marks.items():
                c.execute(
                    "INSERT OR IGNORE INTO mute_marks(message_id, sender, seen_at) VALUES(?,?,?)",
                    (mid, sender.lower(), _iso(utcnow())),
                )

    def add_mute_mark(self, msg_id: str, sender: str) -> None:
        with self.tx() as c:
            c.execute(
                "INSERT OR REPLACE INTO mute_marks(message_id, sender, seen_at) VALUES(?,?,?)",
                (msg_id, sender.lower(), _iso(utcnow())),
            )

    def remove_mute(self, sender: str) -> None:
        with self.tx() as c:
            c.execute("DELETE FROM mute_marks WHERE sender=?", (sender.lower(),))

    def muted_senders(self) -> set[str]:
        return {r["sender"] for r in self.conn.execute("SELECT DISTINCT sender FROM mute_marks")}

    def muted_detail(self) -> list[dict]:
        rows = self.conn.execute(
            "SELECT sender, COUNT(*) AS marks, MIN(seen_at) AS since FROM mute_marks GROUP BY sender ORDER BY since DESC"
        )
        return [dict(r) for r in rows]

    # ---- keeps ------------------------------------------------------------
    def keep_marks(self) -> dict[str, str]:
        return {r["message_id"]: r["sender"] for r in self.conn.execute("SELECT message_id, sender FROM keep_marks")}

    def set_keep_marks(self, marks: dict[str, str]) -> None:
        """Replace the marks with exactly these {message id: sender}; marks already
        known keep the time they were first seen."""
        with self.tx() as c:
            c.execute(
                f"DELETE FROM keep_marks WHERE message_id NOT IN ({','.join('?' * len(marks))})" if marks else "DELETE FROM keep_marks",
                list(marks),
            )
            for mid, sender in marks.items():
                c.execute(
                    "INSERT OR IGNORE INTO keep_marks(message_id, sender, seen_at) VALUES(?,?,?)",
                    (mid, sender.lower(), _iso(utcnow())),
                )

    def add_keep_mark(self, msg_id: str, sender: str, when: datetime | None = None) -> None:
        with self.tx() as c:
            c.execute(
                "INSERT OR REPLACE INTO keep_marks(message_id, sender, seen_at) VALUES(?,?,?)",
                (msg_id, sender.lower(), _iso(when or utcnow())),
            )

    def remove_keep(self, sender: str) -> None:
        with self.tx() as c:
            c.execute("DELETE FROM keep_marks WHERE sender=?", (sender.lower(),))

    def kept_senders(self) -> dict[str, datetime]:
        """{sender: when you last chose to keep them}."""
        rows = self.conn.execute("SELECT sender, MAX(seen_at) AS kept_at FROM keep_marks GROUP BY sender")
        return {r["sender"]: _parse_iso(r["kept_at"]) for r in rows}

    def drafts(self, limit: int = 100) -> list[tuple[StoredMessage, str, str]]:
        rows = self.conn.execute(
            "SELECT d.draft_id, d.created_at, m.* FROM drafts d JOIN messages m ON m.id=d.message_id "
            "ORDER BY d.created_at DESC LIMIT ?",
            (limit,),
        ).fetchall()
        return [(_row_to_msg(r), r["draft_id"], r["created_at"]) for r in rows]

    # ---- corrections & learned rules --------------------------------------
    def record_correction(self, msg_id: str, to_category: Category, source: str = "gmail") -> bool:
        """Record that the user moved a message to another category.
        Returns True if this changed anything."""
        m = self.get_message(msg_id)
        if not m or m.effective_category == to_category:
            return False
        with self.tx() as c:
            c.execute("UPDATE messages SET corrected_to=? WHERE id=?", (to_category.value, msg_id))
            c.execute(
                "INSERT INTO corrections(message_id,sender,from_category,to_category,source,at) VALUES(?,?,?,?,?,?)",
                (msg_id, m.sender, m.effective_category.value, to_category.value, source, _iso(utcnow())),
            )
        if not {Category.HISTORICAL, Category.HANDLED} & {m.effective_category, to_category}:
            # "Historical Action" is about an email's age and "Handled" about what
            # you did with it, not about its sender: nothing to learn.
            self.learn_from_correction(m.sender, to_category, source)
        return True

    def needs_me_older_than(self, cutoff: datetime, limit: int = 500) -> list[str]:
        """Ids of "needs me" mail from before ``cutoff`` that was never moved to
        Historical Action (so mail you moved back to Needs me stays there)."""
        rows = self.conn.execute(
            "SELECT id FROM messages WHERE COALESCE(corrected_to, category) = ? AND category != ? AND date < ? "
            "ORDER BY date DESC LIMIT ?",
            (Category.NEEDS_ME.value, Category.HISTORICAL.value, _iso(cutoff), limit),
        )
        return [r["id"] for r in rows]

    def thread_messages(self, thread_id: str) -> list[StoredMessage]:
        rows = self.conn.execute("SELECT * FROM messages WHERE thread_id=? ORDER BY date", (thread_id,))
        return [_row_to_msg(r) for r in rows]

    def action_threads(self, categories: tuple[Category, ...], limit: int = 500) -> list[StoredMessage]:
        """One message per thread that has mail in ``categories`` (by effective
        category): the newest such message, newest first."""
        marks = ",".join("?" for _ in categories)
        rows = self.conn.execute(
            f"SELECT * FROM messages WHERE COALESCE(corrected_to, category) IN ({marks}) ORDER BY date DESC",
            tuple(c.value for c in categories),
        )
        out: list[StoredMessage] = []
        seen: set[str] = set()
        for r in rows:
            if r["thread_id"] in seen:
                continue
            seen.add(r["thread_id"])
            out.append(_row_to_msg(r))
            if len(out) >= limit:
                break
        return out

    def move_to_historical(self, msg_id: str) -> None:
        with self.tx() as c:
            c.execute(
                "UPDATE messages SET category=?, corrected_to=NULL WHERE id=?",
                (Category.HISTORICAL.value, msg_id),
            )

    def learn_from_correction(self, sender: str, category: Category, source: str = "feedback") -> None:
        """One correction teaches a sender rule. Two or more senders from the
        same domain corrected to the same category teach a domain rule."""
        now = _iso(utcnow())
        self.upsert_rule(f"sender:{sender.lower()}", category, source)
        domain = sender.rsplit("@", 1)[-1].lower() if "@" in sender else ""
        if not domain or domain in _FREEMAIL:
            return
        rows = self.conn.execute(
            "SELECT DISTINCT sender FROM corrections WHERE to_category=? AND sender LIKE ?",
            (category.value, f"%@{domain}"),
        ).fetchall()
        if len(rows) >= 2:
            self.upsert_rule(f"domain:{domain}", category, source)
        _ = now

    def upsert_rule(self, key: str, category: Category, source: str = "manual") -> None:
        now = _iso(utcnow())
        with self.tx() as c:
            c.execute(
                """INSERT INTO learned_rules(key,category,hits,source,created_at,updated_at) VALUES(?,?,0,?,?,?)
                   ON CONFLICT(key) DO UPDATE SET category=excluded.category, source=excluded.source,
                   updated_at=excluded.updated_at""",
                (key, category.value, source, now, now),
            )

    def delete_rule(self, key: str) -> None:
        with self.tx() as c:
            c.execute("DELETE FROM learned_rules WHERE key=?", (key,))

    def learned_rules(self) -> dict[str, Category]:
        return {r["key"]: _category(r["category"]) for r in self.conn.execute("SELECT key, category FROM learned_rules")}

    def learned_rules_detail(self) -> list[dict]:
        return [dict(r) for r in self.conn.execute("SELECT * FROM learned_rules ORDER BY updated_at DESC")]

    def bump_rule_hit(self, key: str) -> None:
        with self.tx() as c:
            c.execute("UPDATE learned_rules SET hits = hits + 1 WHERE key=?", (key,))

    def corrections(self, limit: int = 100) -> list[dict]:
        return [dict(r) for r in self.conn.execute("SELECT * FROM corrections ORDER BY at DESC LIMIT ?", (limit,))]

    # ---- runs & spend -------------------------------------------------------
    def start_run(self, kind: str, dry_run: bool = False) -> int:
        with self.tx() as c:
            cur = c.execute(
                "INSERT INTO runs(kind, started_at, dry_run) VALUES(?,?,?)", (kind, _iso(utcnow()), int(dry_run))
            )
            return int(cur.lastrowid)

    def finish_run(self, run_id: int, stats: RunStats) -> None:
        with self.tx() as c:
            c.execute(
                """UPDATE runs SET finished_at=?, processed=?, archived=?, drafted=?, corrections_learned=?,
                   llm_calls=?, input_tokens=?, output_tokens=?, cost_usd=?, errors=?, by_category=? WHERE id=?""",
                (
                    _iso(utcnow()),
                    stats.processed,
                    stats.archived,
                    stats.drafted,
                    stats.corrections_learned,
                    stats.llm_calls,
                    stats.input_tokens,
                    stats.output_tokens,
                    stats.cost_usd,
                    stats.errors,
                    json.dumps(stats.by_category),
                    run_id,
                ),
            )

    def runs(self, limit: int = 50) -> list[dict]:
        return [dict(r) for r in self.conn.execute("SELECT * FROM runs ORDER BY id DESC LIMIT ?", (limit,))]

    def spend_this_month(self, now: datetime | None = None) -> float:
        now = now or utcnow()
        start = now.replace(day=1, hour=0, minute=0, second=0, microsecond=0)
        r = self.conn.execute(
            "SELECT COALESCE(SUM(cost_usd),0) AS s FROM runs WHERE started_at >= ?", (_iso(start),)
        ).fetchone()
        return float(r["s"])

    def category_counts(self, since: datetime) -> dict[str, int]:
        rows = self.conn.execute(
            "SELECT COALESCE(corrected_to, category) AS c, COUNT(*) AS n FROM messages WHERE date >= ? GROUP BY c",
            (_iso(since),),
        ).fetchall()
        return {r["c"]: r["n"] for r in rows}

    def tag_counts(self, since: datetime) -> dict[str, int]:
        rows = self.conn.execute(
            "SELECT j.value AS t, COUNT(*) AS n FROM messages m, json_each(COALESCE(m.tags_json,'[]')) j "
            "WHERE m.date >= ? GROUP BY j.value ORDER BY n DESC",
            (_iso(since),),
        ).fetchall()
        return {r["t"]: r["n"] for r in rows}

    def accuracy(self, since: datetime | None = None) -> tuple[int, int]:
        """(total classified, total corrected) - a rough accuracy signal."""
        since = since or (utcnow() - timedelta(days=30))
        r = self.conn.execute(
            "SELECT COUNT(*) AS n, SUM(CASE WHEN corrected_to IS NOT NULL THEN 1 ELSE 0 END) AS c "
            "FROM messages WHERE date >= ?",
            (_iso(since),),
        ).fetchone()
        return int(r["n"] or 0), int(r["c"] or 0)


# Never learn a whole-domain rule for shared consumer mail domains.
_FREEMAIL = {
    "gmail.com",
    "googlemail.com",
    "outlook.com",
    "hotmail.com",
    "live.com",
    "yahoo.com",
    "icloud.com",
    "me.com",
    "aol.com",
    "proton.me",
    "protonmail.com",
    "fastmail.com",
    "hey.com",
}
