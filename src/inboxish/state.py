"""Encrypted state for GitHub Actions.

Your repo is public, so the SQLite state (senders, subjects, one-line
summaries) is encrypted with a key that only lives in a GitHub Actions
secret (INBOXISH_STATE_KEY) and on your own machine. Caches and artifacts
only ever hold ciphertext.
"""

from __future__ import annotations

import io
import json
import os
import urllib.error
import urllib.request
import zipfile
from pathlib import Path

from cryptography.fernet import Fernet, InvalidToken

KEY_ENV = "INBOXISH_STATE_KEY"
ARTIFACT_NAME = "inboxish-state"
ENCRYPTED_NAME = "inboxish.db.enc"


class StateError(RuntimeError):
    pass


def generate_key() -> str:
    return Fernet.generate_key().decode()


def _fernet(key: str | None = None) -> Fernet:
    key = key or os.environ.get(KEY_ENV, "")
    if not key:
        raise StateError(f"No encryption key: set the {KEY_ENV} environment variable (create one with `inboxish state keygen`).")
    try:
        return Fernet(key.strip().encode())
    except (ValueError, TypeError) as e:
        raise StateError(f"{KEY_ENV} is not a valid key (expected the output of `inboxish state keygen`).") from e


def encrypt_file(src: str | Path, dst: str | Path, key: str | None = None) -> None:
    data = Path(src).read_bytes()
    Path(dst).write_bytes(_fernet(key).encrypt(data))


def decrypt_file(src: str | Path, dst: str | Path, key: str | None = None) -> None:
    try:
        data = _fernet(key).decrypt(Path(src).read_bytes())
    except InvalidToken as e:
        raise StateError("Could not decrypt state: wrong key, or the file is corrupted.") from e
    Path(dst).parent.mkdir(parents=True, exist_ok=True)
    Path(dst).write_bytes(data)


# --------------------------------------------------------------------------
# Pull the latest encrypted state artifact from GitHub Actions (for the dashboard)
# --------------------------------------------------------------------------
class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):  # noqa: D401
        return None


def _github_token() -> str:
    tok = os.environ.get("GITHUB_TOKEN") or os.environ.get("GH_TOKEN")
    if tok:
        return tok
    try:
        import subprocess

        out = subprocess.run(["gh", "auth", "token"], capture_output=True, text=True, timeout=10)
        if out.returncode == 0 and out.stdout.strip():
            return out.stdout.strip()
    except (OSError, subprocess.SubprocessError):
        pass
    raise StateError("Need a GitHub token to download state: set GITHUB_TOKEN, or log in with `gh auth login`.")


def _api(url: str, token: str) -> dict:
    req = urllib.request.Request(
        url, headers={"Authorization": f"Bearer {token}", "Accept": "application/vnd.github+json", "User-Agent": "inboxish"}
    )
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.loads(r.read().decode())


def pull_state(repo: str, dst: str | Path, key: str | None = None, token: str | None = None) -> dict:
    """Download the newest `inboxish-state` artifact of `owner/repo`, decrypt
    it into `dst`. Returns the artifact's metadata."""
    token = token or _github_token()
    listing = _api(f"https://api.github.com/repos/{repo}/actions/artifacts?name={ARTIFACT_NAME}&per_page=20", token)
    arts = [a for a in listing.get("artifacts", []) if not a.get("expired")]
    if not arts:
        raise StateError(f"No unexpired '{ARTIFACT_NAME}' artifact found in {repo}. Has the workflow run yet?")
    art = max(arts, key=lambda a: a["created_at"])

    # The download endpoint 302s to blob storage, which rejects our GitHub auth header.
    opener = urllib.request.build_opener(_NoRedirect)
    req = urllib.request.Request(
        art["archive_download_url"],
        headers={"Authorization": f"Bearer {token}", "Accept": "application/vnd.github+json", "User-Agent": "inboxish"},
    )
    try:
        opener.open(req, timeout=30)
        raise StateError("Unexpected response downloading the artifact (no redirect).")
    except urllib.error.HTTPError as e:
        if e.code not in (301, 302, 303, 307, 308):
            raise StateError(f"Artifact download failed: HTTP {e.code}") from e
        location = e.headers["Location"]
    with urllib.request.urlopen(urllib.request.Request(location, headers={"User-Agent": "inboxish"}), timeout=60) as r:
        blob = r.read()
    with zipfile.ZipFile(io.BytesIO(blob)) as z:
        enc = z.read(ENCRYPTED_NAME)
    tmp = Path(str(dst) + ".enc.tmp")
    tmp.parent.mkdir(parents=True, exist_ok=True)  # first pull on a new machine
    tmp.write_bytes(enc)
    try:
        decrypt_file(tmp, dst, key)
    finally:
        tmp.unlink(missing_ok=True)
    return {"id": art["id"], "created_at": art["created_at"], "size": art["size_in_bytes"]}
