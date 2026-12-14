from __future__ import annotations

import json
import stat
from pathlib import Path
from types import SimpleNamespace

import pytest
from google.auth.exceptions import RefreshError
from google.oauth2.credentials import Credentials

from inboxish import auth

ENV = {"GMAIL_CLIENT_ID": "cid", "GMAIL_CLIENT_SECRET": "csecret", "GMAIL_REFRESH_TOKEN": "rtok"}


@pytest.fixture(autouse=True)
def _clean_env(monkeypatch: pytest.MonkeyPatch) -> None:
    for k in ENV:
        monkeypatch.delenv(k, raising=False)


@pytest.fixture
def refreshes(monkeypatch: pytest.MonkeyPatch) -> list[Credentials]:
    """Replace the network refresh with a local fake that sets a token."""
    calls: list[Credentials] = []

    def fake_refresh(self: Credentials, request: object) -> None:
        calls.append(self)
        self.token = "fresh-access-token"
        self.expiry = None

    monkeypatch.setattr(Credentials, "refresh", fake_refresh)
    return calls


def test_scopes() -> None:
    assert auth.SCOPES == [
        "https://www.googleapis.com/auth/gmail.modify",
        "https://www.googleapis.com/auth/calendar.readonly",
    ]
    assert auth.DEFAULT_TOKEN_PATH == Path.home() / ".config" / "inboxish" / "token.json"


def test_load_credentials_env_mode(monkeypatch: pytest.MonkeyPatch, tmp_path: Path, refreshes: list) -> None:
    for k, v in ENV.items():
        monkeypatch.setenv(k, v)
    creds = auth.load_credentials(tmp_path / "missing.json")
    assert creds.client_id == "cid"
    assert creds.client_secret == "csecret"
    assert creds.refresh_token == "rtok"
    assert creds.token_uri == "https://oauth2.googleapis.com/token"
    assert list(creds.scopes) == auth.SCOPES
    assert creds.token == "fresh-access-token"
    assert len(refreshes) == 1
    assert not (tmp_path / "missing.json").exists()  # env mode never writes a token file


def test_partial_env_falls_back_to_file(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:
    monkeypatch.setenv("GMAIL_CLIENT_ID", "cid")
    with pytest.raises(auth.AuthError, match="inboxish auth"):
        auth.load_credentials(tmp_path / "nope.json")


def _write_token(path: Path, **extra: object) -> None:
    data = {
        "client_id": "fcid",
        "client_secret": "fsecret",
        "refresh_token": "frtok",
        "token_uri": "https://oauth2.googleapis.com/token",
        "scopes": auth.SCOPES,
        **extra,
    }
    path.write_text(json.dumps(data))


def test_load_credentials_from_file_refreshes_and_persists(tmp_path: Path, refreshes: list) -> None:
    token = tmp_path / "token.json"
    _write_token(token)
    creds = auth.load_credentials(token)
    assert creds.refresh_token == "frtok"
    assert creds.token == "fresh-access-token"
    assert len(refreshes) == 1
    assert json.loads(token.read_text())["token"] == "fresh-access-token"
    assert stat.S_IMODE(token.stat().st_mode) == 0o600


def test_valid_token_not_refreshed(tmp_path: Path, refreshes: list) -> None:
    token = tmp_path / "token.json"
    _write_token(token, token="still-good", expiry="2999-01-01T00:00:00Z")
    creds = auth.load_credentials(token)
    assert creds.token == "still-good"
    assert refreshes == []


def test_refresh_error_becomes_auth_error(monkeypatch: pytest.MonkeyPatch) -> None:
    for k, v in ENV.items():
        monkeypatch.setenv(k, v)

    def boom(self: Credentials, request: object) -> None:
        raise RefreshError("invalid_grant: Token has been expired or revoked.")

    monkeypatch.setattr(Credentials, "refresh", boom)
    with pytest.raises(auth.AuthError) as exc:
        auth.load_credentials()
    msg = str(exc.value)
    assert "inboxish auth" in msg
    assert "Testing" in msg and "7 days" in msg and "In production" in msg
    assert "unverified app" in msg


def test_run_oauth_flow_saves_token(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:
    seen: dict = {}
    creds = Credentials(
        token="at", refresh_token="rt", client_id="c", client_secret="s",
        token_uri=auth.TOKEN_URI, scopes=auth.SCOPES,
    )  # fmt: skip

    class FakeFlow:
        @classmethod
        def from_client_secrets_file(cls, path: str, scopes: list[str]) -> FakeFlow:
            seen["path"], seen["scopes"] = path, scopes
            return cls()

        def run_local_server(self, **kwargs: object) -> Credentials:
            seen["kwargs"] = kwargs
            return creds

    import google_auth_oauthlib.flow

    monkeypatch.setattr(google_auth_oauthlib.flow, "InstalledAppFlow", FakeFlow)
    token = tmp_path / "deep" / "dir" / "token.json"
    out = auth.run_oauth_flow(tmp_path / "client_secret.json", token, open_browser=False)
    assert out is creds
    assert seen["scopes"] == auth.SCOPES
    assert seen["kwargs"] == {"port": 0, "open_browser": False, "access_type": "offline", "prompt": "consent"}
    assert json.loads(token.read_text())["refresh_token"] == "rt"
    assert stat.S_IMODE(token.stat().st_mode) == 0o600


def test_secrets_for_github() -> None:
    creds = Credentials(token=None, refresh_token="rt", client_id="c", client_secret="s", token_uri=auth.TOKEN_URI)
    assert auth.secrets_for_github(creds) == {
        "GMAIL_CLIENT_ID": "c",
        "GMAIL_CLIENT_SECRET": "s",
        "GMAIL_REFRESH_TOKEN": "rt",
    }
    with pytest.raises(auth.AuthError):
        auth.secrets_for_github(Credentials(token="x"))


def test_build_providers(monkeypatch: pytest.MonkeyPatch, refreshes: list) -> None:
    for k, v in ENV.items():
        monkeypatch.setenv(k, v)
    built: list[tuple] = []

    def fake_build(api: str, version: str, credentials: object, cache_discovery: bool) -> SimpleNamespace:
        built.append((api, version, cache_discovery))
        return SimpleNamespace(api=api)

    import googleapiclient.discovery

    monkeypatch.setattr(googleapiclient.discovery, "build", fake_build)
    gmail, gcal = auth.build_providers()
    assert built == [("gmail", "v1", False), ("calendar", "v3", False)]
    assert gmail._service.api == "gmail" and gcal._service.api == "calendar"
