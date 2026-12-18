"""Self-update tests: version math, manifest parsing, download + SHA-256.

All tests use local file:// URLs - no network access needed.

SPDX-License-Identifier: GPL-3.0-or-later
"""

import hashlib
import json

import pytest

from honda_vfr800f_diagnostic.core import updater


def _make_release(tmp_path, payload=b"new-exe-bytes", version="1.2.3", **overrides):
    exe = tmp_path / "HondaDiagnosticTool.exe"
    exe.write_bytes(payload)
    data = {
        "app": "Honda Diagnostic Tool",
        "version": version,
        "file": "HondaDiagnosticTool.exe",
        "sha256": hashlib.sha256(payload).hexdigest(),
        "size": len(payload),
        "date": "2026-12-18T15:00:00Z",
        "notes_pl": "Nowa wersja testowa",
        "notes_en": "Test release",
    }
    data.update(overrides)
    manifest = tmp_path / "manifest.json"
    manifest.write_text(json.dumps(data), encoding="utf-8")
    return manifest, exe


# -- version math -----------------------------------------------------------
def test_parse_version_tolerates_prefixes_and_suffixes():
    assert updater.parse_version("0.9.35") == (0, 9, 35)
    assert updater.parse_version("v1.2.3-beta") == (1, 2, 3)
    assert updater.parse_version("") == (0,)
    assert updater.parse_version(None) == (0,)


def test_is_newer():
    assert updater.is_newer("0.9.35", "0.9.34")
    assert updater.is_newer("1.0", "0.9.99")
    assert updater.is_newer("0.9.34.1", "0.9.34")
    assert not updater.is_newer("0.9.34", "0.9.34")
    assert not updater.is_newer("0.9.33", "0.9.34")
    assert not updater.is_newer("garbage", "0.9.34")


def test_manifest_url_env_wins(monkeypatch):
    monkeypatch.setenv("HVFR_UPDATE_URL", "http://example.test/m.json")
    assert updater.manifest_url() == "http://example.test/m.json"


# -- settings ---------------------------------------------------------------
def test_settings_roundtrip(tmp_path, monkeypatch):
    monkeypatch.setenv("LOCALAPPDATA", str(tmp_path))
    assert updater.get_auto_update() is True
    assert updater.get_skipped_version() == ""
    updater.set_auto_update(False)
    updater.set_skipped_version("0.9.36")
    assert updater.get_auto_update() is False
    assert updater.get_skipped_version() == "0.9.36"


# -- check + download -------------------------------------------------------
def test_check_finds_newer_and_same_is_none(tmp_path):
    manifest, _ = _make_release(tmp_path)
    info = updater.check_for_update(current="0.9.0", url=manifest.as_uri())
    assert info is not None
    assert info.version == "1.2.3"
    assert info.notes("pl") == "Nowa wersja testowa"
    assert info.notes("en") == "Test release"
    assert info.file == "HondaDiagnosticTool.exe"
    # relative manifest URL resolves next to manifest.json
    assert info.url.startswith("file:///") and info.url.endswith("/HondaDiagnosticTool.exe")
    assert updater.check_for_update(current="1.2.3", url=manifest.as_uri()) is None


def test_download_verifies_sha_and_reports_progress(tmp_path):
    payload = b"X" * 300_000
    manifest, exe = _make_release(tmp_path, payload=payload)
    info = updater.check_for_update(current="0.0.1", url=manifest.as_uri())
    seen = []
    out = updater.download(info, dest_dir=tmp_path / "dl",
                           progress=lambda done, total: seen.append((done, total)))
    assert out.read_bytes() == payload
    assert out.name == "HondaDiagnosticTool-1.2.3.exe"
    assert seen and seen[-1][0] == len(payload)
    assert not list((tmp_path / "dl").glob("*.part"))


def test_download_sha_mismatch_raises_and_cleans_up(tmp_path):
    manifest, _ = _make_release(tmp_path, sha256="0" * 64)
    info = updater.check_for_update(current="0.0.1", url=manifest.as_uri())
    with pytest.raises(updater.UpdateError, match="sha256"):
        updater.download(info, dest_dir=tmp_path / "dl")
    assert list((tmp_path / "dl").glob("*")) == []


def test_download_size_mismatch_raises(tmp_path):
    manifest, _ = _make_release(tmp_path, size=999_999)
    info = updater.check_for_update(current="0.0.1", url=manifest.as_uri())
    with pytest.raises(updater.UpdateError, match="size"):
        updater.download(info, dest_dir=tmp_path / "dl")
    assert list((tmp_path / "dl").glob("*")) == []


def test_download_cancel_cleans_up(tmp_path):
    payload = b"Y" * 600_000
    manifest, _ = _make_release(tmp_path, payload=payload)
    info = updater.check_for_update(current="0.0.1", url=manifest.as_uri())
    with pytest.raises(updater.UpdateCancelled):
        updater.download(info, dest_dir=tmp_path / "dl", progress=lambda done, total: False)
    assert list((tmp_path / "dl").glob("*")) == []


def test_manifest_requires_valid_sha(tmp_path):
    manifest, _ = _make_release(tmp_path, sha256="not-a-hash")
    with pytest.raises(updater.UpdateError, match="sha256"):
        updater.check_for_update(current="0.0.1", url=manifest.as_uri())


def test_install_requires_frozen_exe(tmp_path):
    with pytest.raises(updater.UpdateError, match="frozen"):
        updater.install_and_restart(tmp_path / "new.exe")


def test_apply_script_content(tmp_path):
    new_exe = tmp_path / "HondaDiagnosticTool-1.2.3.exe"
    target = tmp_path / "HondaDiagnosticTool.exe"
    new_exe.write_bytes(b"new")
    target.write_bytes(b"old")
    bat = updater._apply_script(new_exe, target, 4321)
    text = bat.read_text(encoding="utf-8")
    assert 'tasklist /FI "PID eq 4321"' in text
    assert f'copy /y "{new_exe}" "{target}"' in text
    assert f'start "" "{target}"' in text
    assert 'del "%~f0"' in text
