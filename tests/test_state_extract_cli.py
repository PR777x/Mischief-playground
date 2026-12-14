import io
import json
import zipfile

import pytest
import yaml
from conftest import make_email

from inboxish import state as st
from inboxish.cli import main
from inboxish.extract import extract_package

# ------------------------------------------------------------------- state


def test_encrypt_decrypt_roundtrip(tmp_path, monkeypatch):
    key = st.generate_key()
    monkeypatch.setenv(st.KEY_ENV, key)
    src = tmp_path / "a.db"
    src.write_bytes(b"secret sqlite bytes")
    st.encrypt_file(src, tmp_path / "a.enc")
    assert b"secret" not in (tmp_path / "a.enc").read_bytes()
    st.decrypt_file(tmp_path / "a.enc", tmp_path / "b.db")
    assert (tmp_path / "b.db").read_bytes() == b"secret sqlite bytes"


def test_wrong_or_missing_key(tmp_path, monkeypatch):
    src = tmp_path / "a.db"
    src.write_bytes(b"x")
    st.encrypt_file(src, tmp_path / "a.enc", key=st.generate_key())
    with pytest.raises(st.StateError, match="wrong key"):
        st.decrypt_file(tmp_path / "a.enc", tmp_path / "b.db", key=st.generate_key())
    monkeypatch.delenv(st.KEY_ENV, raising=False)
    with pytest.raises(st.StateError, match="No encryption key"):
        st.encrypt_file(src, tmp_path / "c.enc")
    with pytest.raises(st.StateError, match="not a valid key"):
        st.encrypt_file(src, tmp_path / "c.enc", key="nope")


def test_pull_state(tmp_path, monkeypatch):
    import urllib.error
    import urllib.request

    key = st.generate_key()
    plain = tmp_path / "p.db"
    plain.write_bytes(b"db")
    enc = tmp_path / "p.enc"
    st.encrypt_file(plain, enc, key)
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w") as z:
        z.writestr(st.ENCRYPTED_NAME, enc.read_bytes())

    monkeypatch.setattr(st, "_api", lambda url, token: {"artifacts": [
        {"id": 1, "created_at": "2026-12-13T00:00:00Z", "size_in_bytes": 9, "expired": False, "archive_download_url": "https://api/old"},
        {"id": 2, "created_at": "2026-12-14T00:00:00Z", "size_in_bytes": 9, "expired": False, "archive_download_url": "https://api/new"},
    ]})

    class Opener:
        def open(self, req, timeout=0):
            assert req.full_url == "https://api/new"
            raise urllib.error.HTTPError(req.full_url, 302, "Found", {"Location": "https://blob/zip"}, None)

    monkeypatch.setattr(urllib.request, "build_opener", lambda *a: Opener())

    class Resp(io.BytesIO):
        def __enter__(self):
            return self

        def __exit__(self, *a):
            return False

    def urlopen(req, timeout=0):
        assert req.full_url == "https://blob/zip" and "Authorization" not in req.headers
        return Resp(buf.getvalue())

    monkeypatch.setattr(urllib.request, "urlopen", urlopen)
    out = tmp_path / "out.db"
    meta = st.pull_state("o/r", out, key=key, token="t")
    assert meta["id"] == 2 and out.read_bytes() == b"db"


# ----------------------------------------------------------------- extract


@pytest.mark.parametrize("subject,body,carrier,tracking,status", [
    ("Your order has shipped", "Tracking 1Z999AA10123456784", "UPS", "1Z999AA10123456784", "shipped"),
    ("Out for delivery", "USPS 9400111899223817264512 arriving today", "USPS", "9400111899223817264512", "out for delivery"),
    ("Delivered: your package", "Your package was delivered at the front door.", "", "", "delivered"),
    ("FedEx shipment update", "FedEx tracking 123456789012 in transit", "FedEx", "123456789012", "shipped"),
])
def test_extract_package(subject, body, carrier, tracking, status):
    p = extract_package(make_email(subject=subject, body=body))
    assert p is not None and p.carrier == carrier and p.tracking_number == tracking and p.status == status


