"""GUI smoke test (offscreen): window + simulated live session.

Requires PySide6; skipped automatically when it is not installed.

SPDX-License-Identifier: GPL-3.0-or-later
"""

import time

import pytest

pyside = pytest.importorskip("PySide6")
pyqtgraph = pytest.importorskip("pyqtgraph")

from PySide6.QtWidgets import QApplication  # noqa: E402

from honda_vfr800f_diagnostic.ui.app import main as gui_main  # noqa: E402
from honda_vfr800f_diagnostic.ui.main_window import MainWindow  # noqa: E402


def test_entry_point_imports():
    """The hvfr-gui entry point must import cleanly (bug guard)."""
    assert callable(gui_main)


@pytest.fixture(scope="module")
def qapp():
    app = QApplication.instance() or QApplication([])
    yield app


def test_gui_sim_session(qapp, tmp_path, monkeypatch):
    """Connect to the virtual ECU via the worker; dashboard + frame log live."""
    from honda_vfr800f_diagnostic.core.storage import SessionStore

    window = MainWindow(sim_mode=True)
    monkeypatch.setattr(window, "_db_path", str(tmp_path / "sessions.db"))
    window.show()

    # connect -> worker thread starts, wakes the virtual ECU, polls live data
    window._toggle_connection()
    deadline = time.time() + 3.0
    while time.time() < deadline:
        qapp.processEvents()
        time.sleep(0.02)
        if window.value_labels["rpm"].text() not in ("—", ""):
            break

    assert window.value_labels["rpm"].text() not in ("—", ""), "RPM label did not update"
    assert window.value_labels["battery_v"].text() not in ("—", "")
    log_text = window.log_view.toPlainText()
    assert "TX" in log_text and "RX" in log_text, "frame log is empty"

    # DTC read through the worker command queue
    window._worker.request_dtc_read()
    deadline = time.time() + 2.0
    while time.time() < deadline:
        qapp.processEvents()
        time.sleep(0.02)
        if "DTC" in window.dtc_label.text() or "błędów" in window.dtc_label.text():
            break
    assert window.dtc_label.text() != "—"

    window._toggle_connection()  # disconnect

    # frame log must exist next to the (monkeypatched) database
    import glob
    logs = glob.glob(str(tmp_path / "frames_*.log"))
    assert logs, "frame log file was not created"
    content = open(logs[0], encoding="utf-8").read()
    assert "tx" in content.lower() and "rx" in content.lower()

    window.close()


def test_gui_replay_session(qapp, tmp_path, monkeypatch):
    """Recorded session replay animates the dashboard offline."""
    from honda_vfr800f_diagnostic.core.storage import SessionStore

    window = MainWindow(sim_mode=True)
    monkeypatch.setattr(window, "_db_path", str(tmp_path / "sessions.db"))
    store = SessionStore(window._db_path)
    sid = store.start_session(label="test", ecm_id="00")
    for rpm in (1000, 2000, 3000, 4000):
        store.add_sample(sid, {"rpm": rpm, "ect_c": 20.0, "battery_v": 13.0})
    store.end_session(sid)
    store.close()

    window._refresh_history()
    assert window.hist_list.count() == 1
    window.hist_list.setCurrentRow(0)
    window._replay_start()

    deadline = time.time() + 3.0
    while time.time() < deadline:
        qapp.processEvents()
        time.sleep(0.02)
        if window._replay_idx >= 4:
            break
    assert window._replay_idx >= 2, "replay did not advance"
    assert window.value_labels["rpm"].text() in ("1000", "2000", "3000", "4000")

    window._replay_stop()
    assert window._replay_timer is None
    window.close()
