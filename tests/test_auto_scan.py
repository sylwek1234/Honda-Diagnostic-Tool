"""Auto-scan policy tests: once per ECU, resume partials, skip in sim.

SPDX-License-Identifier: GPL-3.0-or-later
"""

import json
import os

from honda_vfr800f_diagnostic.core.link import KLineLink
from honda_vfr800f_diagnostic.core.protocol import HondaECU
from honda_vfr800f_diagnostic.core.storage import SessionStore
from honda_vfr800f_diagnostic.core.transport import MockEcuTransport
from honda_vfr800f_diagnostic.sim import VirtualECU
from honda_vfr800f_diagnostic.ui.worker import EcuWorker


def _make_worker(db_path, auto_scan=True):
    sim = VirtualECU()
    transport = MockEcuTransport(sim)
    worker = EcuWorker(transport, echo=True, record=True, db_path=db_path,
                       label="test", auto_scan=auto_scan)
    session = HondaECU(KLineLink(transport, echo=True))
    return worker, session, transport, sim


def test_auto_scan_runs_once_and_registers(tmp_path):
    db = str(tmp_path / "sessions.db")
    worker, session, transport, sim = _make_worker(db)
    with transport:
        session.wake_and_init()
        worker.store = SessionStore(db)
        worker.session_id = worker.store.start_session(label="t", ecm_id="X")
        worker.ecm_id_hex = "X"

        worker._maybe_auto_scan(session)  # first call -> full scan
        assert worker.store.scan_exists_for("X") is True
        tids = worker.store.scanned_tids_for("X")
        assert 0x00 in tids and 0x11 in tids and 0xFF in tids  # empty ones too

        n_after_first = len(tids)
        worker._auto_scan_done = False
        worker._maybe_auto_scan(session)  # registry hit -> skipped
        assert len(worker.store.scanned_tids_for("X")) == n_after_first


def test_auto_scan_resumes_partial(tmp_path):
    db = str(tmp_path / "sessions.db")
    worker, session, transport, sim = _make_worker(db)
    with transport:
        session.wake_and_init()
        worker.store = SessionStore(db)
        worker.session_id = worker.store.start_session(label="t", ecm_id="X")
        worker.ecm_id_hex = "X"
        # simulate a previous partial scan: only table 0x00 recorded
        worker.store.add_raw_table(worker.session_id, 0x00, "01 01 7A")

        worker._maybe_auto_scan(session)
        tids = worker.store.scanned_tids_for("X")
        assert 0x11 in tids and 0xFF in tids  # the rest got scanned
        assert worker.store.scan_exists_for("X") is True


def test_auto_scan_disabled_flag(tmp_path):
    db = str(tmp_path / "sessions.db")
    worker, session, transport, sim = _make_worker(db, auto_scan=False)
    with transport:
        session.wake_and_init()
        worker.store = SessionStore(db)
        worker.session_id = worker.store.start_session(label="t", ecm_id="X")
        worker.ecm_id_hex = "X"
        worker._maybe_auto_scan(session)
    assert worker.store.scan_exists_for("X") is False
    assert len(worker.store.scanned_tids_for("X")) == 0


def test_scan_results_file_written(tmp_path):
    db = str(tmp_path / "sessions.db")
    worker, session, transport, sim = _make_worker(db)
    with transport:
        session.wake_and_init()
        worker.store = SessionStore(db)
        worker.session_id = worker.store.start_session(label="t", ecm_id="X")
        worker.ecm_id_hex = "X"
        worker._maybe_auto_scan(session)
    import glob
    scans = glob.glob(str(tmp_path / "scans" / "scan_auto_*.json"))
    assert scans, "auto-scan did not write a result file"
    data = json.loads(open(scans[0], encoding="utf-8").read())
    assert data["0x00"] != "" and data["0x10"] != ""