def test_extract_package_ignores_normal_mail_and_bare_numbers():
    assert extract_package(make_email(subject="Lunch?", body="call me at 123456789012")) is None
    p = extract_package(make_email(subject="Package update", body="ref 123456789012 shipped"))
    assert p is not None and p.tracking_number == ""  # 12 digits without "fedex" isn't trusted


# --------------------------------------------------------------------- cli


def test_cli_demo_writes_reports(tmp_path, capsys):
    assert main(["demo", "--no-serve", "--out", str(tmp_path)]) == 0
    assert (tmp_path / "brief.html").exists() and (tmp_path / "digest.html").exists()
    assert "Demo inbox triaged" in capsys.readouterr().out


def test_cli_rules_and_stats(tmp_path, capsys):
    db = str(tmp_path / "s.db")
    assert main(["rules", "add", "@vendor.example", "junk", "--state", db]) == 0
    assert main(["rules", "add", "Boss@Corp.example", "needs-me", "--state", db]) == 0
    assert main(["rules", "list", "--state", db]) == 0
    out = capsys.readouterr().out
    assert "domain:vendor.example" in out and "sender:boss@corp.example" in out
    assert main(["rules", "export", "--state", db]) == 0
    exported = yaml.safe_load(capsys.readouterr().out)
    assert {"name": "learned vendor.example", "from": "*@vendor.example", "category": "junk"} in exported["rules"]
    assert main(["rules", "remove", "domain:vendor.example", "--state", db]) == 0
    assert main(["stats", "--state", db]) == 0


def test_cli_init_and_keygen(tmp_path, capsys):
    cfg = tmp_path / "config.yaml"
    assert main(["init", str(cfg)]) == 0
    from inboxish.config import load_config

    c = load_config(cfg)
    assert c.timezone == "America/New_York" and c.triage.archive["junk"] is False
    assert main(["init", str(cfg)]) == 1  # refuses to overwrite
    assert main(["state", "keygen"]) == 0
    key = capsys.readouterr().out.strip().splitlines()[-1]
    assert len(key) == 44


def test_config_from_env(monkeypatch):
    from inboxish.config import load_config

    monkeypatch.setenv("INBOXISH_CONFIG", json.dumps({"timezone": "Europe/Paris", "vip_senders": ["*@x.example"]}))
    c = load_config()
    assert c.timezone == "Europe/Paris" and c.is_vip("a@x.example")


def test_cli_run_end_to_end_like_the_workflow(tmp_path, monkeypatch):
    """decrypt -> run -> encrypt, exactly like .github/workflows/inboxish.yml, with fake Gmail."""
    from datetime import datetime, timezone

    from inboxish import cli
    from inboxish.demo import build_demo_mailbox, demo_calendar
    from inboxish.llm import FakeLLM

    now = datetime.now(timezone.utc)
    mail = build_demo_mailbox(now)
    cal = demo_calendar(now)
    monkeypatch.setattr(cli, "_providers", lambda args, config: (mail, cal))
    monkeypatch.setattr(cli, "_llm", lambda config, disabled: None if disabled else FakeLLM(config))
    monkeypatch.setenv("INBOXISH_CONFIG", "timezone: UTC\nbrief: {time: '00:00'}\ntriage: {lookback_days: 15, max_per_run: 500}\n")
    monkeypatch.setenv(st.KEY_ENV, st.generate_key())
    db, enc = tmp_path / "inboxish.db", tmp_path / "inboxish.db.enc"

    assert main(["run", "--state", str(db)]) == 0
    assert len(mail.sent) == 1 and mail.sent[0].subject.startswith("Your inbox brief")  # brief due (time 00:00)
    st.encrypt_file(db, enc)
    db.unlink()

    # Next scheduled run: restore, nothing new, no second brief
    st.decrypt_file(enc, db)
    before = len(mail.modifications)
    assert main(["run", "--state", str(db)]) == 0
    assert len(mail.sent) == 1
    assert len(mail.modifications) == before

    # Dry run with --force-brief sends nothing
    assert main(["run", "--state", str(db), "--dry-run", "--force-brief"]) == 0
    assert len(mail.sent) == 1
