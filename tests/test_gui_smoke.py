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


def _isolate(tmp_path, monkeypatch):
    """Keep prefs, config and logs inside tmp_path (never the real profile)."""
    monkeypatch.setenv("HVFR_PREFS_FILE", str(tmp_path / "prefs.json"))
    monkeypatch.setenv("HVFR_LOG_DIR", str(tmp_path / "logs"))
    monkeypatch.setenv("LOCALAPPDATA", str(tmp_path / "local"))


def test_gui_sim_session(qapp, tmp_path, monkeypatch):
    """Connect to the virtual ECU via the worker; dashboard + frame log live."""
    from honda_vfr800f_diagnostic.core.storage import SessionStore

    _isolate(tmp_path, monkeypatch)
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
    assert window.value_labels["fuel_lh"].text() not in ("—", "")
    assert window.samples_label is not None and window.samples_label.text() != "0"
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
    from honda_vfr800f_diagnostic import i18n
    from honda_vfr800f_diagnostic.core.storage import SessionStore

    _isolate(tmp_path, monkeypatch)
    i18n.set_language("pl")
    window = MainWindow(sim_mode=True)
    monkeypatch.setattr(window, "_db_path", str(tmp_path / "sessions.db"))
    store = SessionStore(window._db_path)
    sid = store.start_session(label="test", ecm_id="00")
    for rpm in (1000, 2000, 3000, 4000):
        store.add_sample(sid, {"rpm": rpm, "ect_c": 20.0, "battery_v": 13.0})
    store.end_session(sid)
    store.close()

    window._refresh_history()
    assert len(window.hist_panel.rows) == 1
    window.hist_panel.rows[0].replay_btn.click()

    deadline = time.time() + 3.0
    while time.time() < deadline:
        qapp.processEvents()
        time.sleep(0.02)
        if window._replay_idx >= 4:
            break
    assert window._replay_idx >= 2, "replay did not advance"
    assert window.value_labels["rpm"].text() in ("1000", "2000", "3000", "4000")

    # replay shows only ONE control bar (the live buffer bar is hidden)
    assert window.live_bar.isHidden()
    assert not window.replay_bar.isHidden()
    # no frame-step buttons in live mode (Android parity)
    assert not hasattr(window, "live_prev_btn")
    assert not hasattr(window, "live_next_btn")
    # big step arrows sit directly at both ends of the seek bar:
    # [◀] [seek bar] [▶] [pause] [stop] - no arrows beyond pause/stop
    lay = window.replay_bar.layout()
    assert lay.indexOf(window.replay_prev_btn) + 1 == lay.indexOf(window.replay_scroll)
    assert lay.indexOf(window.replay_scroll) + 1 == lay.indexOf(window.replay_next_btn)
    assert lay.indexOf(window.replay_next_btn) + 1 == lay.indexOf(window.replay_pause_btn)
    assert lay.indexOf(window.replay_pause_btn) + 1 == lay.indexOf(window.replay_stop_btn)
    assert lay.count() == 5
    # native scroll-bar arrow buttons are hidden (no tiny duplicate arrows)
    ss = window.replay_scroll.styleSheet()
    assert "QScrollBar::add-line" in ss and "QScrollBar::sub-line" in ss
    assert window.live_scroll.styleSheet() == ss
    # step arrows: bigger than the tiny 30x24 attempt, smaller than the 58x38 one
    assert 40 <= window.replay_prev_btn.width() <= 50
    assert 28 <= window.replay_prev_btn.height() <= 36
    assert 40 <= window.replay_next_btn.width() <= 50
    assert 28 <= window.replay_next_btn.height() <= 36

    # frame stepping while paused (replay reached the end) works both ways
    n = len(window._replay_samples)
    assert window._replay_paused is True
    assert not window.replay_prev_btn.isHidden()
    assert not window.replay_next_btn.isHidden()
    window._replay_step(-1)
    assert window._replay_idx == n - 1
    assert window.replay_pause_btn.text() == "▶ Wznów"
    window._replay_step(1)
    assert window._replay_idx == n
    window._replay_step(-1)
    assert window._replay_idx == n - 1

    # while playback is running the arrows are hidden; pausing shows them again
    window._replay_pause_resume()
    assert window._replay_timer is not None and window._replay_timer.isActive()
    assert window.replay_prev_btn.isHidden()
    assert window.replay_next_btn.isHidden()
    window._replay_pause_resume()
    assert window._replay_paused is True
    assert not window.replay_prev_btn.isHidden()
    assert not window.replay_next_btn.isHidden()

    window._replay_stop()
    assert window._replay_timer is None
    assert window.replay_prev_btn.isHidden()
    assert window.replay_next_btn.isHidden()
    assert not window.live_bar.isHidden()
    assert window.replay_bar.isHidden()
    window.close()


