"""Diagnostic event logger (port of Android ``session/AppLogger.kt`` +
``SessionLog.kt``).

Lines have the Android format::

    [2026-12-22 10:15:03.123] [CONN] Rozpoczynam połączenie...

and are written to:

* ``<dir>/app_debug.log``          -- global diagnostic log (kept between runs)
* ``<dir>/session_<id>.comm.log``  -- communication log of one session
* ``<dir>/session_pending.comm.log`` -- buffer of an ongoing connection attempt
  (renamed to ``session_<id>.comm.log`` once the session id is known)

"Send to server" POSTs the tail of the global log (up to 1 MB, with an APP-ID
header) to ``upload_log.php`` on the project server.
"""

from __future__ import annotations

import os
import threading
import time
from collections import deque
from pathlib import Path
from urllib.request import Request, urlopen

from .. import __version__
from ..i18n import tr

UPLOAD_URL = "http://88.156.223.110/upload_log.php"
MAX_MEMORY_LINES = 2000
MAX_UPLOAD_BYTES = 1024 * 1024
PENDING_NAME = "session_pending.comm.log"


def session_comm_file_name(session_id: int) -> str:
    return f"session_{int(session_id)}.comm.log"


def upload_url() -> str:
    """Upload endpoint (``HVFR_UPLOAD_URL`` overrides the built-in default)."""
    return os.environ.get("HVFR_UPLOAD_URL", "").strip() or UPLOAD_URL


class DiagLogger:
    """Thread-safe diagnostic logger with per-session communication logs."""

    def __init__(self, log_dir=None, install_id: str = "UNKNOWN",
                 version: str = __version__, url: str | None = None):
        self._lock = threading.RLock()
        self.buffer: deque[str] = deque(maxlen=MAX_MEMORY_LINES)
        self.log_dir: Path | None = None
        self.log_file: Path | None = None
        self.pending_file: Path | None = None
        self.pending_active = False
        self.session_file: Path | None = None
        self.install_id = install_id or "UNKNOWN"
        self.version = version
        self._url = url
        if log_dir is not None:
            self.init(log_dir)

    # -- lifecycle ---------------------------------------------------------
    def init(self, log_dir) -> None:
        """Point the logger at ``log_dir`` (created when missing)."""
        with self._lock:
            folder = Path(log_dir)
            try:
                folder.mkdir(parents=True, exist_ok=True)
            except OSError:
                pass
            self.log_dir = folder
            self.log_file = folder / "app_debug.log"
            try:
                (folder / PENDING_NAME).unlink()
            except OSError:
                pass
            self.pending_file = None
            self.pending_active = False
            self.session_file = None
            self.log("APP", f"AppLogger initialized in {self.log_file}")

    def set_context(self, install_id: str | None = None, version: str | None = None,
                    url: str | None = None) -> None:
        with self._lock:
            if install_id:
                self.install_id = install_id
            if version:
                self.version = version
            if url is not None:
                self._url = url

    # -- per-session communication log -------------------------------------
    def start_pending_session(self) -> None:
        with self._lock:
            if self.log_dir is None:
                return
            pending = self.log_dir / PENDING_NAME
            try:
                pending.unlink()
            except OSError:
                pass
            self.pending_file = pending
            self.pending_active = True
            self.session_file = None

    def bind_session(self, session_id: int) -> None:
        """Rename the pending connection buffer to ``session_<id>.comm.log``."""
        with self._lock:
            if self.log_dir is None:
                return
            target = self.log_dir / session_comm_file_name(session_id)
            pending = self.pending_file
            if self.pending_active and pending is not None and pending.is_file() and pending.stat().st_size > 0:
                try:
                    if target.exists():
                        target.unlink()
                    pending.replace(target)
                except OSError:
                    try:
                        target.write_bytes(pending.read_bytes())
                        pending.unlink()
                    except OSError:
                        pass
            elif self.pending_active and pending is not None:
                try:
                    pending.unlink()
                except OSError:
                    pass
            self.pending_active = False
            self.pending_file = None
            self.session_file = target

    def end_session(self) -> None:
        with self._lock:
            self.session_file = None

    def discard_pending_session(self) -> None:
        with self._lock:
            if self.pending_active and self.pending_file is not None:
                try:
                    self.pending_file.unlink()
                except OSError:
                    pass
            self.pending_active = False
            self.pending_file = None

    def session_log_file(self, session_id: int) -> Path | None:
        if self.log_dir is None:
            return None
        return self.log_dir / session_comm_file_name(session_id)

    def get_session_log(self, session_id: int) -> str | None:
        with self._lock:
            path = self.session_log_file(session_id)
            if path is None:
                return None
            try:
                if path.is_file() and path.stat().st_size > 0:
                    return path.read_text(encoding="utf-8")
            except OSError:
                return None
            return None

    def clear_session_log(self, session_id: int) -> None:
        """Truncate the session comm log to empty (kept as a marker file)."""
        with self._lock:
            path = self.session_log_file(session_id)
            if path is None:
                return
            try:
                path.write_text("", encoding="utf-8")
            except OSError:
                pass

    # -- logging -----------------------------------------------------------
    def log(self, tag_or_message: str, message: str | None = None) -> None:
        tag = "APP" if message is None else tag_or_message
        msg = tag_or_message if message is None else message
        stamp = time.strftime("%Y-%m-%d %H:%M:%S") + f".{int(time.time() * 1000) % 1000:03d}"
        line = f"[{stamp}] [{tag}] {msg}"
        with self._lock:
            self.buffer.append(line)
            if self.log_file is not None:
                self._append(self.log_file, line)
            target = self.session_file
            if target is None and self.pending_active:
                target = self.pending_file
            if target is not None:
                self._append(target, line)

    @staticmethod
    def _append(path: Path, line: str) -> None:
        try:
            with open(path, "a", encoding="utf-8", newline="\n") as fh:
                fh.write(line + "\n")
        except OSError:
            pass

    def get_recent_log(self) -> str:
        with self._lock:
            if not self.buffer:
                return tr("applog.empty")
            return "\n".join(self.buffer)

    def get_disk_log(self, max_bytes: int = 4 * 1024 * 1024) -> str:
        with self._lock:
            path = self.log_file
            if path is not None and path.is_file() and path.stat().st_size > 0:
                try:
                    size = path.stat().st_size
                    with open(path, "rb") as fh:
                        start = max(0, size - int(max_bytes))
                        fh.seek(start)
                        raw = fh.read()
                    text = raw.decode("utf-8", errors="replace")
                    if start > 0 and "\n" in text:
                        text = text.split("\n", 1)[1]
                    return text
                except OSError:
                    pass
            return self.get_recent_log()

    # -- upload ------------------------------------------------------------
    def with_upload_header(self, tail: str) -> str:
        stamp = time.strftime("%Y-%m-%d %H:%M:%S")
        header = "\n".join((
            "=== Honda Diagnostic Tool — log diagnostyczny ===",
            tr("applog.hdr_appid", id=self.install_id),
            tr("applog.hdr_version", version=self.version),
            tr("applog.hdr_sent", ts=stamp),
            "=====================================================",
        ))
        return header + "\n" + tail

    def get_upload_text(self) -> str:
        with self._lock:
            tail = self.get_disk_log(MAX_UPLOAD_BYTES)
            if not tail.strip():
                tail = self.get_recent_log()
            return self.with_upload_header(tail)

    def upload_to_server(self, text_override: str | None = None,
                         url: str | None = None, timeout: float = 8.0) -> str:
        """POST the log to the server; returns a status message for the UI."""
        text = self.with_upload_header(text_override) if text_override is not None else self.get_upload_text()
        target = url or self._url or upload_url()
        try:
            req = Request(
                target,
                data=text.encode("utf-8"),
                headers={"Content-Type": "text/plain; charset=utf-8"},
                method="POST",
            )
            with urlopen(req, timeout=timeout) as resp:  # noqa: S310 - project server
                code = int(getattr(resp, "status", 200) or 200)
                body = resp.read(4096).decode("utf-8", errors="replace")
            if 200 <= code < 300:
                self.log("UPLOAD", f"Log wysłany na serwer ({code}): {body[:200]}")
                return tr("applog.upload_ok")
            err = tr("applog.upload_http_err", code=code)
            self.log("UPLOAD_ERR", err)
            return err
        except Exception as exc:  # URLError, OSError, timeout...
            err = tr("applog.upload_err", err=str(exc)[:80])
            self.log("UPLOAD_ERR", err)
            return err

    def clear(self) -> None:
        with self._lock:
            self.buffer.clear()
            if self.log_file is not None:
                try:
                    self.log_file.unlink()
                except OSError:
                    pass


