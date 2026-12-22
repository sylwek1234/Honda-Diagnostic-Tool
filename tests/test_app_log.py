"""Diagnostic logger tests (AppLogger + SessionLog port).

SPDX-License-Identifier: GPL-3.0-or-later
"""

import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

from honda_vfr800f_diagnostic import i18n
from honda_vfr800f_diagnostic.core.app_log import (
    DiagLogger,
    filter_by_range,
    session_comm_file_name,
)


def test_log_writes_disk_and_buffer(tmp_path):
    logger = DiagLogger(tmp_path / "logs")
    logger.log("CONN", "hello world")
    logger.log("second")
    lines = logger.log_file.read_text(encoding="utf-8").splitlines()
    assert any("[CONN] hello world" in line for line in lines)
    assert any("[APP] second" in line for line in lines)
    recent = logger.get_recent_log()
    assert "hello world" in recent and "second" in recent
    assert logger.get_disk_log().strip() == recent.strip()
    # format: [YYYY-MM-DD HH:MM:SS.mmm] [TAG] message
    line = [x for x in lines if "hello world" in x][0]
    assert line.startswith("[") and line[24:27] == "] ["
    assert "[" and line.endswith("[CONN] hello world")


def test_pending_session_binds_to_session_id(tmp_path):
    logger = DiagLogger(tmp_path / "logs")
    logger.start_pending_session()
    logger.log("CONN", "connecting...")
    logger.bind_session(42)
    logger.log("CONN", "session running")
    path = logger.session_log_file(42)
    assert path is not None and path.name == session_comm_file_name(42)
    text = logger.get_session_log(42)
    assert "connecting..." in text and "session running" in text
    logger.end_session()
    logger.log("APP", "after session")
    text2 = logger.get_session_log(42)
    assert "after session" not in text2
    # clear truncates to an empty marker (not deleted)
    logger.clear_session_log(42)
    assert path.exists() and logger.get_session_log(42) is None


def test_discard_pending_session_drops_buffer(tmp_path):
    logger = DiagLogger(tmp_path / "logs")
    logger.start_pending_session()
    logger.log("CONN", "failed attempt")
    pending = logger.pending_file
    assert pending.exists()
    logger.discard_pending_session()
    assert not pending.exists()
    logger.bind_session(5)
    assert logger.get_session_log(5) is None


def test_upload_header_and_clear(tmp_path):
    logger = DiagLogger(tmp_path / "logs", install_id="ID-123", version="9.9.9")
    logger.log("CONN", "line one")
    text = logger.get_upload_text()
    assert "=== Honda Diagnostic Tool — log diagnostyki ===" in text or "log diagnostyczny" in text
    assert "APP-ID: ID-123" in text
    assert "Wersja: 9.9.9" in text
    assert "line one" in text
    logger.clear()
    assert logger.get_recent_log() in ("(brak wpisów w logu)", "(no log entries)")
    assert not logger.log_file.exists()


def _serve(status: int, received: list):
    class Handler(BaseHTTPRequestHandler):
        def do_POST(self):  # noqa: N802
            length = int(self.headers.get("Content-Length", "0"))
            received.append(self.rfile.read(length).decode("utf-8"))
            self.send_response(status)
            self.end_headers()
            self.wfile.write(b'{"status":"ok"}')

        def log_message(self, *args):
            pass

    server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    return server, f"http://127.0.0.1:{server.server_address[1]}/upload_log.php"


def test_upload_posts_log_with_header(tmp_path):
    i18n.set_language("pl")
    received: list = []
    server, url = _serve(200, received)
    try:
        logger = DiagLogger(tmp_path / "logs", install_id="UUID-X", version="1.2.3")
        logger.log("CONN", "upload me")
        status = logger.upload_to_server(url=url)
        assert "Wysłano" in status
        assert received and "APP-ID: UUID-X" in received[0] and "upload me" in received[0]
    finally:
        server.shutdown()
        server.server_close()


def test_upload_reports_http_error(tmp_path):
    i18n.set_language("pl")
    received: list = []
    server, url = _serve(500, received)
    try:
        logger = DiagLogger(tmp_path / "logs")
        logger.init(tmp_path / "logs")
        status = logger.upload_to_server(url=url)
        assert "500" in status
    finally:
        server.shutdown()
        server.server_close()


def test_logger_init_removes_stale_pending(tmp_path):
    folder = tmp_path / "logs"
    folder.mkdir()
    (folder / "session_pending.comm.log").write_text("stale", encoding="utf-8")
    logger = DiagLogger(folder)
    assert not (folder / "session_pending.comm.log").exists()
    assert logger.log_file.exists()


def test_filter_by_range_old_session_fallback():
    text = "\n".join([
        "[2026-12-22 10:00:00.000] [APP] before session",
        "[2026-12-22 10:00:05.000] [CONN] first line",
        "continuation without timestamp",
        "[2026-12-22 10:00:09.999] [CONN] last line",
        "[2026-12-22 10:00:10.000] [APP] after session",
    ])
    out = filter_by_range(text, "2026-12-22 10:00:05", "2026-12-22 10:00:09")
    assert "first line" in out and "last line" in out
    assert "before session" not in out and "after session" not in out
    assert "continuation" not in out
    # ended=None means the session is still ongoing
    ongoing = filter_by_range(text, "2026-12-22 10:00:05", None)
    assert "last line" in ongoing and "after session" in ongoing
    assert "before session" not in ongoing
    # malformed bounds -> empty result
    assert filter_by_range(text, "", None) == ""
    assert filter_by_range(text, "2026-12-22 10:00:05", "garbage") == ""