def test_gui_history_tab_shows_inline_panel(qapp, tmp_path, monkeypatch):
    """The 'Historia sesji' tab embeds the history content directly (no popup)."""
    from honda_vfr800f_diagnostic import i18n
    from honda_vfr800f_diagnostic.core.storage import SessionStore
    from honda_vfr800f_diagnostic.ui.history_dialog import HistoryDialog, HistoryPanel

    _isolate(tmp_path, monkeypatch)
    i18n.set_language("pl")
    window = MainWindow(sim_mode=True)
    assert window.tabs.tabText(window._hist_tab_index) == "Historia sesji"

    panel = window.hist_panel
    assert isinstance(panel, HistoryPanel)
    tab_widget = window.tabs.widget(window._hist_tab_index)
    assert tab_widget.isAncestorOf(panel)
    assert panel.close_btn is None  # no Close button inside the tab
    assert panel.title_label.text() == "Historia sesji"

    popups: list = []
    monkeypatch.setattr(HistoryDialog, "exec", lambda self: popups.append(self.windowTitle()) or 0)
    monkeypatch.setattr(HistoryDialog, "show", lambda self: popups.append(self.windowTitle()))

    monkeypatch.setattr(window, "_db_path", str(tmp_path / "sessions.db"))
    store = SessionStore(window._db_path)
    sid = store.start_session(label="Inline", ecm_id="X")
    store.add_sample(sid, {"rpm": 1000, "speed_kmh": 20})
    store.end_session(sid)
    store.close()

    window.show()
    window.tabs.setCurrentIndex(window._hist_tab_index)
    deadline = time.time() + 2.0
    while time.time() < deadline and not panel.rows:
        qapp.processEvents()
        time.sleep(0.02)
    assert len(panel.rows) == 1
    assert panel.rows[0].meta["id"] == sid
    assert panel.count_label.text() == "(1)"
    assert not panel.scroll.isHidden()
    assert popups == []
    window.close()


def test_gui_settings_and_live_cells(qapp, tmp_path, monkeypatch):
    """Settings dialog: live values selection (max 8) + dark theme; tiles follow."""
    from honda_vfr800f_diagnostic.core import live_cells, prefs
    from honda_vfr800f_diagnostic.ui.settings_dialog import SettingsDialog

    _isolate(tmp_path, monkeypatch)
    window = MainWindow(sim_mode=True)
    # default 8 values (without IAT/battery) + always-visible samples counter
    assert set(window.value_labels) == {
        "rpm", "speed_kmh", "throttle_pct", "map_mbar",
        "injector_ms", "ignition_deg", "ect_c", "fuel_lh",
    }
    assert "battery_v" not in window.value_labels
    assert window.samples_label is not None

    # enable IAT instead of RPM -> tile keys follow the selection
    changed = list(live_cells.DEFAULT)
    changed.remove("rpm")
    changed.append("iat")
    window._on_pref_changed("live_cells", changed)
    assert "iat_c" in window.value_labels
    assert "rpm" not in window.value_labels
    assert prefs.load()["live_cells"] == [
        "speed", "tps", "map", "inj", "ign", "ect", "iat", "fuel",
    ]

    # dialog: limit reached -> unchecked extra cells are disabled
    changes: dict = {}
    dlg = SettingsDialog(prefs.load(), lambda k, v: changes.__setitem__(k, v))
    assert not dlg.cell_checks["bat"].isEnabled()
    assert not dlg.cell_checks["rpm"].isEnabled()
    dlg.cell_checks["speed"].setChecked(False)  # frees one slot
    assert len(changes["live_cells"]) == 7
    assert dlg.cell_checks["bat"].isEnabled()
    dlg.cell_checks["bat"].setChecked(True)     # fills the slot again
    assert len(changes["live_cells"]) == 8
    assert "bat" in changes["live_cells"]
    assert not dlg.cell_checks["rpm"].isEnabled()
    dlg.dark_check.setChecked(True)
    assert changes["dark_theme"] is True
    dlg.close()

    # dark theme applies immediately at app level and persists
    window._on_pref_changed("dark_theme", True)
    assert prefs.load()["dark_theme"] is True
    assert qapp.palette().window().color().lightness() < 100
    window._on_pref_changed("dark_theme", False)
    window.close()


