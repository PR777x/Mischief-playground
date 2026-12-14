from types import SimpleNamespace

import anthropic
import httpx2
import pytest
from conftest import NOW, make_email

from inboxish.config import Config
from inboxish.llm import ClaudeLLM, _Batch, _Deadline, _Item, _Package
from inboxish.models import Category, Classification


def usage(i=1000, o=200):
    return SimpleNamespace(input_tokens=i, output_tokens=o, cache_creation_input_tokens=0, cache_read_input_tokens=0)


class FakeMessages:
    def __init__(self, parse_results=None, create_result=None, error=None):
        self.parse_results = list(parse_results or [])
        self.create_result = create_result
        self.error = error
        self.parse_calls = []
        self.create_calls = []

    def parse(self, **kw):
        self.parse_calls.append(kw)
        if self.error:
            raise self.error
        return self.parse_results.pop(0)

    def create(self, **kw):
        self.create_calls.append(kw)
        if self.error:
            raise self.error
        return self.create_result


class FakeClient:
    def __init__(self, **kw):
        self.messages = FakeMessages(**kw)
        self.beta = SimpleNamespace(messages=self.messages)


def parsed(items, stop="end_turn"):
    return SimpleNamespace(parsed_output=_Batch(results=items) if items is not None else None, stop_reason=stop, usage=usage())


def item(id, category="fyi", **kw):
    base = dict(id=id, category=category, confidence=0.8, needs_reply=False, summary="s", reason="r", deadlines=[], package=None)
    base.update(kw)
    return _Item(**base)


def test_classify_maps_results_and_tracks_cost():
    cfg = Config()
    e1, e2 = make_email(), make_email()
    client = FakeClient(parse_results=[parsed([
        item(e1.id, "needs_me", confidence=1.7, needs_reply=True, deadlines=[_Deadline(description="pay", due="2026-12-20")]),
        item(e2.id, "receipt", package=_Package(carrier="UPS", tracking_number="1Z", status="shipped", eta="")),
        item("not-in-batch", "junk"),
    ])])
    llm = ClaudeLLM(cfg, client=client)
    out = llm.classify([e1, e2], {}, NOW)
    assert set(out) == {e1.id, e2.id}
    assert out[e1.id].category == Category.NEEDS_ME and out[e1.id].confidence == 1.0 and out[e1.id].needs_reply
    assert out[e1.id].deadlines[0].due == "2026-12-20"
    assert out[e2.id].package.carrier == "UPS"
    call = client.messages.parse_calls[0]
    assert call["model"] == "claude-haiku-5-5"
    assert call["output_config"] == {"effort": "low"} and call["output_format"] is _Batch
    assert e1.id in call["messages"][0]["content"]
    assert llm.usage.calls == 1 and llm.usage.cost_usd == pytest.approx((1000 * 0.10 + 200 * 0.50) / 1e6)


def test_classify_batches():
    cfg = Config.model_validate({"llm": {"batch_size": 2}})
    emails = [make_email() for _ in range(5)]
    client = FakeClient(parse_results=[parsed([item(e.id) for e in emails[i:i + 2]]) for i in range(0, 5, 2)])
    out = ClaudeLLM(cfg, client=client).classify(emails, {}, NOW)
    assert len(out) == 5 and len(client.messages.parse_calls) == 3


def test_budget_stops_further_batches():
    cfg = Config.model_validate({"llm": {"batch_size": 1}})
    emails = [make_email() for _ in range(3)]
    client = FakeClient(parse_results=[parsed([item(e.id)]) for e in emails])
    llm = ClaudeLLM(cfg, client=client, budget_remaining_usd=0.0001)
    llm.classify(emails, {}, NOW)
    assert len(client.messages.parse_calls) == 1


def test_refusal_or_empty_returns_nothing():
    e = make_email()
    assert ClaudeLLM(Config(), client=FakeClient(parse_results=[parsed([item(e.id)], stop="refusal")])).classify([e], {}, NOW) == {}
    assert ClaudeLLM(Config(), client=FakeClient(parse_results=[parsed(None)])).classify([e], {}, NOW) == {}


@pytest.mark.parametrize("err", [
    anthropic.APIConnectionError(request=httpx2.Request("POST", "https://api.anthropic.com/v1/messages")),
    anthropic.AuthenticationError("bad key", response=httpx2.Response(401, request=httpx2.Request("POST", "https://x")), body=None),
])
def test_api_errors_fall_back(err):
    e = make_email()
    assert ClaudeLLM(Config(), client=FakeClient(error=err)).classify([e], {}, NOW) == {}


def test_prompt_contains_hint_and_truncates_body():
    cfg = Config.model_validate({"llm": {"max_body_chars": 50}})
    e = make_email(body="x" * 500)
    client = FakeClient(parse_results=[parsed([item(e.id)])])
    ClaudeLLM(cfg, client=client).classify([e], {e.id: Classification(Category.NEWSLETTER, 0.7, "heuristic:bulk", reason="has unsubscribe link")}, NOW)
    content = client.messages.parse_calls[0]["messages"][0]["content"]
    assert "Rule-based guess: newsletter" in content and "[... truncated]" in content and "x" * 51 not in content


def test_draft_uses_fallbacks_for_opus():
    e = make_email(sender="p@x.example", body="Can you help?")
    resp = SimpleNamespace(content=[SimpleNamespace(type="text", text="Sure, happy to help.")], stop_reason="end_turn", usage=usage())
    client = FakeClient(create_result=resp)
    cfg = Config.model_validate({"drafts": {"signature": "- Me", "about_me": "I am me"}})
    out = ClaudeLLM(cfg, client=client).draft_reply(e, [e])
    assert out == "Sure, happy to help."
    call = client.messages.create_calls[0]
    assert call["model"] == "claude-opus-5-5" and call["fallbacks"] == "default"
    assert "server-side-fallback-2026-07-01" in call["betas"]
    assert "- Me" in call["messages"][0]["content"] and "I am me" in call["messages"][0]["content"]


def test_draft_refusal_returns_none():
    resp = SimpleNamespace(content=[], stop_reason="refusal", usage=usage())
    assert ClaudeLLM(Config(), client=FakeClient(create_result=resp)).draft_reply(make_email(), []) is None


def test_digest_summary():
    from inboxish.llm import _Digest, _DigestItem

    d = _Digest(overview="Busy week", highlights=[_DigestItem(source="W", headline="H", why_it_matters="Y")])
    client = FakeClient(parse_results=[SimpleNamespace(parsed_output=d, stop_reason="end_turn", usage=usage())])
    out = ClaudeLLM(Config(), client=client).digest([{"sender": "a", "sender_name": "A", "subject": "s", "summary": ""}])
    assert out["overview"] == "Busy week" and out["highlights"][0]["headline"] == "H"
    assert ClaudeLLM(Config(), client=FakeClient()).digest([]) is None
