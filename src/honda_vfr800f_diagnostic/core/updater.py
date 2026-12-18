"""Self-update from the project's static server.

The server publishes a tiny ``manifest.json`` next to the EXE::

    {
      "app": "Honda Diagnostic Tool",
      "version": "0.9.35",
      "file": "HondaDiagnosticTool.exe",
      "sha256": "....",
      "size": 87123456,
      "date": "2026-12-18T14:30:00Z",
      "notes_pl": "Co nowego...",
      "notes_en": "What's new..."
    }

The app checks the manifest on start (frozen EXE only), downloads the new
EXE to ``%LOCALAPPDATA%\\HVFR\\update``, verifies SHA-256, then swaps the
file after the current process exits and restarts the app.

The URL can be overridden with the ``HVFR_UPDATE_URL`` environment variable
or the ``update_url`` key in ``%LOCALAPPDATA%\\HVFR\\config.json``.

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

import hashlib
import json
import os
import re
import subprocess
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Callable, Optional
from urllib.parse import urljoin
from urllib.request import Request, urlopen

from .. import __version__, i18n

# Default location of the update manifest (nginx on the static-IP server).
DEFAULT_MANIFEST_URL = "http://88.156.223.110/manifest.json"
DEFAULT_EXE_NAME = "HondaDiagnosticTool.exe"
CHUNK = 256 * 1024
USER_AGENT = f"HondaDiagnosticTool/{__version__}"


class UpdateError(Exception):
    """Any problem while checking, downloading or installing an update."""


class UpdateCancelled(UpdateError):
    """The user cancelled the download."""


@dataclass
class UpdateInfo:
    version: str
    url: str
    sha256: str
    size: int = 0
    file: str = DEFAULT_EXE_NAME
    date: str = ""
    notes_pl: str = ""
    notes_en: str = ""

    def notes(self, lang: str = "") -> str:
        lang = lang or i18n.get_language()
        return self.notes_pl if lang == "pl" else self.notes_en


# -- config -----------------------------------------------------------------
def _config_path() -> Path:
    return i18n.config_path()


def _load_config() -> dict:
    path = _config_path()
    if not path.exists():
        return {}
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
        return data if isinstance(data, dict) else {}
    except (OSError, ValueError):
        return {}


def _save_config(data: dict) -> None:
    path = _config_path()
    try:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(json.dumps(data, indent=1), encoding="utf-8")
    except OSError:
        pass  # read-only install must not crash the app


def get_setting(key: str, default=None):
    return _load_config().get(key, default)


def set_setting(key: str, value) -> None:
    data = _load_config()
    data[key] = value
    _save_config(data)


def manifest_url() -> str:
    """Manifest URL: env override, then config, then the built-in default."""
    env = os.environ.get("HVFR_UPDATE_URL", "").strip()
    if env:
        return env
    cfg = str(get_setting("update_url", "") or "").strip()
    return cfg or DEFAULT_MANIFEST_URL


def get_auto_update() -> bool:
    return bool(get_setting("auto_update", True))


def set_auto_update(enabled: bool) -> None:
    set_setting("auto_update", bool(enabled))


def get_skipped_version() -> str:
    return str(get_setting("skipped_version", "") or "")


def set_skipped_version(version: str) -> None:
    set_setting("skipped_version", version or "")


# -- version ----------------------------------------------------------------
def parse_version(text: str) -> tuple:
    """``"v0.9.35-beta"`` -> ``(0, 9, 35)`` (digits only, safe for junk)."""
    parts = re.findall(r"\d+", str(text or ""))
    if not parts:
        return (0,)
    return tuple(int(p) for p in parts[:4])


def is_newer(remote: str, local: str) -> bool:
    a, b = parse_version(remote), parse_version(local)
    width = max(len(a), len(b))
    return a + (0,) * (width - len(a)) > b + (0,) * (width - len(b))


def is_frozen() -> bool:
    """True inside the PyInstaller EXE (self-replacement only makes sense there)."""
    return bool(getattr(sys, "frozen", False))


def update_dir() -> Path:
    base = os.environ.get("LOCALAPPDATA") or os.path.expanduser("~")
    return Path(base) / "HVFR" / "update"


# -- checking ---------------------------------------------------------------
def fetch_manifest(url: Optional[str] = None, timeout: float = 8.0) -> dict:
    url = url or manifest_url()
    req = Request(url, headers={"User-Agent": USER_AGENT, "Cache-Control": "no-cache"})
    try:
        with urlopen(req, timeout=timeout) as resp:  # noqa: S310 (trusted project server)
            raw = resp.read(1024 * 1024)
    except Exception as exc:  # URLError, HTTPError, socket.timeout, OSError...
        raise UpdateError(str(exc)) from exc
    try:
        data = json.loads(raw.decode("utf-8"))
    except (UnicodeDecodeError, ValueError) as exc:
        raise UpdateError("manifest: invalid JSON") from exc
    if not isinstance(data, dict):
        raise UpdateError("manifest: not an object")
    return data


def _info_from_manifest(data: dict, base_url: str) -> UpdateInfo:
    version = str(data.get("version", "")).strip()
    sha = str(data.get("sha256", "")).strip().lower()
    if not version:
        raise UpdateError("manifest: missing version")
    if not re.fullmatch(r"[0-9a-f]{64}", sha):
        raise UpdateError("manifest: missing/invalid sha256")
    file_name = str(data.get("file") or DEFAULT_EXE_NAME)
    url = str(data.get("url") or "").strip() or urljoin(base_url, file_name)
    try:
        size = int(data.get("size") or 0)
    except (TypeError, ValueError):
        size = 0
    return UpdateInfo(
        version=version,
        url=url,
        sha256=sha,
        size=size,
        file=os.path.basename(file_name) or DEFAULT_EXE_NAME,
        date=str(data.get("date", "") or ""),
        notes_pl=str(data.get("notes_pl") or data.get("notes") or ""),
        notes_en=str(data.get("notes_en") or data.get("notes") or ""),
    )


def check_for_update(
    current: str = __version__,
    url: Optional[str] = None,
    timeout: float = 8.0,
) -> Optional[UpdateInfo]:
    """Return an UpdateInfo when the server has a newer version, else None."""
    url = url or manifest_url()
    info = _info_from_manifest(fetch_manifest(url, timeout=timeout), url)
    return info if is_newer(info.version, current) else None


# -- downloading ------------------------------------------------------------
def download(
    info: UpdateInfo,
    dest_dir: Optional[Path] = None,
    progress: Optional[Callable[[int, int], Optional[bool]]] = None,
    timeout: float = 60.0,
) -> Path:
    """Download + verify the new EXE. Returns the local path.

    ``progress(done, total)`` may return ``False`` to cancel the download.
    """
    folder = Path(dest_dir) if dest_dir else update_dir()
    folder.mkdir(parents=True, exist_ok=True)
    safe = re.sub(r"[^A-Za-z0-9._-]", "_", info.file) or DEFAULT_EXE_NAME
    stem, suffix = os.path.splitext(safe)
    suffix = suffix or ".exe"
    final = folder / f"{stem}-{info.version}{suffix}"
    part = final.with_name(final.name + ".part")

    digest = hashlib.sha256()
    done = 0
    req = Request(info.url, headers={"User-Agent": USER_AGENT})
    try:
        with urlopen(req, timeout=timeout) as resp, open(part, "wb") as fh:  # noqa: S310
            total = int(resp.headers.get("Content-Length") or info.size or 0)
            while True:
                chunk = resp.read(CHUNK)
                if not chunk:
                    break
                fh.write(chunk)
                digest.update(chunk)
                done += len(chunk)
                if progress is not None and progress(done, total) is False:
                    raise UpdateCancelled("cancelled")
    except UpdateCancelled:
        _silent_unlink(part)
        raise
    except Exception as exc:
        _silent_unlink(part)
        if isinstance(exc, UpdateError):
            raise
        raise UpdateError(str(exc)) from exc

    if info.size and done != info.size:
        _silent_unlink(part)
        raise UpdateError(f"size mismatch: got {done}, expected {info.size}")
    actual = digest.hexdigest()
    if actual != info.sha256:
        _silent_unlink(part)
        raise UpdateError(f"sha256 mismatch: got {actual}")

    try:
        part.replace(final)
    except OSError as exc:
        _silent_unlink(part)
        raise UpdateError(str(exc)) from exc
    return final


def _silent_unlink(path: Path) -> None:
    try:
        path.unlink()
    except OSError:
        pass


# -- installing -------------------------------------------------------------
def _apply_script(new_exe: Path, target: Path, pid: int) -> Path:
    """Write the .bat that waits for this process, swaps the EXE and restarts."""
    bat = new_exe.with_name("apply_update.bat")
    text = (
        "@echo off\r\n"
        "setlocal\r\n"
        ":wait\r\n"
        f'tasklist /FI "PID eq {pid}" 2>nul | find "{pid}" >nul\r\n'
        "if not errorlevel 1 (\r\n"
        "  ping -n 2 127.0.0.1 >nul\r\n"
        "  goto wait\r\n"
        ")\r\n"
        f'if exist "{target}" copy /y "{target}" "{target}.bak" >nul\r\n'
        f'copy /y "{new_exe}" "{target}" >nul\r\n'
        f'start "" "{target}"\r\n'
        'del "%~f0"\r\n'
    )
    with open(bat, "w", encoding="utf-8", newline="") as fh:
        fh.write(text)
    return bat


def install_and_restart(new_exe: Path, target: Optional[Path] = None, pid: Optional[int] = None) -> Path:
    """Swap the running EXE with ``new_exe`` and restart it.

    Returns the helper .bat path. Raises UpdateError outside a frozen build.
    The caller must quit the application right after this call.
    """
    if not is_frozen():
        raise UpdateError("not a frozen EXE")
    target = Path(target or sys.executable).resolve()
    new_exe = Path(new_exe).resolve()
    if not new_exe.is_file():
        raise UpdateError(f"missing update file: {new_exe}")
    if not target.is_file():
        raise UpdateError(f"missing target EXE: {target}")
    bat = _apply_script(new_exe, target, int(pid or os.getpid()))
    flags = getattr(subprocess, "CREATE_NO_WINDOW", 0) if os.name == "nt" else 0
    try:
        subprocess.Popen(  # noqa: S603 - fixed cmd.exe + generated script
            ["cmd.exe", "/c", str(bat)],
            close_fds=True,
            creationflags=flags,
            stdin=subprocess.DEVNULL,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
    except OSError as exc:
        raise UpdateError(str(exc)) from exc
    return bat