def test_gui_about_dialog(qapp, tmp_path, monkeypatch):
    """About dialog shows/copies the installation id."""
    from honda_vfr800f_diagnostic.core import prefs
    from honda_vfr800f_diagnostic.ui.about_dialog import AboutDialog

    _isolate(tmp_path, monkeypatch)
    ident = prefs.install_id()
    dlg = AboutDialog(ident)
    assert ident in dlg.id_btn.text()
    dlg._copy_id()
    assert qapp.clipboard().text() == ident
    assert "skopiowano" in dlg.id_btn.text() or "copied" in dlg.id_btn.text()
    dlg.close()


def test_gui_dtc_report(qapp, tmp_path, monkeypatch):
    """DTC share report: not read yet / codes with descriptions / no codes."""
    from honda_vfr800f_diagnostic import i18n

    _isolate(tmp_path, monkeypatch)
    i18n.set_language("pl")
    window = MainWindow(sim_mode=True)
    assert "nie było" in window._dtc_report_text()
    window._on_dtc([1, 21])
    assert window._dtc_codes == [1, 21]
    report = window._dtc_report_text()
    assert "Kody błędów (2)" in report and "Czujnik MAP" in report
    window._on_dtc([])
    assert "Brak kodów błędów" in window._dtc_report_text()
    window.close()


def test_gui_app_log_and_link_indicator(qapp, tmp_path, monkeypatch):
    """Diagnostic log writes to disk; link-lost/waiting turn the bar red."""
    from honda_vfr800f_diagnostic import i18n
    from honda_vfr800f_diagnostic.ui.app_log_dialog import AppLogDialog

    _isolate(tmp_path, monkeypatch)
    i18n.set_language("pl")
    window = MainWindow(sim_mode=True)
    window._log("test-message-123")
    log_file = tmp_path / "logs" / "app_debug.log"
    assert log_file.exists()
    assert "test-message-123" in log_file.read_text(encoding="utf-8")

    dlg = AppLogDialog(window._app_log)
    assert "test-message-123" in dlg.text_view.toPlainText()
    dlg.close()

    window._on_state("link-lost")
    assert "red" in window.status_label.styleSheet()
    assert "nie odpowiada" in window.status_label.text().lower()
    window._on_state("waiting")
    assert "red" in window.status_label.styleSheet()
    window._on_state("connected")
    assert "limegreen" in window.status_label.styleSheet()
    window.close()


