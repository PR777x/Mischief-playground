"""`inboxish demo`: a realistic fake inbox, run through the real pipeline
with FakeLLM, so you can see the brief, digest and dashboard without
connecting Gmail or spending anything. All names/companies are made up."""

from __future__ import annotations

import random
from datetime import datetime, timedelta, timezone

from .config import Config
from .llm import FakeLLM
from .models import CalendarEvent, Email
from .pipeline import Pipeline
from .providers.fake import FakeCalendarProvider, FakeMailProvider
from .store import Store

ME = "alex@example.com"

PEOPLE = [
    ("Priya Natarajan", "priya@northwind.example"),
    ("Marcus Lee", "marcus.lee@contoso.example"),
    ("Dana Ortiz", "dana@fabrikam.example"),
    ("Sam Whitaker", "sam.w@gmail.com"),
    ("Jordan Kim", "jordan@tailspin.example"),
]

NEWSLETTERS = [
    ("The Morning Stack", "hello@morningstack.substack.com", ["Five tools that changed how I ship", "Why your standups are too long", "The quiet rise of local-first apps"]),
    ("Design Weekly", "issue@designweekly.example", ["Color systems that scale", "Typography for dashboards", "Motion with restraint"]),
    ("Money Notes", "news@moneynotes.example", ["Rate cuts and your savings", "The subscription creep audit", "Index funds, explained again"]),
    ("Product Hunt Daily", "digest@producthunt.example", ["Top 5 launches today", "AI note-takers compared", "This week's makers"]),
]

PROMOS = [
    ("Gadget Barn", "deals@gadgetbarn.example", ["48 hours only: 40% off headphones", "Flash sale: smart plugs from $9", "Last chance - free shipping ends tonight"]),
    ("Cozy Threads", "offers@cozythreads.example", ["Our biggest sale of the year", "You left something in your cart", "Exclusive offer for you: 25% off"]),
]

RECEIPTS = [
    ("Stream+", "billing@streamplus.example", "Your Stream+ subscription renewed", "Thanks for your payment of $15.99. Your subscription renewed on Dec 12."),
    ("Bookshop", "orders@bookshop.example", "Your order has shipped", "Good news! Your order #4471 has shipped via UPS. Tracking: 1Z999AA10123456784. Arriving Tuesday."),
    ("Grocer", "no-reply@grocer.example", "Receipt for your order", "Thanks for your order. Total $82.40. Receipt attached."),
    ("ParcelCo", "notify@parcelco.example", "Out for delivery today", "Your package from Hardware Hub is out for delivery. USPS tracking 9400111899223817264512."),
    ("City Utilities", "noreply@cityutil.example", "Your bill is ready", "Your December statement is available. Amount due $64.12 by Dec 28."),
    ("TixHub", "orders@tixhub.example", "Your tickets: The Midnight Owls - Riverside Amphitheater", "Order #TX-88213 confirmed. 2 tickets, Sat Jan 17, 8:00 PM. Doors 7:00 PM. Mobile tickets are in the app."),
    ("SkyLine Air", "reservations@skyline-air.example", "Your flight confirmation - BOS to DEN", "Confirmation code QX7P2L. Departs Fri Jan 9, 6:45 AM. Check in opens 24 hours before departure."),
]

FYI = [
    ("GitHub", "notifications@github.example", "[acme/api] PR #212 merged", "Your pull request was merged into main."),
    ("Google", "no-reply@accounts.google.example", "Security alert: new sign-in", "New sign-in to your account from Chrome on Mac."),
    ("Calendar", "calendar-notification@google.example", "Invitation: Quarterly planning @ Thu", "You have been invited to Quarterly planning."),
    ("Jordan Kim", "jordan@tailspin.example", "Notes from today's sync", "Sharing the notes from today. Nothing needed from you, just FYI."),
]

NEEDS_ME = [
    (0, "Contract review - can you sign by Friday?", "Hi Alex, the vendor contract is ready. Can you review and sign by Friday? Legal approved the redlines."),
    (1, "Quick question about the Q1 budget", "Hey, could you confirm whether the design tools line item is still $4k? Need it for the deck tomorrow."),
    (2, "Dinner Saturday?", "Are you free Saturday for dinner? Thinking 7pm at the Italian place."),
    (4, "Approve the launch checklist", "Please approve the launch checklist when you get a chance - blocking the release."),
]


