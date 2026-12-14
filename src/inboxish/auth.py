"""Google OAuth helpers.

Two modes:

* **Local**: `inboxish auth` runs the installed-app OAuth flow once and stores an
  authorized-user token at ``~/.config/inboxish/token.json``.
* **CI** (GitHub Actions): the client id/secret and refresh token come from the
  ``GMAIL_CLIENT_ID`` / ``GMAIL_CLIENT_SECRET`` / ``GMAIL_REFRESH_TOKEN`` secrets.
"""

from __future__ import annotations

import logging
import os
from pathlib import Path
from typing import TYPE_CHECKING, Any

from google.auth.exceptions import RefreshError
from google.auth.transport.requests import Request
from google.oauth2.credentials import Credentials

if TYPE_CHECKING:
    from .providers.gcal import GoogleCalendarProvider
    from .providers.gmail import GmailProvider

log = logging.getLogger(__name__)

SCOPES = [
    "https://www.googleapis.com/auth/gmail.modify",
    "https://www.googleapis.com/auth/calendar.readonly",
]
DEFAULT_TOKEN_PATH = Path.home() / ".config" / "inboxish" / "token.json"
TOKEN_URI = "https://oauth2.googleapis.com/token"
ENV_VARS = ("GMAIL_CLIENT_ID", "GMAIL_CLIENT_SECRET", "GMAIL_REFRESH_TOKEN")

_REAUTH_HELP = (
    "Re-run `inboxish auth` to get a new token (and update the GMAIL_REFRESH_TOKEN "
    "secret if you run on GitHub Actions). Note: if your Google Cloud OAuth consent "
    "screen is left in 'Testing' publishing status, Google expires refresh tokens "
    "after 7 days. Set the consent screen to 'In production' - that's fine for "
    "personal use; you'll see an 'unverified app' warning during sign-in that you "
    "can click through (Advanced -> Go to app)."
)


class AuthError(RuntimeError):
    """Raised when Google credentials are missing, invalid or expired."""


def _write_private(path: Path, content: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(fd, "w", encoding="utf-8") as fh:
        fh.write(content)
    os.chmod(path, 0o600)


def _env_credentials() -> Credentials | None:
    values = {k: os.environ.get(k, "").strip() for k in ENV_VARS}
    if all(values.values()):
        return Credentials(
            token=None,
            refresh_token=values["GMAIL_REFRESH_TOKEN"],
            client_id=values["GMAIL_CLIENT_ID"],
            client_secret=values["GMAIL_CLIENT_SECRET"],
            token_uri=TOKEN_URI,
            scopes=SCOPES,
        )
    if any(values.values()):
        missing = [k for k, v in values.items() if not v]
        log.warning("Ignoring partial Google credentials in env; missing: %s", ", ".join(missing))
    return None


def load_credentials(token_path: Path | str | None = None) -> Credentials:
    """Load Google credentials from env vars (CI) or the local token file.

    Refreshes the access token if needed. Raises :class:`AuthError` with
    instructions if there are no credentials or they can't be refreshed.
    """
    creds = _env_credentials()
    from_file: Path | None = None
    if creds is None:
        from_file = Path(token_path) if token_path else DEFAULT_TOKEN_PATH
        if not from_file.exists():
            raise AuthError(
                f"No Google credentials found (looked for {', '.join(ENV_VARS)} env vars and "
                f"{from_file}). Run `inboxish auth` first."
            )
        try:
            creds = Credentials.from_authorized_user_file(str(from_file), SCOPES)
        except (ValueError, OSError) as exc:
            raise AuthError(f"Could not read token file {from_file}: {exc}. {_REAUTH_HELP}") from exc

    if not creds.valid:
        if not creds.refresh_token:
            raise AuthError(f"Google credentials have no refresh token. {_REAUTH_HELP}")
        try:
            creds.refresh(Request())
        except RefreshError as exc:
            raise AuthError(f"Google refused to refresh the access token ({exc}). {_REAUTH_HELP}") from exc
        if from_file is not None:
            try:
                _write_private(from_file, creds.to_json())
            except OSError:
                log.debug("could not persist refreshed token", exc_info=True)
    return creds


def run_oauth_flow(
    client_secrets_file: Path | str, token_path: Path | str | None = None, open_browser: bool = True
) -> Credentials:
    """Run the installed-app OAuth flow in a browser and save the token (mode 600)."""
    from google_auth_oauthlib.flow import InstalledAppFlow

    flow = InstalledAppFlow.from_client_secrets_file(str(client_secrets_file), scopes=SCOPES)
    creds = flow.run_local_server(port=0, open_browser=open_browser, access_type="offline", prompt="consent")
    path = Path(token_path) if token_path else DEFAULT_TOKEN_PATH
    _write_private(path, creds.to_json())
    log.info("Saved Google token to %s", path)
    return creds


def secrets_for_github(creds: Credentials) -> dict[str, str]:
    """The GitHub Actions secrets needed for CI mode."""
    if not creds.refresh_token:
        raise AuthError(f"These credentials have no refresh token. {_REAUTH_HELP}")
    return {
        "GMAIL_CLIENT_ID": creds.client_id or "",
        "GMAIL_CLIENT_SECRET": creds.client_secret or "",
        "GMAIL_REFRESH_TOKEN": creds.refresh_token,
    }


def build_providers(
    config: Any = None, token_path: Path | str | None = None
) -> tuple[GmailProvider, GoogleCalendarProvider]:
    """Build real Gmail + Calendar providers from stored credentials.

    ``config`` is accepted for future options and currently unused.
    """
    from .providers.gcal import GoogleCalendarProvider
    from .providers.gmail import GmailProvider

    creds = load_credentials(token_path)
    return GmailProvider(credentials=creds), GoogleCalendarProvider(credentials=creds)