def test_gui_updates_dialog(qapp, tmp_path, monkeypatch):
    """Updates window: info, notes, progress, skip; silent check stays quiet."""
    from honda_vfr800f_diagnostic import i18n
    from honda_vfr800f_diagnostic.core import updater
    from honda_vfr800f_diagnostic.ui.updates_dialog import UpdatesDialog

    _isolate(tmp_path, monkeypatch)
    i18n.set_language("pl")
    dlg = UpdatesDialog()
    info = updater.UpdateInfo(
        version="9.9.9", url="http://example.test/x.exe", sha256="0" * 64,
        size=100, notes_pl="Nowości testowe", notes_en="Test news",
    )
    dlg._on_check_found(info)
    assert dlg.windowTitle() == "Dostępna aktualizacja"
    assert "9.9.9" in dlg.status_label.text()
    assert not dlg.action_btn.isHidden() and "9.9.9" in dlg.action_btn.text()
    assert "Nowości testowe" in dlg.notes_label.text()
    assert not dlg.skip_btn.isHidden()
    dlg._on_dl_progress(50, 100)
    assert not dlg.progress_bar.isHidden() and dlg.progress_bar.value() == 50
    dlg._skip()
    assert updater.get_skipped_version() == "9.9.9"
    assert dlg.skip_btn.isHidden()
    assert not dlg.skipped_label.isHidden()

    # manual check with no update -> latest version status; silent -> no text
    dlg._silent = False
    dlg._on_check_found(None)
    assert "najnowszą" in dlg.status_label.text().lower()
    dlg.close()


def test_gui_summary_dialog(qapp, tmp_path, monkeypatch):
    """Session summary: rows, clickable charts (toggle one at a time), empty session."""
    from honda_vfr800f_diagnostic import i18n
    from honda_vfr800f_diagnostic.ui.summary_dialog import SummaryDialog

    _isolate(tmp_path, monkeypatch)
    i18n.set_language("pl")
    samples = [
        {"ts": 0.0, "rpm": 1200, "speed_kmh": 0, "throttle_pct": 0.0, "fuel_lh": 1.0},
        {"ts": 1.0, "rpm": 3000, "speed_kmh": 36, "throttle_pct": 40.0, "fuel_lh": 3.0},
        {"ts": 2.0, "rpm": 5000, "speed_kmh": 72, "throttle_pct": 90.0, "fuel_lh": 6.0},
        {"ts": 3.0, "rpm": 2500, "speed_kmh": 54, "throttle_pct": 20.0, "fuel_lh": 2.5},
    ]
    meta = {
        "id": 7, "label": "Jazda testowa",
        "started": "2026-12-22 10:00:00", "ended": "2026-12-22 10:05:00",
    }
    dlg = SummaryDialog(meta, samples)
    assert dlg.windowTitle() == "Podsumowanie sesji #7"
    assert set(dlg._groups) == {"speed", "rpm", "fuel", "tps", "accel"}
    assert dlg.open_key is None and dlg._charts == []
    assert dlg.summary.sample_count == 4

    dlg.toggle("speed")
    assert dlg.open_key == "speed" and len(dlg._charts) == 1
    chart = dlg._charts[0]
    assert chart.curve and chart.axis.max >= chart.axis.min
    # force a paint pass (offscreen) to catch QPainter/QPainterPath errors
    chart.resize(520, 218)
    pixmap = chart.grab()
    assert not pixmap.isNull() and pixmap.width() > 0
    assert dlg._rows["speed"][0].name_label.text().startswith("▾")
    assert dlg._rows["speed"][1].name_label.text().startswith("▾")

    dlg.toggle("rpm")
    assert dlg.open_key == "rpm" and len(dlg._charts) == 1
    assert dlg._charts[0].label == "RPM"
    assert dlg._rows["speed"][0].name_label.text().startswith("▸")
    assert dlg._rows["rpm"][0].name_label.text().startswith("▾")

    dlg.toggle("fuel")
    assert dlg.open_key == "fuel" and len(dlg._charts) == 1
    assert any(v is None for v in dlg._charts[0].values)  # stopped sample = gap

    dlg.toggle("fuel")
    assert dlg.open_key is None and dlg._charts == []

    # resizable top-level window: min/max/close buttons, size grip, full screen
    from PySide6.QtCore import Qt  # noqa: PLC0415
    from PySide6.QtWidgets import QSizePolicy  # noqa: PLC0415
    flags = dlg.windowFlags()
    assert flags & Qt.WindowMaximizeButtonHint
    assert flags & Qt.WindowMinimizeButtonHint
    assert flags & Qt.WindowCloseButtonHint
    assert dlg.isSizeGripEnabled()
    assert dlg.fullscreen_btn.text() == "⛶ Pełny ekran"
    dlg.show()
    dlg._toggle_fullscreen()
    qapp.processEvents()
    assert dlg.isFullScreen()
    assert dlg.fullscreen_btn.text() == "🗗 Okno"
    dlg._toggle_fullscreen()
    qapp.processEvents()
    assert not dlg.isFullScreen()
    assert dlg.fullscreen_btn.text() == "⛶ Pełny ekran"
    # the open chart is allowed to grow with the window
    dlg.toggle("rpm")
    assert dlg._charts[0].sizePolicy().verticalPolicy() == QSizePolicy.Policy.Expanding
    assert dlg._group_boxes["rpm"].sizePolicy().verticalPolicy() == QSizePolicy.Policy.Expanding
    dlg.toggle("rpm")
    dlg.close()

    empty = SummaryDialog(
        {"id": 9, "label": "", "started": "2026-12-22 11:00:00", "ended": None}, []
    )
    assert empty._groups == {}
    assert empty.summary.sample_count == 0
    empty.close()