def _unsub(domain: str) -> dict[str, str]:
    return {"list-unsubscribe": f"<https://{domain}/unsubscribe?u=demo>, <mailto:unsubscribe@{domain}>", "list-id": f"<list.{domain}>"}


def build_demo_mailbox(now: datetime | None = None, seed: int = 7) -> FakeMailProvider:
    rnd = random.Random(seed)
    now = now or datetime.now(timezone.utc)
    mail = FakeMailProvider(address=ME, now=now)
    n = 0

    def add(sender_name, sender, subject, body, hours_ago, headers=None, unread=True, thread=None):
        nonlocal n
        n += 1
        mid = f"demo{n:03d}"
        mail.add(
            Email(
                id=mid,
                thread_id=thread or f"t{mid}",
                sender=sender,
                sender_name=sender_name,
                to=[ME],
                subject=subject,
                date=now - timedelta(hours=hours_ago),
                snippet=body[:140],
                body_text=body,
                labels=["UNREAD"] if unread else [],
                headers=headers or {},
            )
        )
        return mid

    for idx, subject, body in NEEDS_ME:
        name, addr = PEOPLE[idx]
        add(name, addr, subject, body, rnd.uniform(1, 30))
    for name, addr, subject, body in FYI:
        h = {"auto-submitted": "auto-generated"} if "no-reply" in addr or "notifications" in addr else {}
        add(name, addr, subject, body, rnd.uniform(1, 40), headers=h, unread=rnd.random() < 0.5)
    for name, addr, subject, body in RECEIPTS:
        add(name, addr, subject, body, rnd.uniform(2, 60), headers={"auto-submitted": "auto-generated"})
    # Two weeks of newsletters and promos (for the digest + unsubscribe suggestions)
    for day in range(14):
        for name, addr, subjects in NEWSLETTERS:
            if rnd.random() < 0.45:
                subj = rnd.choice(subjects)
                add(name, addr, subj, f"This week in {name}: {subj.lower()}. Plus links we loved and a reader question.",
                    day * 24 + rnd.uniform(0, 20), headers=_unsub(addr.split("@")[1]), unread=rnd.random() < 0.7)
        for name, addr, subjects in PROMOS:
            if rnd.random() < 0.5:
                add(name, addr, rnd.choice(subjects), "Shop now. Limited time. Don't miss out.",
                    day * 24 + rnd.uniform(0, 20), headers=_unsub(addr.split("@")[1]), unread=True)
    return mail


def demo_calendar(now: datetime, tzname: str = "UTC") -> FakeCalendarProvider:
    from zoneinfo import ZoneInfo

    local = now.astimezone(ZoneInfo(tzname)).replace(minute=0, second=0, microsecond=0)
    day = local.replace(hour=0)
    return FakeCalendarProvider(
        events=[
            CalendarEvent("Focus block", day.replace(hour=9), day.replace(hour=11)),
            CalendarEvent("1:1 with Priya", day.replace(hour=13), day.replace(hour=13, minute=30), link="https://meet.example/abc"),
            CalendarEvent("Dentist", day.replace(hour=16, minute=30), day.replace(hour=17, minute=15), location="Main St Dental"),
            CalendarEvent("Team offsite (all day)", day, day + timedelta(days=1), all_day=True),
        ]
    )


def run_demo(store_path: str = ":memory:", config: Config | None = None, now: datetime | None = None):
    """Build the fake inbox, run triage over it twice (simulating 15-minute
    runs), and return (config, store, mail, calendar, llm)."""
    now = now or datetime.now(timezone.utc)
    config = config or Config.model_validate(
        {
            "timezone": "America/New_York",
            "vip_senders": ["priya@northwind.example"],
            "triage": {"lookback_days": 15, "max_per_run": 500},
            "drafts": {"about_me": "Alex runs product at a small startup.", "signature": "- Alex"},
        }
    )
    store = Store(store_path)
    mail = build_demo_mailbox(now)
    cal = demo_calendar(now, config.timezone)
    llm = FakeLLM(config)
    Pipeline(config, store, mail, llm, now=now).run_triage()
    return config, store, mail, cal, llm
