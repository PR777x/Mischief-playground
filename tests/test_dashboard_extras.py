"""Dashboard pages: Waiting on others, Support, Packages."""

import re
from datetime import datetime, timezone

import pytest

pytest.importorskip("fastapi")
from conftest import ME, make_email  # noqa: E402
from fastapi.testclient import TestClient  # noqa: E402

from inboxish.config import Config  # noqa: E402
from inboxish.llm import FakeLLM  # noqa: E402
from inboxish.packages import build_board, tracking_url  # noqa: E402
from inboxish.pipeline import Pipeline  # noqa: E402
from inboxish.providers.fake import FakeMailProvider  # noqa: E402
from inboxish.waiting import track_waiting  # noqa: E402
from inboxish.web.app import create_app  # noqa: E402

REAL_NOW = datetime.now(timezone.utc)


@pytest.fixture
def live_mail():
    return FakeMailProvider(address=ME, now=REAL_NOW)


def cfg():
    return Config.model_validate({"timezone": "America/New_York", "labels": {"prefix": ""},
                                  "support": [{"name": "Shop", "addresses": ["help@shop.example"]}]})


def test_tracking_urls():
    assert tracking_url("UPS", "1Z999AA10123456784").startswith("https://www.ups.com/track?tracknum=1Z999")
    assert tracking_url("UPS", "bad number<script>") == ""
    assert tracking_url("Amazon", "TBA123456789") == ""


def test_package_board_groups_by_tracking_number(store, live_mail):
    c = cfg()
    body = "Your package shipped via UPS 1Z999AA10123456784"
    live_mail.add(make_email(sender="orders@shop.example", subject="Shipped", body=body, hours_ago=48, now=REAL_NOW))
    live_mail.add(make_email(sender="orders@shop.example", subject="Out for delivery",
                             body="Out for delivery today. UPS 1Z999AA10123456784", hours_ago=2, now=REAL_NOW))
    live_mail.add(make_email(sender="a@b.example", subject="Delivered", body="Your parcel was delivered. USPS",
                             hours_ago=5, now=REAL_NOW))
    Pipeline(c, store, live_mail, FakeLLM(c), now=REAL_NOW).run_triage()
    board = build_board(store, REAL_NOW)
    assert len(board.arriving) == 1 and board.arriving[0].emails == 2
    assert board.arriving[0].status == "out for delivery" and board.arriving[0].tracking_link
    assert len(board.delivered) == 1
    page = TestClient(create_app(store, c, mail=live_mail)).get("/packages").text
    assert "On the way" in page and "1Z999AA10123456784" in page and "ups.com/track" in page


def test_waiting_page_and_stop(store, live_mail):
    c = cfg()
    s = make_email(sender=ME, subject="Contract", body="Can you sign it?", hours_ago=24 * 4,
                   to=["jane@acme.example"], now=REAL_NOW)
    s.labels = ["SENT"]
    live_mail.add(s)
    track_waiting(live_mail, store, c, REAL_NOW)
    client = TestClient(create_app(store, c, mail=live_mail))
    page = client.get("/waiting").text
    assert "Contract" in page and "jane@acme.example" in page
    token = re.search(r'name="csrf" value="([^"]+)"', page).group(1)
    assert client.post("/waiting/stop", data={"msg": s.id}).status_code == 403
    r = client.post("/waiting/stop", data={"csrf": token, "msg": s.id}, follow_redirects=False)
    assert r.status_code == 303 and "Stopped" in r.headers["location"].replace("+", " ")
    assert c.waiting_label not in live_mail.messages[s.id].labels
    assert "Nobody owes you a reply" in client.get("/waiting").text
    assert "Waiting on others" in client.get("/actions").text


def test_support_page(store, live_mail):
    c = cfg()
    live_mail.add(make_email(sender="buyer@x.example", subject="Where is my order?", to=["help@shop.example"],
                             hours_ago=30, now=REAL_NOW))
    Pipeline(c, store, live_mail, FakeLLM(c), now=REAL_NOW).run_triage()
    page = TestClient(create_app(store, c, mail=live_mail)).get("/support").text
    assert "Where is my order?" in page and "Overdue" in page


def test_pages_render_empty_and_read_only(store):
    c = Config.model_validate({})
    client = TestClient(create_app(store, c, mail=None))
    for path in ("/waiting", "/support", "/packages"):
        assert client.get(path).status_code == 200
    assert "No support sites" in client.get("/support").text