def test_gui_history_dialog(qapp, tmp_path, monkeypatch):
    """History window: rows, actions, confirmation + deletion, empty state."""
    from honda_vfr800f_diagnostic import i18n
    from honda_vfr800f_diagnostic.core.storage import SessionStore
    from honda_vfr800f_diagnostic.ui.history_dialog import HistoryDialog

    _isolate(tmp_path, monkeypatch)
    i18n.set_language("pl")
    db = tmp_path / "sessions.db"
    store = SessionStore(str(db))
    sid1 = store.start_session(label="Symulator", ecm_id="SIM")
    for rpm in (1000, 2000, 3000):
        store.add_sample(sid1, {"rpm": rpm, "speed_kmh": 30, "fuel_lh": 3.0})
    store.end_session(sid1)
    sid2 = store.start_session(label="Jazda", ecm_id="MJMA307")
    store.add_sample(sid2, {"rpm": 1500, "speed_kmh": 40, "fuel_lh": 4.0})
    store.end_session(sid2)
    store.close()

    empty = HistoryDialog(str(tmp_path / "empty.db"))
    assert empty.rows == []
    assert not empty.empty_label.isHidden()
    assert empty.scroll.isHidden()
    empty.close()

    calls: list = []

    def record(name):
        def cb(sid):
            calls.append((name, sid))
            return f"{name} #{sid}"
        return cb

    def delete_cb(sid):
        st = SessionStore(str(db))
        ok = st.delete_session(sid)
        st.close()
        calls.append(("delete", sid))
        return tr_deleted(sid) if ok else "Nie udało się usunąć sesji"

    def tr_deleted(sid):
        return f"Usunięto sesję #{sid}."

    dlg = HistoryDialog(
        str(db),
        on_replay=record("replay"),
        on_summary=record("summary"),
        on_open_log=record("log"),
        on_share_session=record("share"),
        on_share_full_log=record("full_log"),
        on_delete=delete_cb,
        on_import=lambda: "Zaimportowano sesję",
    )
    assert len(dlg.rows) == 2
    assert not dlg.scroll.isHidden()
    assert dlg.rows[0].meta["id"] == sid2  # newest first

    row = dlg.rows[0]
    row.replay_btn.click()
    row.summary_btn.click()
    row.log_btn.click()
    row.share_btn.click()
    row.full_log_btn.click()
    assert calls == [
        ("replay", sid2), ("summary", sid2), ("log", sid2),
        ("share", sid2), ("full_log", sid2),
    ]

    # cancelled delete keeps the row
    dlg.panel._confirm_delete = lambda meta: False
    row.delete_btn.click()
    assert len(dlg.rows) == 2
    assert ("delete", sid2) not in calls

    # confirmed delete removes it from disk and from the list
    dlg.panel._confirm_delete = lambda meta: True
    dlg.rows[0].delete_btn.click()
    assert ("delete", sid2) in calls
    assert len(dlg.rows) == 1 and dlg.rows[0].meta["id"] == sid1
    assert "Usunięto sesję" in dlg.message_label.text()
    dlg.close()


