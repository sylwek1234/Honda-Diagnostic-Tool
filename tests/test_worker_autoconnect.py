"""Worker link-loss/autoconnect grace, checkpoint and full-log saving tests.

SPDX-License-Identifier: GPL-3.0-or-later
"""

import time

from honda_vfr800f_diagnostic import i18n
from honda_vfr800f_diagnostic.core.app_log import DiagLogger
from honda_vfr800f_diagnostic.core.storage import SessionStore
from honda_vfr800f_diagnostic.ui.worker import EcuWorker


class _FakeTransport:
    def open(self): pass
    def close(self): pass
    def write(self, data): pass
    def read(self, n, timeout): return b""
    def wake_pulse(self): pass


class _FakeEcu:
    """wake_and_init returns the queued answers (last one repeats)."""

    def __init__(self, answers):
        self.answers = list(answers)

    def wake_and_init(self, attempts=2):
        if len(self.answers) > 1:
            return self.answers.pop(0)
        return self.answers[0]


def _make_worker(tmp_path, **kwargs):
    db = tmp_path / "sessions.db"
    kwargs.setdefault("db_path", str(db))
    worker = EcuWorker(_FakeTransport(), record=True, label="COM3", auto_scan=False, **kwargs)
    worker.store = SessionStore(db)
    return worker, db


def _capture(worker):
    events = {"link": [], "state": [], "logs": [], "full": []}
    worker.linkUp.connect(lambda v: events["link"].append(v))
    worker.stateChanged.connect(lambda s: events["state"].append(s))
    worker.messageLogged.connect(lambda s: events["logs"].append(s))
    worker.fullLogSaved.connect(lambda p: events["full"].append(p))
    return events


def test_manual_mode_link_loss_returns_false():
    i18n.set_language("pl")
    worker = EcuWorker(_FakeTransport(), record=False, autoconnect=False)
    events = _capture(worker)
    assert worker._on_link_lost(_FakeEcu([True]), time.monotonic()) is False
    assert events["link"] == [False]
    assert "link-lost" in events["state"]
    assert events["logs"] == []


def test_autoconnect_recovers_within_grace_same_session(tmp_path):
    worker, _db = _make_worker(
        tmp_path, autoconnect=True, grace_seconds=5.0, reconnect_delay=0.01,
    )
    events = _capture(worker)
    worker._running = True
    started = time.monotonic()
    ok = worker._on_link_lost(_FakeEcu([False, False, True]), time.monotonic() - 1.0)
    worker._running = False
    assert ok is True
    assert time.monotonic() - started < 1.0
    assert events["link"] == [False, True]
    assert "link-lost" in events["state"] and events["state"][-1] == "connected"
    assert events["logs"]  # "reconnected" message
    worker.store.close()


def test_autoconnect_grace_expires_saves_session_and_full_log(tmp_path):
    i18n.set_language("pl")
    worker, db = _make_worker(
        tmp_path, autoconnect=True, grace_seconds=0.05, reconnect_delay=0.01,
        save_logs=True, app_log=DiagLogger(tmp_path / "logs"),
    )
    events = _capture(worker)
    sid = worker.store.start_session(label="COM3", ecm_id="AA")
    worker.session_id = sid
    worker.store.add_sample(sid, {"rpm": 1234, "ect_c": 50.0})
    worker.app_log.bind_session(sid)
    worker._running = True
    ok = worker._on_link_lost(_FakeEcu([False]), time.monotonic())
    worker._running = False
    assert ok is False
    assert events["link"] == [False]
    assert events["state"][-1] == "waiting"
    assert worker.session_id is None
    meta = worker.store.get_session(sid)
    assert meta is not None and meta["ended"] is not None
    assert events["full"], "full text log was not saved"
    text = (tmp_path / "logs" / f"session_{sid}.log").read_text(encoding="utf-8")
    assert "1234" in text and "PRÓBKI (1):" in text
    # session ended -> comm log capture stopped
    worker.app_log.log("APP", "after")
    assert "after" not in (worker.app_log.get_session_log(sid) or "")
    worker.store.close()


def test_stop_recording_without_logs_leaves_no_full_log(tmp_path):
    worker, _db = _make_worker(tmp_path, save_logs=False)
    events = _capture(worker)
    sid = worker.store.start_session(label="X")
    worker.session_id = sid
    worker._stop_recording()
    assert events["full"] == []
    assert not (tmp_path / "logs" / f"session_{sid}.log").exists()
    assert worker.store.get_session(sid)["ended"] is not None
    worker.store.close()


def test_worker_logs_connection_start(tmp_path):
    logger = DiagLogger(tmp_path / "logs", install_id="ID", version="1.0")
    worker = EcuWorker(_FakeTransport(), record=False, app_log=logger)
    logger.start_pending_session()
    # binding is done after the session id is known
    worker._start_pending_log()
    assert logger.pending_active is True
    worker.store = None
    worker._stop_recording()
    assert logger.session_file is None