# -- session log helpers (port of Android SessionLog.kt) ---------------------
_TS_LEN = 19  # yyyy-MM-dd HH:mm:ss


def _normalize_stamp(stamp: str | None) -> str | None:
    if not stamp or len(stamp) < _TS_LEN:
        return None
    s = stamp[:_TS_LEN]
    if len(s) != _TS_LEN:
        return None
    if s[4] != "-" or s[7] != "-" or s[10] != " " or s[13] != ":" or s[16] != ":":
        return None
    return s


def filter_by_range(log_text: str, started: str, ended: str | None) -> str:
    """Keep only log lines whose ``[yyyy-MM-dd HH:mm:ss.SSS]`` timestamp lies
    within started..ended (inclusive, second resolution; ``ended=None`` means
    still ongoing). Used for older sessions without a dedicated comm log."""
    lo = _normalize_stamp(started)
    if lo is None:
        return ""
    hi = _normalize_stamp(ended) if ended is not None else None
    if ended is not None and hi is None:
        return ""
    out: list[str] = []
    for line in (log_text or "").splitlines():
        if len(line) < _TS_LEN + 2 or line[0] != "[":
            continue
        ts = line[1:1 + _TS_LEN]
        if _normalize_stamp(ts) is None:
            continue
        if ts >= lo and (hi is None or ts <= hi):
            out.append(line)
    return "\n".join(out)


# Module-level instance used by the app and worker (tests may create their own).
app_log = DiagLogger()