def test_gui_live_chart_parity(qapp, tmp_path, monkeypatch):
    """Live chart: left/right axis selectors persist in prefs; pause + step."""
    from honda_vfr800f_diagnostic import i18n
    from honda_vfr800f_diagnostic.core import prefs

    _isolate(tmp_path, monkeypatch)
    i18n.set_language("pl")
    window = MainWindow(sim_mode=True)
    assert window._ch1_key == "rpm" and window._ch2_key == "ect_c"
    assert window.plot is not None
    # right-axis selector sits on the RIGHT edge of the controls row
    from PySide6.QtWidgets import QHBoxLayout  # noqa: PLC0415
    crow = next(
        lay for lay in window.tabs.widget(0).findChildren(QHBoxLayout)
        if lay.indexOf(window.ch1_combo) >= 0
    )
    assert crow.indexOf(window.ch2_combo) == crow.count() - 1
    assert crow.indexOf(window.ch1_combo) < crow.indexOf(window.window_combo)

    # change left axis to speed and right axis to RPM -> persisted
    window.ch1_combo.setCurrentIndex(window.ch1_combo.findData("speed_kmh"))
    assert window._ch1_key == "speed_kmh"
    assert prefs.load()["chart_left_metric"] == "speed_kmh"
    window.ch2_combo.setCurrentIndex(window.ch2_combo.findData("rpm"))
    assert window._ch2_key == "rpm"
    assert prefs.load()["chart_right_metric"] == "rpm"
    # restore defaults for a fresh window -> selectors/prefs reloaded
    window.ch1_combo.setCurrentIndex(window.ch1_combo.findData("rpm"))
    window.ch2_combo.setCurrentIndex(window.ch2_combo.findData("ect_c"))
    assert prefs.load()["chart_left_metric"] == "rpm"
    assert prefs.load()["chart_right_metric"] == "ect_c"

    for i in range(40):
        window._live_buf.append({
            "_wall": 100.0 + i * 0.1, "ts": float(i), "rpm": 1000 + i * 50,
            "speed_kmh": i * 2, "ect_c": 70.0 + i * 0.1, "throttle_pct": 10.0,
            "map_mbar": 400, "battery_v": 13.5, "injector_ms": 2.5,
            "ignition_deg": 25.0, "iat_c": 22.0, "fuel_lh": 3.0,
        })
    window._render_chart(len(window._live_buf))
    assert window._chart_follow is True and window._view_end is None

    window._toggle_live_pause()
    assert window._paused is True
    assert window._view_end == 40 and window._chart_follow is False
    assert window.live_pause_btn.text() == "▶ WZNÓW"
    assert window.live_btn.isEnabled()
    # live bar has no frame-step buttons (only pause + LIVE)
    assert not hasattr(window, "live_prev_btn")
    assert not hasattr(window, "live_next_btn")
    assert not hasattr(window, "_live_step")

    window._return_to_live()
    assert window._paused is False and window._view_end is None
    assert window._chart_follow is True
    assert window.live_pause_btn.text() == "⏸ PAUZA"
    assert window.samples_label.text() == "40"
    window.close()


def test_gui_language_switches_without_restart(qapp, tmp_path, monkeypatch):
    """Language menu builds a new window in the same process (no restart exit)."""
    from honda_vfr800f_diagnostic import i18n

    _isolate(tmp_path, monkeypatch)
    i18n.set_language("pl")
    window = MainWindow(sim_mode=True)
    window._change_language("en")
    assert i18n.get_language() == "en"
    assert i18n.load_saved_language() == "en"

    new_window = None
    deadline = time.time() + 2.0
    while time.time() < deadline:
        qapp.processEvents()
        time.sleep(0.02)
        new_window = getattr(qapp, "_hvfr_window", None)
        if new_window is not None and new_window is not window:
            break
    try:
        assert new_window is not None and new_window is not window
        assert new_window.tabs.tabText(1) == "Faults (DTC)"
        assert new_window.windowTitle() == window.windowTitle()
    finally:
        if new_window is not None:
            new_window.close()
            new_window.deleteLater()
        qapp._hvfr_window = None
        i18n.set_language("pl")
        i18n.save_language("pl")
        qapp.processEvents()


def test_gui_history_delete_and_replay_wiring(qapp, tmp_path, monkeypatch):
    """MainWindow history wiring: delete removes DB row + log files; replay starts."""
    from honda_vfr800f_diagnostic import i18n
    from honda_vfr800f_diagnostic.core.storage import SessionStore

    _isolate(tmp_path, monkeypatch)
    i18n.set_language("pl")
    window = MainWindow(sim_mode=True)
    monkeypatch.setattr(window, "_db_path", str(tmp_path / "sessions.db"))
    store = SessionStore(window._db_path)
    sid = store.start_session(label="test", ecm_id="00")
    for rpm in (1000, 2000, 3000):
        store.add_sample(sid, {"rpm": rpm, "speed_kmh": 20, "ect_c": 80, "fuel_lh": 3})
    store.end_session(sid)
    store.close()

    folder = tmp_path / "logs"
    folder.mkdir(parents=True, exist_ok=True)
    full_log_file = folder / f"session_{sid}.log"
    comm_file = folder / f"session_{sid}.comm.log"
    full_log_file.write_text("full", encoding="utf-8")
    comm_file.write_text("comm", encoding="utf-8")

    window._refresh_history()
    assert len(window.hist_panel.rows) == 1
    assert window.hist_panel.rows[0].meta["id"] == sid
    msg = window._hist_delete(sid)
    assert "Usunięto sesję" in msg
    store = SessionStore(window._db_path)
    assert store.get_session(sid) is None
    store.close()
    assert not full_log_file.exists() and not comm_file.exists()
    assert len(window.hist_panel.rows) == 0

    store = SessionStore(window._db_path)
    sid2 = store.start_session(label="replay", ecm_id="00")
    for rpm in (1000, 2000, 3000):
        store.add_sample(sid2, {"rpm": rpm})
    store.end_session(sid2)
    store.close()
    window._refresh_history()
    assert len(window.hist_panel.rows) == 1
    window.hist_panel.rows[0].replay_btn.click()
    assert window._replay_sid == sid2
    assert window.hist_panel.selected_sid == sid2
    window._replay_stop()
    window.close()


def test_gui_app_log_session_fallback(qapp, tmp_path, monkeypatch):
    """Session log dialog: fallback range text, send button, cleared marker."""
    from honda_vfr800f_diagnostic import i18n
    from honda_vfr800f_diagnostic.core.app_log import DiagLogger
    from honda_vfr800f_diagnostic.ui.app_log_dialog import AppLogDialog

    _isolate(tmp_path, monkeypatch)
    i18n.set_language("pl")
    logger = DiagLogger(tmp_path / "logs")
    fallback = "[2026-12-22 10:00:00.000] [APP] fallback line"
    dlg = AppLogDialog(logger, session_id=5, fallback_text=fallback)
    assert "fallback line" in dlg.current_text()
    assert not dlg.send_btn.isHidden()
    assert dlg.send_btn.text() == "Wyślij na serwer"

    dlg._clear_session_log()
    assert dlg.current_text() == ""
    assert "brak wpisu" in dlg.text_view.toPlainText().lower()
    dlg._send()
    assert "brak wpisu" in dlg.status_label.text().lower()
    dlg.close()
