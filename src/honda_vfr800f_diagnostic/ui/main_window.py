"""Main window: connection bars, Dashboard / Skaner / Historia tabs.

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

import json
import os
import shutil
import time
from collections import deque
from pathlib import Path

from PySide6.QtCore import Qt, QTimer
from PySide6.QtGui import QAction, QGuiApplication
from PySide6.QtWidgets import (
    QCheckBox,
    QComboBox,
    QApplication,
    QFileDialog,
    QGridLayout,
    QGroupBox,
    QHBoxLayout,
    QLabel,
    QMainWindow,
    QMessageBox,
    QPlainTextEdit,
    QProgressBar,
    QProgressDialog,
    QPushButton,
    QScrollBar,
    QSplitter,
    QTabWidget,
    QVBoxLayout,
    QWidget,
)

try:
    import pyqtgraph as pg
    HAS_PYQTGRAPH = True
except ImportError:  # pragma: no cover
    HAS_PYQTGRAPH = False

from ..core import app_log, full_log, live_cells, prefs, updater
from ..core.dtc_db import describe, load_descriptions
from .. import i18n
from ..i18n import tr
from .. import __app_name__, __author__, __email__, __license__, __version__
from .about_dialog import AboutDialog
from .app_log_dialog import AppLogDialog
from .history_dialog import HistoryPanel
from .settings_dialog import SettingsDialog
from .summary_dialog import SummaryDialog
from .theme import apply_theme
from .updates_dialog import UpdatesDialog
from .worker import EcuWorker

# decoded sample key -> live cell key (for formatting dashboard tiles)
SAMPLE_TO_CELL = {v: k for k, v in live_cells.SAMPLE_KEYS.items()}

# Dashboard tiles at explicit grid positions (row, col):
#  - injector directly below throttle
#  - speed on the right, directly above the two fuel tiles (bottom right)
DASH_TILES = [
    # key            label (i18n key)             unit        row  col
    ("rpm",          "dash.rpm",                  "obr/min",   0,   0),
    ("throttle_pct", "dash.tps",                  "%",         1,   0),
    ("map_mbar",     "MAP",                       "mBar",      2,   0),
    ("injector_ms",  "dash.injector",             "ms",        0,   1),
    ("ignition_deg", "dash.ignition",             "°",         1,   1),
    ("fuel_lh",      "dash.fuel_lh",              "L/h",       2,   1),
    ("ect_c",        "dash.ect",                  "°C",        0,   2),
    ("iat_c",        "dash.iat",                  "°C",        1,   2),
    ("fuel_l100",    "dash.fuel_l100",            "L/100 km",  2,   2),
    ("battery_v",    "dash.battery",              "V",         0,   3),
    ("speed_kmh",    "dash.speed",                "km/h",      1,   3),
]

# All live-chart metrics (same 10 as Android LiveCells ORDER).
CHART_CHANNELS = (
    ("rpm", "dash.rpm"),
    ("speed_kmh", "dash.speed"),
    ("throttle_pct", "dash.tps"),
    ("map_mbar", "live.map"),
    ("injector_ms", "dash.injector"),
    ("ignition_deg", "dash.ignition"),
    ("ect_c", "dash.ect"),
    ("iat_c", "dash.iat"),
    ("battery_v", "dash.battery"),
    ("fuel_lh", "dash.fuel_lh"),
)
CHART_LABELS = dict(CHART_CHANNELS)
CHART_KEYS = tuple(k for k, _ in CHART_CHANNELS)
# right-axis selector list (all metrics except RPM, which used to be fixed left)
CH2_CHANNELS = tuple((k, lk) for k, lk in CHART_CHANNELS if k != "rpm")
CH2_UNITS = {
    "rpm": "obr/min",
    "ect_c": "°C", "throttle_pct": "%", "iat_c": "°C", "map_mbar": "mBar",
    "battery_v": "V", "speed_kmh": "km/h", "injector_ms": "ms",
    "ignition_deg": "°", "fuel_lh": "L/h",
}
CHART_UNITS = CH2_UNITS
CH2_YRANGE = {
    "rpm": (0, 13000),
    "ect_c": (0, 110),   # temperatura plynu: fizyczny zakres
    "iat_c": (0, 50),    # temperatura dolotu
    "battery_v": (10.5, 15.5),  # napiecie instalacji
    "throttle_pct": (0, 100),  # przepustnica: pelny zakres pedalow
    "map_mbar": (0, 1000),   # wolnossacy V4: atmosfera ~1013 mBar = max
}
CH2_TICKS = {
    # obroty: etykiety w tysiacach
    "rpm": [[(v, str(v // 1000)) for v in range(0, 13001, 1000)]],
    # przepustnica: stala podzialka co 10% (lista poziomow [[...]]!)
    "throttle_pct": [[(v, str(v)) for v in range(0, 101, 10)]],
    # MAP: co 100 mBar
    "map_mbar": [[(v, str(v)) for v in range(0, 1001, 100)]],
}
CH2_SMOOTH = {
    "rpm": 3,      # lekkie wygladzenie obrotow (szum faz)
    "ect_c": 15,   # kwantyzacja 1 C — wygladzenie ~3-6 s
    "iat_c": 15,
}
RPM_SMOOTH = 3     # alias
LOG_LIMIT = 4000


def _smooth_for(key: str) -> int:
    return CH2_SMOOTH.get(key, 5)


class MainWindow(QMainWindow):
    def __init__(self, transport_factory=None, sim_mode: bool = False):
        super().__init__()
        self.setWindowTitle(f"{__app_name__} v{__version__}")
        self.resize(1150, 780)
        self._prefs = prefs.load()
        apply_theme(bool(self._prefs.get("dark_theme", False)))
        self._worker: EcuWorker | None = None
        self._dtc_read_ever = False
        self._dtc_codes: list[int] = []
        self._dtc_last_ts = ""
        self._staged_bin: str | None = None
        self._sim_mode = sim_mode
        self._factory = transport_factory
        self._live_buf = deque(maxlen=6000)   # probki live do przewijania wykresu
        self._chart_follow = True             # podazaj za koncem (LIVE)
        self._paused = False                  # pauza ekranu (zapis dziala)
        self._view_end: int | None = None     # None = podazaj za buforem
        left_pref = self._prefs.get("chart_left_metric", "rpm")
        right_pref = self._prefs.get("chart_right_metric", "ect_c")
        self._ch1_key = left_pref if left_pref in CHART_KEYS else "rpm"
        if right_pref not in CHART_KEYS:
            right_pref = "ect_c"
        self._ch2_key = right_pref          # kanal prawej osi
        self._chart_window = 150              # szerokosc okna wykresu (probki)
        self._replay_rpm = []
        self._replay_ect = []
        self._dtc_desc = load_descriptions()
        self._replay_samples: list[dict] = []
        self._replay_idx = 0
        self._replay_sid = None
        self._replay_timer: QTimer | None = None
        self._replay_paused = False
        # self-update state
        self._updates_dlg: UpdatesDialog | None = None

        base = os.environ.get("LOCALAPPDATA") or os.path.expanduser("~")
        self._db_path = str(Path(base) / "HVFR" / "sessions.db")
        # diagnostic logger (global app_debug.log + per-session comm logs)
        self._app_log = app_log.app_log
        self._app_log.set_context(install_id=prefs.install_id(), version=__version__)
        self._app_log.init(full_log.logs_dir(self._db_path))

        central = QWidget()
        layout = QVBoxLayout(central)

        layout.addWidget(self._build_connection_bar())

        self.tabs = QTabWidget()
        self.tabs.addTab(self._build_dashboard(), tr("tabs.dashboard"))
        self.tabs.addTab(self._build_dtc_tab(), tr("tabs.dtc"))
        self.tabs.addTab(self._build_rom_tab(), tr("tabs.rom"))
        self.tabs.addTab(self._build_scanner_tab(), tr("tabs.scanner"))
        self._hist_tab_index = self.tabs.addTab(self._build_history_tab(), tr("tabs.history"))
        self.tabs.addTab(self._build_log_panel(), tr("tabs.log"))
        layout.addWidget(self.tabs, 1)
        self.tabs.currentChanged.connect(self._on_tab_changed)
        self.tabs.tabBar().setStyleSheet(
            "QTabBar::tab:selected { background-color: #1c6dd0; color: white; }"
        )

        self.setCentralWidget(central)

        # connection-state indicator: bottom-right of the status bar
        self.status_label = QLabel(tr("st.disconnected"))
        self.status_label.setAlignment(Qt.AlignCenter)
        screen = QGuiApplication.primaryScreen()
        dpi = screen.physicalDotsPerInch() if screen else 96.0
        px_cm = dpi / 2.54
        # wysokosc z metryk fontu + padding/border/zapas — caly napis widoczny
        fm_h = self.status_label.fontMetrics().height()
        self.status_label.setFixedHeight(max(int(0.8 * px_cm), fm_h + 14))
        self.status_label.setMinimumWidth(int(6 * px_cm))
        self._set_conn_indicator("gray", tr("st.disconnected"))
        # komunikaty i status zaznaczalne mysza
        for _lbl in (self.status_label, self.rom_status_label, self.flash_status_label):
            _lbl.setTextInteractionFlags(Qt.TextSelectableByMouse)
        # dolny pasek: komunikaty tymczasowe po lewej, kolorowy status po prawej
        # (uklad jak wczesniej) — caly ryz podniesiony od dolnej krawedzi okna
        self.msg_label = QLabel("")
        self.msg_label.setTextInteractionFlags(Qt.TextSelectableByMouse)
        row_status = QHBoxLayout()
        row_status.addWidget(self.msg_label)
        row_status.addStretch(1)
        row_status.addWidget(self.status_label)
        layout.addLayout(row_status)
        layout.setContentsMargins(12, 8, 12, 14)
        self._flash_timer = QTimer(self)
        self._flash_timer.setSingleShot(True)
        self._flash_timer.timeout.connect(self._flash_restore)
        self._chart_timer = QTimer(self)
        self._chart_timer.setInterval(40)  # ~25 fps płynnego przesuwu
        self._chart_timer.timeout.connect(self._chart_tick)
        self._chart_timer.start()
        self._fit_window_to_screen()
        self._build_menu()
        self._flash_status(
            tr("status.sim_mode") if sim_mode else tr("status.ready")
        )
        self._schedule_auto_update_check()

    def _msg(self, icon, title: str, text: str) -> None:
        """Komunikat z zaznaczalnym tekstem (zamiast statycznych QMessageBox)."""
        box = QMessageBox(self)
        box.setIcon(icon)
        box.setWindowTitle(title)
        box.setText(text)
        box.setTextInteractionFlags(Qt.TextSelectableByMouse)
        box.exec()

    def _ask(self, title: str, text: str) -> bool:
        """Pytanie Tak/Nie z zaznaczalnym tekstem."""
        box = QMessageBox(self)
        box.setWindowTitle(title)
        box.setText(text)
        box.setStandardButtons(QMessageBox.Yes | QMessageBox.No)
        box.setDefaultButton(QMessageBox.No)
        box.setTextInteractionFlags(Qt.TextSelectableByMouse)
        return box.exec() == QMessageBox.Yes

    def _flash_status(self, text: str, timeout_ms: int = 15000) -> None:
        """Tymczasowy komunikat po lewej stronie dolnego paska."""
        self.msg_label.setText(text)
        self._flash_timer.start(timeout_ms)

    def _chart_tick(self) -> None:
        """Płynny przesuw wykresu na żywo (time-based scope)."""
        if (not self._chart_follow or self._paused or self._view_end is not None
                or self._replay_sid is not None):
            return
        if not self._live_buf or self.plot is None:
            return
        self._render_chart(len(self._live_buf), wall_now=time.monotonic())

    def _flash_restore(self) -> None:
        """Czysci komunikat tymczasowy po timeout."""
        self.msg_label.setText("")

    def _build_menu(self) -> None:
        program_menu = self.menuBar().addMenu(tr("menu.program"))
        settings_action = QAction(tr("menu.settings"), self)
        settings_action.triggered.connect(self._open_settings)
        program_menu.addAction(settings_action)
        applog_action = QAction(tr("menu.app_log"), self)
        applog_action.triggered.connect(lambda: self._open_app_log())
        program_menu.addAction(applog_action)
        program_menu.addSeparator()
        about_action = QAction(tr("menu.about"), self)
        about_action.triggered.connect(self._show_about)
        program_menu.addAction(about_action)

        upd_menu = self.menuBar().addMenu(tr("menu.updates"))
        check_action = QAction(tr("menu.check_updates"), self)
        check_action.triggered.connect(lambda: self._check_updates(manual=True))
        upd_menu.addAction(check_action)
        self._auto_upd_action = QAction(tr("menu.auto_updates"), self)
        self._auto_upd_action.setCheckable(True)
        self._auto_upd_action.setChecked(updater.get_auto_update())
        self._auto_upd_action.toggled.connect(updater.set_auto_update)
        upd_menu.addAction(self._auto_upd_action)

        lang_menu = self.menuBar().addMenu(tr("menu.language"))
        self._lang_actions: dict[str, QAction] = {}
        for code in i18n.SUPPORTED:
            act = QAction(tr(f"menu.lang_{code}"), self)
            act.setCheckable(True)
            act.setChecked(i18n.get_language() == code)
            act.triggered.connect(lambda _=False, c=code: self._change_language(c))
            lang_menu.addAction(act)
            self._lang_actions[code] = act

    def _change_language(self, code: str) -> None:
        """Live language switch (like Android): the choice applies at once in a
        fresh window of the same process — no restart, no question dialog."""
        if code == i18n.get_language():
            return
        i18n.set_language(code)
        i18n.save_language(code)
        try:
            self._app_log.log("LANG", f"Język/Language: {code}")
        except Exception:
            pass
        for lang_code, act in self._lang_actions.items():
            act.setChecked(lang_code == code)
        QTimer.singleShot(0, self._reopen_in_new_language)

    def _reopen_in_new_language(self) -> None:
        """Replace this window with a freshly built one (same process, no restart)."""
        app = QApplication.instance()
        if app is None:
            return
        sim_mode = self._sim_mode
        try:
            from .app import _apply_window_icon
            new_window = MainWindow(
                transport_factory=self._factory, sim_mode=sim_mode
            )
            _apply_window_icon(new_window)
            app._hvfr_window = new_window  # keep the Python wrapper alive
            new_window.show()
        except Exception as exc:  # pragma: no cover - defensive
            self._log(tr("common.error", err=exc))
            return
        # close the old window only after the new one is visible (keeps the
        # event loop alive even with quitOnLastWindowClosed enabled)
        self.close()
        self.deleteLater()

    def _show_about(self) -> None:
        AboutDialog(prefs.install_id(), self).exec()

    def _open_settings(self) -> None:
        self._prefs = prefs.load()
        dlg = SettingsDialog(self._prefs, self._on_pref_changed, self)
        dlg.exec()
        self._prefs = prefs.load()

    def _on_pref_changed(self, key: str, value) -> None:
        """Settings dialog hook: apply + persist a preference immediately."""
        self._prefs[key] = value
        self._prefs = prefs.update(**self._prefs)
        if key == "dark_theme":
            apply_theme(bool(value))
        elif key == "echo_mode":
            self.echo_check.blockSignals(True)
            self.echo_check.setChecked(bool(value))
            self.echo_check.blockSignals(False)
        elif key == "live_cells":
            self._rebuild_tiles()
            if self._replay_samples:
                self._replay_show(self._replay_idx)
            elif self._live_buf:
                self._set_tiles(self._live_buf[-1])
                if self.samples_label is not None:
                    self.samples_label.setText(str(len(self._live_buf)))

    # -- self-update -------------------------------------------------------
    def _schedule_auto_update_check(self) -> None:
        """Only the frozen EXE checks on its own (dev runs/tests stay offline)."""
        if updater.is_frozen() and updater.get_auto_update():
            QTimer.singleShot(4000, lambda: self._check_updates(manual=False))

    @staticmethod
    def _thread_running(thread) -> bool:
        """True only for a live QThread (the C++ object may already be deleted)."""
        if thread is None:
            return False
        try:
            return thread.isRunning()
        except RuntimeError:
            return False

    def _check_updates(self, manual: bool = True) -> None:
        """Manual check opens the Updates window; the startup check is silent
        and opens the window only when a newer (not skipped) version exists."""
        if manual:
            self._show_updates(auto_check=True)
        else:
            self._ensure_updates_dialog().check(silent=True, open_on_found=True)

    def _ensure_updates_dialog(self) -> UpdatesDialog:
        if self._updates_dlg is None:
            self._updates_dlg = UpdatesDialog(self, logger=self._app_log)
        return self._updates_dlg

    def _show_updates(self, auto_check: bool = True) -> None:
        dlg = self._ensure_updates_dialog()
        dlg.show()
        dlg.raise_()
        dlg.activateWindow()
        if auto_check:
            dlg.check(silent=False)

    def _open_app_log(self, session_id: int | None = None,
                      fallback_text: str | None = None) -> None:
        """Open the diagnostic log (whole app or one session's comm log).

        For older sessions without ``session_<id>.comm.log`` the global log is
        filtered by the session's start/end timestamps (Android SessionLog).
        """
        if session_id is not None and fallback_text is None:
            try:
                direct = self._app_log.get_session_log(session_id)
                comm = self._app_log.session_log_file(session_id)
                has_file = comm is not None and comm.exists()
                if direct is None and not has_file:
                    from ..core.storage import SessionStore
                    store = SessionStore(self._db_path)
                    meta = store.get_session(session_id)
                    store.close()
                    if meta is not None:
                        text = app_log.filter_by_range(
                            self._app_log.get_disk_log(),
                            meta.get("started") or "",
                            meta.get("ended"),
                        )
                        fallback_text = text or None
            except Exception:
                fallback_text = None
        AppLogDialog(
            self._app_log, session_id, self, fallback_text=fallback_text
        ).exec()

    def _fit_window_to_screen(self) -> None:
        """Never taller/wider than ~92% of the available screen (small laptops)."""
        from PySide6.QtGui import QGuiApplication

        screen = QGuiApplication.primaryScreen()
        geo = screen.availableGeometry() if screen else None
        if geo is None:
            self.resize(1100, 680)
            return
        self.resize(min(1150, int(geo.width() * 0.92)), min(680, int(geo.height() * 0.90)))

    def _on_tab_changed(self, index: int) -> None:
        """Entering the History tab refreshes the session history panel."""
        if index == getattr(self, "_hist_tab_index", -1):
            self._refresh_history()

    # -- UI construction ---------------------------------------------------
    def _build_connection_bar(self) -> QWidget:
        bar = QWidget()
        row = QHBoxLayout(bar)
        row.setContentsMargins(4, 4, 4, 0)

        row.addWidget(QLabel(tr("conn.port")))
        self.port_combo = QComboBox()
        self.port_combo.setMinimumWidth(140)
        row.addWidget(self.port_combo)

        self.refresh_btn = QPushButton(tr("conn.refresh"))
        self.refresh_btn.clicked.connect(self._refresh_ports)
        row.addWidget(self.refresh_btn)

        self.echo_check = QCheckBox(tr("conn.echo"))
        self.echo_check.setChecked(bool(self._prefs.get("echo_mode", True)))
        self.echo_check.setToolTip(tr("conn.echo_tip"))
        self.echo_check.toggled.connect(self._on_echo_toggled)
        row.addWidget(self.echo_check)

        self.connect_btn = QPushButton(tr("conn.connect"))
        self.connect_btn.clicked.connect(self._toggle_connection)
        row.addWidget(self.connect_btn)

        row.addStretch(1)
        self._refresh_ports()
        return bar

    def _build_dtc_tab(self) -> QWidget:
        panel = QWidget()
        vbox = QVBoxLayout(panel)
        box = QGroupBox(tr("dtc.box"))
        row = QHBoxLayout(box)
        row.addWidget(QLabel(tr("dtc.current_read")))
        self.dtc_label = QLabel("—")
        self.dtc_label.setStyleSheet("font-weight: bold; font-size: 14pt;")
        row.addWidget(self.dtc_label)
        row.addStretch(1)
        self.dtc_read_btn = QPushButton(tr("dtc.read_btn"))
        self.dtc_read_btn.clicked.connect(lambda: self._worker and self._worker.request_dtc_read())
        self.dtc_clear_btn = QPushButton(tr("dtc.clear_btn"))
        self.dtc_clear_btn.clicked.connect(self._confirm_clear_dtc)
        self.dtc_save_btn = QPushButton(tr("dtc.save_btn"))
        self.dtc_save_btn.clicked.connect(self._save_dtc_log)
        self.dtc_share_btn = QPushButton(tr("dtc.share_btn"))
        self.dtc_share_btn.clicked.connect(self._share_dtc_report)
        self.dtc_clear_journal_btn = QPushButton(tr("dtc.clear_journal_btn"))
        self.dtc_clear_journal_btn.clicked.connect(
            lambda: self.dtc_log_view.clear()
        )
        row.addWidget(self.dtc_read_btn)
        row.addWidget(self.dtc_clear_btn)
        row.addWidget(self.dtc_save_btn)
        row.addWidget(self.dtc_share_btn)
        row.addWidget(self.dtc_clear_journal_btn)
        vbox.addWidget(box)
        cap = QLabel(tr("dtc.journal_caption"))
        vbox.addWidget(cap)
        self.dtc_log_view = QPlainTextEdit()
        self.dtc_log_view.setReadOnly(True)
        self.dtc_log_view.setMaximumBlockCount(LOG_LIMIT)
        vbox.addWidget(self.dtc_log_view, 1)
        hint = QLabel(tr("dtc.hint"))
        hint.setStyleSheet("color: gray;")
        vbox.addWidget(hint)
        return panel

    def _append_dtc_entry(self, ts: str, action: str, codes: list) -> None:
        view = self.dtc_log_view
        if action == "read":
            if not codes:
                view.appendPlainText(f"[{ts}] {tr('dtc.read_none')}")
                return
            view.appendPlainText(f"[{ts}] {tr('dtc.read_codes', n=len(codes))}")
            for code in codes:
                view.appendPlainText(f"    {describe(int(code), self._dtc_desc)}")
        else:
            view.appendPlainText(
                f"[{ts}] {tr('dtc.cleared', codes=codes or tr('dtc.none_word'))}"
            )

    def _save_dtc_log(self) -> None:
        stamp = time.strftime("%Y%m%d_%H%M")
        path, _filter = QFileDialog.getSaveFileName(
            self, tr("dtc.save_dialog"), f"C:/HVFR/dtc_log_{stamp}.txt",
            "Tekst (*.txt);;CSV (*.csv)",
        )
        if not path:
            return
        header = (
            f"{tr('dtc.log_header', name=__app_name__, version=__version__)}\n"
            f"{tr('common.generated', ts=time.strftime('%Y-%m-%d %H:%M:%S'))}\n"
            f"{'-' * 60}\n"
        )
        content = header + self.dtc_log_view.toPlainText() + "\n"
        try:
            with open(path, "w", encoding="utf-8") as f:
                f.write(content)
        except Exception as exc:
            self._msg(QMessageBox.Warning, "DTC", tr("common.save_error", err=exc))
            return
        self._log(tr("dtc.saved_log", path=path))
        self._msg(QMessageBox.Information, "DTC", tr("common.saved", path=path))

    def _dtc_report_text(self) -> str:
        """Human-readable DTC report (Android "Udostępnij DTC" text)."""
        lines = [
            tr("dtc.report_header", name=__app_name__, version=__version__),
            tr("common.generated", ts=time.strftime("%Y-%m-%d %H:%M:%S")),
            "-" * 60,
        ]
        if not self._dtc_read_ever:
            lines.append(tr("dtc.report_never"))
        elif not self._dtc_codes:
            lines.append(tr("dtc.report_last_read", ts=self._dtc_last_ts))
            lines.append(tr("dtc.report_none"))
        else:
            lines.append(tr("dtc.report_last_read", ts=self._dtc_last_ts))
            lines.append(tr("dtc.report_codes", n=len(self._dtc_codes)))
            for code in self._dtc_codes:
                lines.append("  " + describe(int(code), self._dtc_desc))
        return "\n".join(lines) + "\n"

    def _share_dtc_report(self) -> None:
        """Save the DTC report as .txt and copy it to the clipboard."""
        text = self._dtc_report_text()
        cb = QGuiApplication.clipboard()
        if cb is not None:
            cb.setText(text)
        stamp = time.strftime("%Y%m%d_%H%M")
        path, _filter = QFileDialog.getSaveFileName(
            self, tr("dtc.report_dialog"), f"C:/HVFR/dtc_raport_{stamp}.txt",
            "Tekst (*.txt)",
        )
        if not path:
            self._flash_status(tr("dtc.report_copied"))
            return
        try:
            with open(path, "w", encoding="utf-8") as f:
                f.write(text)
        except Exception as exc:
            self._msg(QMessageBox.Warning, tr("dtc.report_title"),
                      tr("common.save_error", err=exc))
            return
        self._log(tr("dtc.report_saved", path=path).replace("\n", " "))
        self._msg(QMessageBox.Information, tr("dtc.report_title"),
                  tr("dtc.report_saved", path=path))

    def _on_echo_toggled(self, checked: bool) -> None:
        self._prefs["echo_mode"] = bool(checked)
        self._prefs = prefs.update(**self._prefs)

    def _build_rom_tab(self) -> QWidget:
        panel = QWidget()
        vbox = QVBoxLayout(panel)

        backup_box = QGroupBox(tr("rom.box"))
        row = QHBoxLayout(backup_box)
        row.addWidget(QLabel(tr("rom.size_label")))
        self.rom_size_combo = QComboBox()
        self.rom_size_combo.addItem(tr("rom.size_auto"), userData=0)
        for kb in (256, 512, 1024):
            self.rom_size_combo.addItem(f"{kb} kB", userData=kb)
        self.rom_size_combo.setCurrentIndex(0)  # AUTO
        row.addWidget(self.rom_size_combo)
        self.rom_read_btn = QPushButton(tr("rom.read_btn"))
        self.rom_read_btn.clicked.connect(self._start_rom_read)
        row.addWidget(self.rom_read_btn)
        self.rom_cancel_btn = QPushButton(tr("common.cancel"))
        self.rom_cancel_btn.setEnabled(False)
        self.rom_cancel_btn.clicked.connect(lambda: self._worker and self._worker.request_rom_cancel())
        row.addWidget(self.rom_cancel_btn)
        self.rom_progress = QProgressBar()
        self.rom_progress.setValue(0)
        self.rom_progress.setMaximum(100)
        row.addWidget(self.rom_progress, 1)
        vbox.addWidget(backup_box)

        self.rom_status_label = QLabel(tr("rom.info"))
        vbox.addWidget(self.rom_status_label)

        flash_box = QGroupBox(tr("flash.box"))
        frow = QHBoxLayout(flash_box)
        self.flash_pick_btn = QPushButton(tr("flash.pick_btn"))
        self.flash_pick_btn.clicked.connect(self._start_flash_pick)
        frow.addWidget(self.flash_pick_btn)
        self.flash_btn = QPushButton(tr("flash.write_btn"))
        self.flash_btn.setEnabled(False)
        self.flash_btn.clicked.connect(self._start_flash_write)
        frow.addWidget(self.flash_btn)
        self.flash_progress = QProgressBar()
        self.flash_progress.setMaximum(100)
        self.flash_progress.setValue(0)
        frow.addWidget(self.flash_progress, 1)
        vbox.addWidget(flash_box)
        self.flash_status_label = QLabel(tr("flash.info"))
        self.flash_status_label.setStyleSheet("color: gray;")
        vbox.addWidget(self.flash_status_label)
        prow = QHBoxLayout()
        self.flash_probe_btn = QPushButton(tr("rom.probe_btn"))
        self.flash_probe_btn.clicked.connect(self._start_flash_probe)
        prow.addWidget(self.flash_probe_btn)
        prow.addStretch(1)
        vbox.addLayout(prow)
        rrow2 = QHBoxLayout()
        self.recover_btn = QPushButton(tr("rom.recover_btn"))
        self.recover_btn.clicked.connect(self._start_recover)
        rrow2.addWidget(self.recover_btn)
        rrow2.addStretch(1)
        vbox.addLayout(rrow2)
        vbox.addStretch(1)
        self._update_flash_button()
        return panel

    def _update_flash_button(self) -> None:
        """Flash button is armed only after a staged, validated file
        AND an active worker session."""
        self.flash_btn.setEnabled(
            self._staged_bin is not None
            and self._worker is not None
            and self._worker.isRunning()
        )

    def _start_flash_pick(self) -> None:
        """Choose a .bin anywhere -> copy to backups -> validate -> arm button."""
        path, _filter = QFileDialog.getOpenFileName(
            self, tr("flash.pick_file"), "C:/HVFR/backups", "Pliki ROM (*.bin)"
        )
        if not path:
            return
        dst = Path("C:/HVFR/backups") / Path(path).name
        try:
            dst.parent.mkdir(parents=True, exist_ok=True)
            if Path(path).resolve() != dst.resolve():
                shutil.copy2(path, dst)
            image = Path(dst).read_bytes()
        except Exception as exc:
            self.flash_status_label.setText(tr("flash.read_error", err=exc))
            self.flash_status_label.setStyleSheet("color: red;")
            return
        from ..core.flash import validate_rom_checksum
        if len(image) != 512 * 1024:
            self.flash_status_label.setText(tr("flash.bad_size", size=len(image)))
            self.flash_status_label.setStyleSheet("color: red;")
            self._staged_bin = None
            self._update_flash_button()
            return
        _stored, _computed, ok = validate_rom_checksum(image, 0x7FFF8)
        if not ok:
            self.flash_status_label.setText(tr("flash.bad_checksum"))
            self.flash_status_label.setStyleSheet("color: red;")
            self._staged_bin = None
            self._update_flash_button()
            return
        self._staged_bin = str(dst)
        name = os.path.basename(dst)
        self.flash_status_label.setText(tr("flash.staged_ok", name=name))
        self.flash_status_label.setStyleSheet("color: green; font-weight: bold;")
        self._update_flash_button()

    def _start_flash_write(self) -> None:
        if not self._worker or not self._worker.isRunning():
            self._msg(QMessageBox.Information, __app_name__, tr("conn.connect_first"))
            return
        if not self._staged_bin:
            self._msg(QMessageBox.Information, tr("flash.box"), tr("flash.stage_first"))
            return
        # re-validate the staged file right before flashing (may change on disk)
        try:
            image = Path(self._staged_bin).read_bytes()
        except Exception as exc:
            self._msg(QMessageBox.Warning, "Flash ECU", tr("flash.read_error", err=exc))
            return
        from ..core.flash import validate_rom_checksum
        if len(image) != 512 * 1024:
            self._msg(QMessageBox.Warning, "Flash ECU", tr("flash.bad_size", size=len(image)))
            return
        _stored, _computed, ok = validate_rom_checksum(image, 0x7FFF8)
        if not ok:
            self._msg(QMessageBox.Warning, "Flash ECU", tr("flash.bad_checksum"))
            return
        answer = self._ask(tr("flash.confirm_title"),
            tr("flash.confirm_text", file=os.path.basename(self._staged_bin)),
        )
        if not answer:
            return
        answer2 = self._ask(tr("flash.final_title"),
            tr("flash.final_text"),
        )
        if not answer2:
            return
        self.flash_btn.setEnabled(False)
        self.flash_progress.setValue(0)
        self._log(tr("flash.start_log", path=self._staged_bin))
        self._worker.request_flash_write(self._staged_bin)

    def _start_recover(self) -> None:
        """Emergency: enter 7B recovery and reflash the chosen full firmware."""
        path, _filter = QFileDialog.getOpenFileName(
            self, tr("flash.pick_file"), "C:/HVFR/backups", "Pliki ROM (*.bin)"
        )
        if not path:
            return
        try:
            image = Path(path).read_bytes()
        except Exception as exc:
            self._msg(QMessageBox.Warning, "Flash ECU", tr("flash.read_error", err=exc))
            return
        if len(image) != 512 * 1024:
            self._msg(QMessageBox.Warning, "Flash ECU", tr("flash.bad_size", size=len(image)))
            return
        answer = self._ask(tr("rom.recover_title"),
            tr("rom.recover_confirm", file=os.path.basename(path)),
        )
        if not answer:
            return
        if self._worker and self._worker.isRunning():
            self._worker.stop()
            self._worker.wait(3000)
            self._worker = None
        if self._sim_mode:
            from ..core.transport import MockEcuTransport
            from ..sim import VirtualECU
            transport = MockEcuTransport(VirtualECU())
            label = "SIM"
        else:
            port = self.port_combo.currentText()
            if not port or port.startswith("("):
                self._msg(QMessageBox.Warning, __app_name__, tr("conn.choose_port"))
                return
            from ..core.transport import SerialKLineTransport
            transport = SerialKLineTransport(
                port, echo=self.echo_check.isChecked()
            )
            label = port
        worker = EcuWorker(
            transport,
            echo=self.echo_check.isChecked(),
            record=False,
            db_path=self._db_path,
            label=label,
            auto_scan=False,
        )
        worker.liveUpdated.connect(self._on_live)
        worker.frameLogged.connect(self._on_frame)
        worker.stateChanged.connect(self._on_state)
        worker.dtcUpdated.connect(self._on_dtc)
        worker.dtcCleared.connect(self._on_dtc_cleared)
        worker.messageLogged.connect(self._log)
        worker.sessionLogged.connect(self._log)
        worker.romProgress.connect(self._on_rom_progress)
        worker.romFinished.connect(self._on_rom_finished)
        worker.flashProgress.connect(self._on_flash_progress)
        worker.flashFinished.connect(self._on_flash_finished)
        worker.scanProgress.connect(self.scan_progress.setValue)
        worker.scanFinished.connect(self._on_scan_finished)
        worker.probeFinished.connect(self._on_probe_finished)
        worker.supportMsg.connect(self._on_support_msg)
        worker.request_recover(path)
        self._worker = worker
        worker.start()
        self.connect_btn.setText(tr("conn.disconnect"))

    def _on_support_msg(self, text: str) -> None:
        """Procedure instructions: ROM status label (orange) + status bar."""
        self.rom_status_label.setText(text)
        self.rom_status_label.setStyleSheet("color: #b36b00; font-weight: bold;")
        self._flash_status(text, 15000)

    def _start_flash_probe(self) -> None:
        if not self._worker or not self._worker.isRunning():
            self._msg(QMessageBox.Information, __app_name__, tr("conn.connect_first"))
            return
        self.flash_probe_btn.setEnabled(False)
        self.flash_probe_btn.setText(tr("rom.probe_running"))
        self._log(tr("rom.probe_started"))
        self._worker.request_flash_probe()

    def _on_probe_finished(self, summary: str) -> None:
        self.flash_probe_btn.setEnabled(True)
        self.flash_probe_btn.setText(tr("rom.probe_btn"))
        self._msg(QMessageBox.Information, tr("rom.box_title"), summary)

    def _on_flash_progress(self, stage: str, percent: int) -> None:
        stage_keys = {
            "init write": "flash.stage_init",
            "erase": "flash.stage_erase",
            "write": "flash.stage_write",
            "post write": "flash.stage_post",
        }
        key = stage_keys.get(stage)
        stage_txt = tr(key) if key else stage
        self.flash_progress.setValue(percent)
        self.flash_status_label.setText(f"{stage_txt}... {percent}%")

    def _on_flash_finished(self, summary: str) -> None:
        self.flash_status_label.setText(summary)
        self._log(summary)
        if summary.startswith(tr("marker.flash_error")) or tr("marker.rejected") in summary:
            self._msg(QMessageBox.Warning, "Flash ECU", summary)
        else:
            self._msg(QMessageBox.Information, "Flash ECU", summary)

    def _build_dashboard(self) -> QWidget:
        panel = QWidget()
        grid = QVBoxLayout(panel)

        box = QGroupBox(tr("dash.box"))
        self._tiles_grid = QGridLayout(box)
        self.value_labels: dict[str, QLabel] = {}
        self.samples_label: QLabel | None = None
        self._rebuild_tiles()
        grid.addWidget(box)

        if HAS_PYQTGRAPH:
            pg.setConfigOptions(antialias=True)
            # black plot background like the Android live chart
            self.plot = pg.PlotWidget(
                title=tr("plot.title_dyn", w=self._chart_window), background="k"
            )
            try:
                self.plot.addLegend(labelTextColor="#ddd")
            except Exception:
                self.plot.addLegend()
            self.plot.setLabel("bottom", tr("plot.sample"))
            pi = self.plot.getPlotItem()
            for _ax_name in ("left", "bottom", "right"):
                _ax = pi.getAxis(_ax_name)
                _ax.setPen(pg.mkPen("#888"))
                _ax.setTextPen(pg.mkPen("#ddd"))
            self.rpm_curve = self.plot.plot(pen=pg.mkPen("#ff453a", width=2))
            self.ch1_curve = self.rpm_curve

            # second Y axis (pyqtgraph dual-viewbox recipe)
            self.ect_view = pg.ViewBox()
            pi.showAxis("right")  # right axis is hidden by default in PlotItem
            self.plot.scene().addItem(self.ect_view)
            axis_right = pi.getAxis("right")
            axis_right.linkToView(self.ect_view)
            self._axis_right = axis_right
            self.ect_view.setXLink(pi.vb)
            self.ch2_curve = pg.PlotCurveItem(pen=pg.mkPen("#0a84ff", width=2))

            def _update_views():
                self.ect_view.setGeometry(pi.vb.sceneBoundingRect())
                self.ect_view.linkedViewChanged(pi.vb, self.ect_view.XAxis)

            pi.vb.sigResized.connect(_update_views)
            _update_views()
            self.ect_view.addItem(self.ch2_curve)

            crow = QHBoxLayout()
            crow.addWidget(QLabel(tr("chart.ch1_label")))
            self.ch1_combo = QComboBox()
            for key, label_key in CHART_CHANNELS:
                self.ch1_combo.addItem(tr(label_key), userData=key)
            self.ch1_combo.setCurrentIndex(max(0, self.ch1_combo.findData(self._ch1_key)))
            crow.addWidget(self.ch1_combo)
            crow.addWidget(QLabel(tr("chart.window_label")))
            self.window_combo = QComboBox()
            for wv in (50, 100, 150, 300, 600):
                self.window_combo.addItem(str(wv), userData=wv)
            self.window_combo.setCurrentIndex(2)  # 150
            self.window_combo.currentIndexChanged.connect(self._on_window_changed)
            crow.addWidget(self.window_combo)
            crow.addStretch(1)
            # right-axis selector sits on the RIGHT edge of the chart, aligned
            # with the right axis it controls (Android legend layout)
            crow.addWidget(QLabel(tr("chart.ch2_label")))
            self.ch2_combo = QComboBox()
            for key, label_key in CHART_CHANNELS:
                self.ch2_combo.addItem(tr(label_key), userData=key)
            self.ch2_combo.setCurrentIndex(max(0, self.ch2_combo.findData(self._ch2_key)))
            crow.addWidget(self.ch2_combo)
            grid.addLayout(crow)
            self._apply_axis("left", self._ch1_key)
            self._apply_axis("right", self._ch2_key)
            self._update_legend()
            self.ch1_combo.currentIndexChanged.connect(self._on_ch1_changed)
            self.ch2_combo.currentIndexChanged.connect(self._on_ch2_changed)

            grid.addWidget(self.plot, 1)
            self.plot.setMinimumHeight(300)

            # live controls bar (hidden during replay - the replay bar replaces
            # it). Like Android there are NO frame-step arrows in live mode.
            self.live_bar = QWidget()
            lrow = QHBoxLayout(self.live_bar)
            lrow.setContentsMargins(0, 0, 0, 0)
            lrow.addWidget(QLabel(tr("chart.buffer_label")))
            self.live_scroll = QScrollBar(Qt.Horizontal)
            self._flatten_scrollbar(self.live_scroll)
            self.live_scroll.setEnabled(False)
            self.live_scroll.setRange(0, 0)
            self.live_scroll.valueChanged.connect(self._on_live_scroll)
            lrow.addWidget(self.live_scroll, 1)
            self.live_pause_btn = QPushButton(tr("chart.pause_btn"))
            self.live_pause_btn.setToolTip(tr("chart.pause_tip"))
            self.live_pause_btn.clicked.connect(self._toggle_live_pause)
            lrow.addWidget(self.live_pause_btn)
            self.live_btn = QPushButton(tr("chart.live_btn"))
            self.live_btn.setEnabled(False)
            self.live_btn.clicked.connect(self._return_to_live)
            lrow.addWidget(self.live_btn)
            grid.addWidget(self.live_bar)
        else:
            self.plot = None
            grid.addWidget(QLabel(tr("dash.no_pyqtgraph")))

        # replay controls (shown during replay; replaces the live bar):
        # [◀ step] [seek bar] [▶ step] [⏸ Pauza / ▶ Wznów] [⏹ Zakończ]
        # The native scroll-bar arrow buttons are hidden; the big step arrows
        # sit right at the two ends of the seek bar and - like Android - are
        # visible ONLY while replay is paused (or after it reaches the end).
        self.replay_bar = QWidget()
        rrow = QHBoxLayout(self.replay_bar)
        rrow.setContentsMargins(0, 0, 0, 0)
        self.replay_prev_btn = QPushButton(tr("chart.step_prev"))
        self.replay_prev_btn.setToolTip(tr("chart.step_prev_tip"))
        self._style_step_button(self.replay_prev_btn)
        self.replay_prev_btn.clicked.connect(lambda: self._replay_step(-1))
        rrow.addWidget(self.replay_prev_btn)
        self.replay_scroll = QScrollBar(Qt.Horizontal)
        self._flatten_scrollbar(self.replay_scroll)
        self.replay_scroll.setEnabled(False)
        self.replay_bar.setVisible(False)
        self.replay_scroll.setRange(0, 0)
        self.replay_scroll.valueChanged.connect(self._replay_seek)
        rrow.addWidget(self.replay_scroll, 1)
        self.replay_next_btn = QPushButton(tr("chart.step_next"))
        self.replay_next_btn.setToolTip(tr("chart.step_next_tip"))
        self._style_step_button(self.replay_next_btn)
        self.replay_next_btn.clicked.connect(lambda: self._replay_step(1))
        rrow.addWidget(self.replay_next_btn)
        self.replay_pause_btn = QPushButton(tr("replay.pause"))
        self.replay_pause_btn.setEnabled(False)
        self.replay_pause_btn.clicked.connect(self._replay_pause_resume)
        rrow.addWidget(self.replay_pause_btn)
        self.replay_stop_btn = QPushButton(tr("replay.stop"))
        self.replay_stop_btn.setEnabled(False)
        self.replay_stop_btn.clicked.connect(self._replay_stop)
        rrow.addWidget(self.replay_stop_btn)
        self._set_replay_steps_visible(False)
        grid.addWidget(self.replay_bar)
        self.replay_bar.setVisible(False)
        return panel

    @staticmethod
    def _style_step_button(btn: QPushButton) -> None:
        """Frame-step buttons (◀ ▶) at the ends of the seek bar."""
        btn.setFixedSize(46, 32)
        btn.setStyleSheet(
            "QPushButton { font-size: 12pt; font-weight: bold; padding: 0px 6px; }"
        )

    @staticmethod
    def _flatten_scrollbar(sb: QScrollBar) -> None:
        """Hide the native scroll-bar arrow buttons (sub-line / add-line).

        Without this the bar shows tiny built-in arrows at both ends next to
        our own frame-step arrows. The style keeps a clean rounded track with
        a visible handle only.
        """
        sb.setStyleSheet(
            "QScrollBar:horizontal { height: 18px; margin: 0px; border: none;"
            " background: #2a2a2a; border-radius: 6px; }"
            "QScrollBar::handle:horizontal { background: #0a84ff;"
            " min-width: 28px; border-radius: 6px; }"
            "QScrollBar::add-line:horizontal, QScrollBar::sub-line:horizontal {"
            " width: 0px; height: 0px; border: none; background: none; }"
            "QScrollBar::add-page:horizontal, QScrollBar::sub-page:horizontal {"
            " background: none; }"
        )

    def _set_replay_steps_visible(self, visible: bool) -> None:
        """Show/hide replay frame-step arrows (only while paused, like Android)."""
        for btn in (self.replay_prev_btn, self.replay_next_btn):
            btn.setVisible(bool(visible))
            btn.setEnabled(bool(visible))

    def _rebuild_tiles(self) -> None:
        """(Re)build the dashboard value tiles from the selected live cells
        (max 8). The "Próbki" counter is always shown after them."""
        while self._tiles_grid.count():
            item = self._tiles_grid.takeAt(0)
            widget = item.widget()
            if widget is not None:
                widget.deleteLater()
        self.value_labels = {}
        self.samples_label = None
        keys = live_cells.enabled(self._prefs.get("live_cells", live_cells.DEFAULT))
        for i, key in enumerate(keys):
            row_i, col_i = divmod(i, 3)
            name = QLabel(f"{tr(live_cells.label_key(key))}:")
            value = QLabel(live_cells.DASH)
            value.setAlignment(Qt.AlignRight | Qt.AlignVCenter)
            value.setStyleSheet("font-weight: bold; font-size: 14pt;")
            unit_text = live_cells.UNITS.get(key, "")
            if key == "rpm":
                unit_text = tr("unit.rpm")
            unit_lbl = QLabel(unit_text)
            self._tiles_grid.addWidget(name, row_i, col_i * 3)
            self._tiles_grid.addWidget(value, row_i, col_i * 3 + 1)
            self._tiles_grid.addWidget(unit_lbl, row_i, col_i * 3 + 2)
            self.value_labels[live_cells.SAMPLE_KEYS[key]] = value
        # samples counter: always visible after the selected values
        i = len(keys)
        row_i, col_i = divmod(i, 3)
        name = QLabel(f"{tr('live.samples')}:")
        self.samples_label = QLabel("0")
        self.samples_label.setAlignment(Qt.AlignRight | Qt.AlignVCenter)
        self.samples_label.setStyleSheet("font-weight: bold; font-size: 14pt;")
        self._tiles_grid.addWidget(name, row_i, col_i * 3)
        self._tiles_grid.addWidget(self.samples_label, row_i, col_i * 3 + 1)

    def _build_scanner_tab(self) -> QWidget:
        panel = QWidget()
        vbox = QVBoxLayout(panel)
        row = QHBoxLayout()
        self.scan_btn = QPushButton(tr("scanner.btn"))
        self.scan_btn.clicked.connect(self._start_scan)
        row.addWidget(self.scan_btn)
        self.scan_save_btn = QPushButton(tr("dtc.save_btn"))
        self.scan_save_btn.clicked.connect(self._save_scan_result)
        row.addWidget(self.scan_save_btn)
        self.scan_progress = QProgressBar()
        self.scan_progress.setMaximum(100)
        row.addWidget(self.scan_progress, 1)
        vbox.addLayout(row)
        self.scan_view = QPlainTextEdit()
        self.scan_view.setReadOnly(True)
        self.scan_view.setMaximumBlockCount(LOG_LIMIT)
        vbox.addWidget(self.scan_view)
        return panel

    def _save_scan_result(self) -> None:
        content = self.scan_view.toPlainText()
        if not content.strip():
            self._msg(QMessageBox.Information, tr("scanner.box_title"), tr("scanner.empty"))
            return
        stamp = time.strftime("%Y%m%d_%H%M")
        default = f"C:/HVFR/scans/scan_wynik_{stamp}.txt"
        if getattr(self, "_last_scan_base", ""):
            default = self._last_scan_base + "_zapis.txt"
        path, _filter = QFileDialog.getSaveFileName(
            self, tr("scanner.save_dialog"), default, "Tekst (*.txt);;JSON (*.json)"
        )
        if not path:
            return
        header = (
            f"{tr('scanner.result_header', name=__app_name__, version=__version__)}\n"
            f"{tr('common.generated', ts=time.strftime('%Y-%m-%d %H:%M:%S'))}\n"
            f"{'-' * 60}\n"
        )
        try:
            with open(path, "w", encoding="utf-8") as f:
                f.write(header + content + "\n")
        except Exception as exc:
            self._msg(QMessageBox.Warning, tr("scanner.box_title"), tr("common.save_error", err=exc))
            return
        self._log(tr("scanner.saved_log", path=path))
        self._msg(QMessageBox.Information, tr("scanner.box_title"), tr("common.saved", path=path))

    def _build_history_tab(self) -> QWidget:
        panel = QWidget()
        vbox = QVBoxLayout(panel)
        row = QHBoxLayout()
        self.hist_refresh_btn = QPushButton(tr("conn.refresh"))
        self.hist_refresh_btn.clicked.connect(self._refresh_history)
        row.addWidget(self.hist_refresh_btn)
        self.hist_support_btn = QPushButton(tr("hist.support_btn"))
        self.hist_support_btn.clicked.connect(self._export_support_package)
        row.addWidget(self.hist_support_btn)
        row.addStretch(1)
        vbox.addLayout(row)
        # inline session history (same content as the former "Historia sesji"
        # window, shown directly where the plain session list used to be)
        self.hist_panel = HistoryPanel(
            lambda: self._db_path,
            on_replay=self._hist_replay,
            on_summary=self._hist_summary,
            on_open_log=lambda sid: self._open_app_log(sid),
            on_share_session=self._hist_share_session,
            on_share_full_log=self._hist_share_full_log,
            on_delete=self._hist_delete,
            on_import=self._import_session_file,
            embedded=True,
            parent=panel,
        )
        vbox.addWidget(self.hist_panel, 1)
        self.hist_db_label = QLabel(tr("hist.db_label", path=self._db_path))
        self.hist_db_label.setStyleSheet("color: gray;")
        vbox.addWidget(self.hist_db_label)
        return panel

    def _build_log_panel(self) -> QWidget:
        box = QGroupBox(tr("log.box"))
        vbox = QVBoxLayout(box)
        row = QHBoxLayout()
        self.log_save_btn = QPushButton(tr("log.save_btn"))
        self.log_save_btn.clicked.connect(self._save_log)
        row.addWidget(self.log_save_btn)
        self.log_clear_btn = QPushButton(tr("log.clear_btn"))
        self.log_clear_btn.clicked.connect(lambda: self.log_view.clear())
        row.addWidget(self.log_clear_btn)
        self.log_diag_btn = QPushButton(tr("log.diag_btn"))
        self.log_diag_btn.clicked.connect(lambda: self._open_app_log())
        row.addWidget(self.log_diag_btn)
        row.addStretch(1)
        vbox.addLayout(row)
        self.log_view = QPlainTextEdit()
        self.log_view.setReadOnly(True)
        self.log_view.setTextInteractionFlags(
            Qt.TextSelectableByMouse | Qt.TextSelectableByKeyboard
        )
        self.log_view.setMaximumBlockCount(LOG_LIMIT)
        vbox.addWidget(self.log_view)
        return box

    def _save_log(self) -> None:
        """Save the visible frame/event log to a text file."""
        stamp = time.strftime("%Y%m%d_%H%M")
        default = str(Path.home() / f"hvfr_log_{stamp}.txt")
        path, _filter = QFileDialog.getSaveFileName(
            self, tr("log.save_dialog"), default, "Tekst (*.txt)"
        )
        if not path:
            return
        header = (
            f"{tr('log.log_header', name=__app_name__, version=__version__)}\n"
            f"{tr('common.generated', ts=time.strftime('%Y-%m-%d %H:%M:%S'))}\n"
            f"{'-' * 60}\n"
        )
        try:
            with open(path, "w", encoding="utf-8") as f:
                f.write(header + self.log_view.toPlainText() + "\n")
        except Exception as exc:
            self._msg(QMessageBox.Warning, tr("log.box"), tr("common.save_error", err=exc))
            return
        self._log(tr("log.saved_log", path=path))
        self._msg(QMessageBox.Information, tr("log.box"), tr("common.saved", path=path))

    # -- connection --------------------------------------------------------
    def _refresh_ports(self) -> None:
        self.port_combo.clear()
        self.port_combo.addItem(tr("conn.port_sim"))  # SIM zawsze dostepny
        if self._sim_mode:
            return
        try:
            from ..core.transport import list_ports
            ports = list_ports()
        except Exception as exc:
            self._log(tr("conn.ports_error", err=exc))
            ports = []
        if not ports:
            self.port_combo.addItem(tr("conn.no_ports"))
        for p in ports:
            self.port_combo.addItem(p)
        # przy portach -> pierwszy port; bez portow -> SYMULATOR (najblizsze
        # uzyteczne polaczenie: klik Połącz = virtualny ECU, bez kabla)
        self.port_combo.setCurrentIndex(1 if ports else 0)

    def _toggle_connection(self) -> None:
        if self._replay_timer is not None:
            self._replay_stop()
        if self._worker and self._worker.isRunning():
            self._worker.stop()
            self._worker.wait(3000)
            self._worker = None
            self.connect_btn.setText(tr("conn.connect"))
            return
        port = self.port_combo.currentText()
        echo = self.echo_check.isChecked()
        use_sim = self._sim_mode or port == tr("conn.port_sim")
        if use_sim:
            from ..core.transport import MockEcuTransport
            from ..sim import VirtualECU
            transport = MockEcuTransport(VirtualECU())
            label = "SIM"
        else:
            if not port or port.startswith("("):
                self._msg(QMessageBox.Warning, __app_name__, tr("conn.choose_port"))
                return
            from ..core.transport import SerialKLineTransport
            transport = SerialKLineTransport(port, echo=echo)
            label = port
        worker = EcuWorker(
            transport,
            echo=echo,
            record=not use_sim and bool(self._prefs.get("save_sessions", True)),
            db_path=self._db_path,
            label=label,
            auto_scan=not use_sim,
            save_logs=bool(self._prefs.get("save_logs", True)),
            autoconnect=bool(self._prefs.get("autoconnect", True)) and not use_sim,
            app_log=self._app_log,
        )
        worker.liveUpdated.connect(self._on_live)
        worker.frameLogged.connect(self._on_frame)
        worker.stateChanged.connect(self._on_state)
        worker.dtcUpdated.connect(self._on_dtc)
        worker.dtcCleared.connect(self._on_dtc_cleared)
        worker.messageLogged.connect(self._log)
        worker.sessionLogged.connect(self._log)
        worker.fullLogSaved.connect(
            lambda p: self._log(tr("fulllog.saved_log", path=p))
        )
        worker.romProgress.connect(self._on_rom_progress)
        worker.romFinished.connect(self._on_rom_finished)
        worker.flashProgress.connect(self._on_flash_progress)
        worker.flashFinished.connect(self._on_flash_finished)
        worker.scanProgress.connect(self.scan_progress.setValue)
        worker.scanFinished.connect(self._on_scan_finished)
        worker.probeFinished.connect(self._on_probe_finished)
        worker.supportMsg.connect(self._on_support_msg)
        self._worker = worker
        worker.start()
        self.connect_btn.setText(tr("conn.connecting_btn"))

    def _confirm_clear_dtc(self) -> None:
        if not self._worker or not self._worker.isRunning():
            self._msg(QMessageBox.Information, __app_name__, tr("conn.connect_first"))
            return
        answer = self._ask(tr("dtc.clear_confirm_title"),
            tr("dtc.clear_confirm_text"),
        )
        if answer:
            self._worker.request_dtc_clear()

    # -- ROM ---------------------------------------------------------------
    def _start_rom_read(self) -> None:
        if not self._worker or not self._worker.isRunning():
            self._msg(QMessageBox.Information, __app_name__, tr("conn.connect_first"))
            return
        size_kb = self.rom_size_combo.currentData() or 0
        stamp = time.strftime("%Y%m%d_%H%M")
        rom_label = f"{size_kb}k" if size_kb else "AUTO"
        default_path = f"C:/HVFR/backups/ROM_{rom_label}_{stamp}.bin"
        path, _filter = QFileDialog.getSaveFileName(
            self, tr("rom.save_dialog"), default_path, tr("rom.rom_files")
        )
        if not path:
            return
        self.rom_read_btn.setEnabled(False)
        self.rom_cancel_btn.setEnabled(True)
        self.rom_progress.setValue(0)
        if size_kb:
            self._log(tr("rom.start_log", kb=size_kb, path=path))
        else:
            self._log(tr("rom.start_log_auto", path=path))
        self._worker.request_rom_read(path, size_kb, auto_size=(size_kb == 0))

    def _on_rom_progress(self, percent: int, done: int, total: int, eta: int) -> None:
        """Live read progress: bytes + percent + ETA min/s + est. clock time."""
        self.rom_progress.setValue(percent)
        done_s = f"{done:,}".replace(",", " ")
        total_s = f"{total:,}".replace(",", " ")
        eta_s = f"{eta // 60} min {eta % 60:02d} s"
        end_s = time.strftime("%H:%M:%S", time.localtime(time.time() + eta))
        self.rom_status_label.setText(tr("rom.reading_progress",
                                         done=done_s, total=total_s, pct=percent,
                                         eta=eta_s, end=end_s))
        self.rom_status_label.setStyleSheet("color: #1c6dd0; font-weight: bold;")

    def _on_rom_finished(self, summary: str) -> None:
        self.rom_read_btn.setEnabled(True)
        self.rom_cancel_btn.setEnabled(False)
        self.rom_status_label.setText(summary)
        self._update_flash_button()  # fresh backup -> write button may activate
        self._log(summary)
        if summary.startswith(tr("marker.rom_error")) or tr("marker.badsum") in summary:
            self._msg(QMessageBox.Warning, tr("rom.box_title"), summary)
        elif tr("marker.aborted") in summary:
            self._msg(QMessageBox.Information, tr("rom.box_title"), summary)
        else:
            self._msg(QMessageBox.Information, tr("rom.box_title"), tr("rom.done") + summary)

    # -- scanner -----------------------------------------------------------
    def _start_scan(self) -> None:
        if not self._worker or not self._worker.isRunning():
            self._msg(QMessageBox.Information, __app_name__, tr("conn.connect_first"))
            return
        if self._sim_mode:
            self._msg(QMessageBox.Information, tr("scanner.box_title"), tr("scanner.sim_only"))
            return
        stamp = time.strftime("%Y%m%d_%H%M")
        default = f"C:/HVFR/scans/scan_{stamp}"
        base, _filter = QFileDialog.getSaveFileName(
            self, tr("scanner.save_dialog"), default, "JSON (*.json)"
        )
        if not base:
            return
        self.scan_btn.setEnabled(False)
        self.scan_progress.setValue(0)
        self.scan_view.clear()
        self._worker.request_table_scan(base)

    def _on_scan_finished(self, summary: str) -> None:
        self.scan_btn.setEnabled(True)
        self._log(summary)
        base = summary.split("-> ")[-1].split(" /")[0] if "-> " in summary else ""
        if base and os.path.exists(base + ".txt"):
            self._last_scan_base = base
            self.scan_view.setPlainText(Path(base + ".txt").read_text(encoding="utf-8"))
        else:
            self.scan_view.setPlainText(summary)

    # -- history -----------------------------------------------------------
    def _refresh_history(self) -> None:
        """Refresh the inline session history panel (History tab)."""
        self.hist_panel.refresh()
        self.hist_db_label.setText(tr("hist.db_label", path=self._db_path))

    def _export_support_package(self) -> None:
        """One-click ZIP with everything the author needs to add model support."""
        stamp = time.strftime("%Y%m%d_%H%M")
        default = str(Path.home() / f"hvfr_pakiet_{stamp}.zip")
        path, _filter = QFileDialog.getSaveFileName(
            self, tr("hist.support_dialog"), default, "ZIP (*.zip)"
        )
        if not path:
            return
        try:
            from ..core.support import build_support_package
            base = Path(self._db_path).parent
            result = build_support_package(
                self._db_path, path, __version__,
                scans_dir=base / "scans", frames_dir=base,
            )
        except Exception as exc:
            self._msg(QMessageBox.Warning, tr("hist.support_title"), tr("common.error", err=exc))
            return
        self._log(tr("hist.supported_log", path=path))
        self._msg(QMessageBox.Information, tr("hist.support_title"),
            tr("hist.support_done", path=result["path"], s=result["sessions"],
               n=result["samples"], sc=result["scans"], fr=result["frames"]),
        )

    def _import_session_file(self) -> str | None:
        """Import a .hvfr session file; returns the status message (or None)."""
        path, _filter = QFileDialog.getOpenFileName(
            self, tr("hist.import_dialog"), str(Path.home()), tr("hist.files_filter")
        )
        if not path:
            return None
        try:
            from ..core.storage import SessionStore
            store = SessionStore(self._db_path)
            result = store.import_session_file(path)
            store.close()
        except Exception as exc:
            return tr("hist.imported_fail", err=exc)
        self._refresh_history()
        self._log(tr("hist.imported_log", path=path))
        try:
            self._app_log.log("HIST", f"Zaimportowano sesję #{result['session_id']} ({result['samples']} próbek)")
        except Exception:
            pass
        return tr("hist.imported_session", id=result["session_id"], n=result["samples"])

    def _import_session(self) -> None:
        """Import a .hvfr session file as a new replayable session."""
        msg = self._import_session_file()
        if msg:
            self._msg(QMessageBox.Information, tr("hist.import_title"), msg)

    # -- session history actions (inline panel in the History tab) ----------
    def _hist_replay(self, sid: int) -> None:
        if self._worker and self._worker.isRunning():
            self.hist_panel.set_message(tr("hist.replay_stop_first"), error=True)
            return
        self._replay_start(sid)

    def _hist_summary(self, sid: int) -> None:
        try:
            from ..core.storage import SessionStore
            store = SessionStore(self._db_path)
            meta = store.get_session(sid)
            samples = store.get_samples(sid) if meta is not None else []
            store.close()
        except Exception:
            meta, samples = None, []
        if meta is None:
            self.hist_panel.set_message(tr("hist.load_fail", id=sid), error=True)
            return
        SummaryDialog(meta, samples, parent=self).exec()

    def _hist_share_session(self, sid: int) -> str | None:
        stamp = time.strftime("%Y%m%d_%H%M")
        default = str(Path.home() / f"hvfr_sesja_{sid}_{stamp}.hvfr")
        path, _filter = QFileDialog.getSaveFileName(
            self, tr("hist.share_session_dialog"), default, tr("hist.files_filter")
        )
        if not path:
            return None
        try:
            from ..core.storage import SessionStore
            store = SessionStore(self._db_path)
            store.export_session_file(sid, path)
            store.close()
        except Exception as exc:
            return tr("hist.share_fail", err=exc)
        cb = QGuiApplication.clipboard()
        if cb is not None:
            cb.setText(path)
        self._log(tr("hist.exported_log", path=path))
        try:
            self._app_log.log("HIST", f"Udostępniono sesję #{sid}: {path}")
        except Exception:
            pass
        return tr("hist.share_session_done", id=sid, path=path)

    def _hist_share_full_log(self, sid: int) -> str | None:
        try:
            from ..core.storage import SessionStore
            store = SessionStore(self._db_path)
            meta = store.get_session(sid)
            if meta is None:
                store.close()
                return tr("hist.full_log_fail")
            samples = store.get_samples(sid)
            events = store.get_dtc_events(sid)
            store.close()
            content = full_log.build_full_log(
                meta, samples, events, app_version=__version__
            )
        except Exception:
            return tr("hist.full_log_fail")
        stamp = time.strftime("%Y%m%d_%H%M")
        default = str(Path.home() / f"hvfr_log_{sid}_{stamp}.txt")
        path, _filter = QFileDialog.getSaveFileName(
            self, tr("hist.share_full_log_dialog"), default, "Tekst (*.txt)"
        )
        if not path:
            return None
        try:
            Path(path).write_text(content, encoding="utf-8")
        except Exception as exc:
            return tr("hist.share_fail", err=exc)
        cb = QGuiApplication.clipboard()
        if cb is not None:
            cb.setText(path)
        try:
            self._app_log.log("HIST", f"Pełny log sesji #{sid}: {path}")
        except Exception:
            pass
        return tr("hist.share_full_log_done", id=sid, path=path)

    def _hist_delete(self, sid: int) -> str | None:
        if self._replay_sid == sid:
            self._replay_stop()
        ok = False
        try:
            from ..core.storage import SessionStore
            store = SessionStore(self._db_path)
            ok = store.delete_session(sid)
            store.close()
        except Exception:
            ok = False
        if ok:
            folder = full_log.logs_dir(self._db_path)
            for name in (full_log.log_file_name(sid),
                         app_log.session_comm_file_name(sid)):
                try:
                    (folder / name).unlink()
                except OSError:
                    pass
        try:
            self._app_log.log("HIST", f"Usuwanie sesji #{sid}: ok={ok}")
        except Exception:
            pass
        self._refresh_history()
        return tr("hist.deleted", id=sid) if ok else tr("hist.delete_fail", id=sid)

    # -- replay (odtwarzanie zapisanej sesji) ------------------------------
    def _smooth_series(self, vals, window: int = 5) -> list:
        """Centered moving average — wygładza schodki wolno zmiennych kanałów."""
        vals = list(vals)
        if len(vals) < 3 or window < 2:
            return vals
        half = window // 2
        out = []
        for i in range(len(vals)):
            lo = max(0, i - half)
            hi = min(len(vals), i + half + 1)
            out.append(sum(vals[lo:hi]) / (hi - lo))
        return out

    def _render_chart(self, end: int, wall_now: float | None = None) -> None:
        """Render live chart window; wall_now = płynny przesuw (time-based)."""
        buf = list(self._live_buf)
        end = max(0, min(end, len(buf)))
        lo = max(0, end - self._chart_window)
        seg = buf[lo:end]
        xs = list(range(lo - end, 0))
        if wall_now is not None and len(seg) >= 2:
            # oś X = czas wstecz w sekundach (0 = teraz): skala stała, krzywa płynie
            walls = [s.get("_wall", 0.0) for s in seg]
            dts = [b - a for a, b in zip(walls, walls[1:]) if b > a]
            dts.sort()
            dt = dts[len(dts) // 2] if dts else 0.1  # mediana: odporna na jitter
            dt = max(0.02, min(dt, 2.0))
            xs = [(w - wall_now) / dt for w in walls]
        ch1raw = [s.get(self._ch1_key, 0) or 0 for s in seg]
        ch2raw = [s.get(self._ch2_key, 0) or 0 for s in seg]
        ch1 = self._smooth_series(ch1raw, _smooth_for(self._ch1_key))
        ch2 = self._smooth_series(ch2raw, _smooth_for(self._ch2_key))
        if self.plot is not None:
            self.ch1_curve.setData(xs, ch1)
            self.ch2_curve.setData(xs, ch2)
            # stała skala: liczba próbek wstecz (0 = najnowsza) — w obu trybach
            self.plot.getPlotItem().setXRange(-self._chart_window, 0, padding=0)
            self.plot.getPlotItem().getAxis("bottom").setLabel(tr("chart.samples_axis"))
            yr = CH2_YRANGE.get(self._ch1_key)
            if yr:
                self.plot.getPlotItem().setYRange(yr[0], yr[1], padding=0)
        self.live_scroll.blockSignals(True)
        self.live_scroll.setRange(0, max(0, len(buf) - self._chart_window))
        if self._chart_follow and self._view_end is None:
            self.live_scroll.setValue(max(0, len(buf) - self._chart_window))
        else:
            self.live_scroll.setValue(max(0, end - self._chart_window))
        self.live_scroll.blockSignals(False)
        self.live_scroll.setEnabled(len(buf) > self._chart_window)

    def _on_live_scroll(self, value: int) -> None:
        """User dragged the live scrollbar: show an older window."""
        total = len(self._live_buf)
        if total == 0:
            return
        end = min(value + self._chart_window, total)
        end = max(1, end)
        follow = end >= total
        if follow != self._chart_follow:
            self._chart_follow = follow
            self.live_btn.setEnabled(not follow)
            self._paused = not follow  # ruszenie suwakiem = pauza ekranu
            if hasattr(self, "live_pause_btn"):
                self.live_pause_btn.setText(
                    tr("chart.resume_btn") if not follow else tr("chart.pause_btn")
                )
        if follow:
            self._view_end = None
            self._render_chart(total)
        else:
            self._view_end = end
            self._render_chart(end)
        # kafelki pokazuja probe, na ktora patrzy wykres
        self._set_tiles(self._live_buf[end - 1])
        if self.samples_label is not None:
            self.samples_label.setText(f"{end}/{total}" if not follow else str(total))

    def _return_to_live(self) -> None:
        self._paused = False  # LIVE = wznowienie
        self._chart_follow = True
        self._view_end = None
        self.live_btn.setEnabled(False)
        if hasattr(self, "live_pause_btn"):
            self.live_pause_btn.setText(tr("chart.pause_btn"))
        self._render_chart(len(self._live_buf))
        if self._live_buf:
            self._set_tiles(self._live_buf[-1])
            if self.samples_label is not None:
                self.samples_label.setText(str(len(self._live_buf)))

    # -- live chart parity (port of Android LiveCells/ChartCurve) ----------
    def _toggle_live_pause(self) -> None:
        """Freeze/resume the live chart; recording keeps running."""
        if self._replay_sid is not None:
            self._replay_pause_resume()
            return
        if self.plot is None:
            return
        if self._paused:
            self._return_to_live()
            return
        self._paused = True
        self._chart_follow = False
        self._view_end = len(self._live_buf)
        self.live_btn.setEnabled(True)
        self.live_pause_btn.setText(tr("chart.resume_btn"))
        if self._view_end:
            self._render_chart(self._view_end)

    def _axis_label(self, key: str) -> str:
        label = tr(CHART_LABELS.get(key, "dash.rpm"))
        unit = CHART_UNITS.get(key, "")
        return f"{label} [{unit}]" if unit else label

    def _apply_axis(self, side: str, key: str) -> None:
        if self.plot is None:
            return
        pi = self.plot.getPlotItem()
        axis = pi.getAxis("left" if side == "left" else "right")
        if side == "left" and key == "rpm":
            axis.setLabel(tr("chart.rpm_axis"))
        else:
            axis.setLabel(self._axis_label(key))
        axis.setTicks(CH2_TICKS.get(key))
        yr = CH2_YRANGE.get(key)
        if side == "left":
            if yr:
                pi.setYRange(yr[0], yr[1], padding=0)
            else:
                pi.vb.enableAutoRange(y=True)
        else:
            if yr:
                self.ect_view.setYRange(yr[0], yr[1], padding=0)
            else:
                self.ect_view.enableAutoRange(y=True)

    def _update_legend(self) -> None:
        if self.plot is None:
            return
        leg = self.plot.getPlotItem().legend
        if leg is None:
            return
        for item in (self.ch1_curve, self.ch2_curve):
            try:
                leg.removeItem(item)
            except Exception:
                pass
        try:
            leg.addItem(self.ch1_curve, self._axis_label(self._ch1_key))
            leg.addItem(self.ch2_curve, self._axis_label(self._ch2_key))
        except Exception:
            pass

    def _refresh_chart_view(self) -> None:
        if self._replay_samples:
            self._replay_show(self._replay_idx)
        elif self._paused and self._view_end is not None:
            self._render_chart(self._view_end)
        else:
            self._render_chart(len(self._live_buf))

    def _on_ch1_changed(self, index: int) -> None:
        key = self.ch1_combo.itemData(index)
        if not key or key == self._ch1_key:
            return
        self._ch1_key = str(key)
        self._prefs = prefs.update(chart_left_metric=self._ch1_key)
        self._apply_axis("left", self._ch1_key)
        self._update_legend()
        self._refresh_chart_view()

    def _on_ch2_changed(self, index: int) -> None:
        key = self.ch2_combo.itemData(index)
        if not key:
            return
        self._ch2_key = str(key)
        self._prefs = prefs.update(chart_right_metric=self._ch2_key)
        self._apply_axis("right", self._ch2_key)
        self._update_legend()
        self._refresh_chart_view()

    def _on_window_changed(self, index: int) -> None:
        """Chart window size changed (samples)."""
        w = self.window_combo.itemData(index)
        if w:
            self._chart_window = int(w)
            if self.plot is not None:
                self.plot.setTitle(tr("plot.title_dyn", w=self._chart_window))
        if self._replay_samples:
            self._replay_show(self._replay_idx)
        else:
            self._render_chart(len(self._live_buf))

    def _replay_clear_charts(self) -> None:
        """Empty charts + dash tiles (pre-replay / post-stop state)."""
        if self.plot is not None:
            self.rpm_curve.setData([])
            self.ch2_curve.setData([])
        for lbl in self.value_labels.values():
            lbl.setText("—")
        if self.samples_label is not None:
            self.samples_label.setText(str(len(self._live_buf)))

    def _replay_start(self, session_id: int | None = None) -> None:
        if self._worker and self._worker.isRunning():
            self._msg(QMessageBox.Information, tr("replay.box_title"), tr("replay.disconnect_first"))
            return
        if session_id is None:
            session_id = self.hist_panel.selected_sid
        if session_id is None:
            self._msg(QMessageBox.Information, tr("replay.box_title"), tr("replay.select_session"))
            return
        try:
            from ..core.storage import SessionStore
            store = SessionStore(self._db_path)
            samples = store.get_samples(session_id)
            store.close()
        except Exception as exc:
            self._msg(QMessageBox.Warning, tr("replay.box_title"), tr("common.error", err=exc))
            return
        if len(samples) < 2:
            self._msg(QMessageBox.Information, tr("replay.box_title"), tr("replay.too_few"))
            return

        diffs = [b["ts"] - a["ts"] for a, b in zip(samples, samples[1:]) if b["ts"] > a["ts"]]
        diffs.sort()
        dt = diffs[len(diffs) // 2] if diffs else 0.2
        dt = max(0.05, min(dt, 1.0))

        self._replay_clear_charts()
        self._replay_samples = samples
        self._replay_rpm = [s.get("rpm", 0) or 0 for s in samples]
        self._replay_ect = [s.get("ect_c", 0) or 0 for s in samples]
        self._replay_idx = 0
        self._replay_sid = session_id
        self._replay_dt = int(dt * 1000)
        self._replay_timer = QTimer(self)
        self._replay_timer.setInterval(self._replay_dt)
        self._replay_timer.timeout.connect(self._replay_tick)
        self._replay_timer.start()
        self._replay_paused = False
        self.replay_pause_btn.setText(tr("replay.pause"))
        self.replay_scroll.blockSignals(True)
        self.replay_scroll.setRange(0, len(samples))
        self.replay_scroll.setValue(0)
        self.replay_scroll.blockSignals(False)
        if hasattr(self, "live_bar"):
            self.live_bar.setVisible(False)
        self.replay_bar.setVisible(True)
        self.replay_pause_btn.setVisible(True)
        self.replay_scroll.setEnabled(True)
        self.replay_pause_btn.setEnabled(True)
        self.replay_stop_btn.setEnabled(True)
        self._set_replay_steps_visible(False)  # playing: arrows hidden
        self.tabs.setCurrentIndex(0)  # dashboard
        self._flash_status(
            tr("replay.status", sid=session_id, idx=0, n=len(samples))
        )

    def _replay_tick(self) -> None:
        if self._replay_idx >= len(self._replay_samples):
            self._replay_finish()
            return
        data = self._replay_samples[self._replay_idx]
        self._replay_idx += 1
        self.replay_scroll.blockSignals(True)
        self.replay_scroll.setValue(self._replay_idx)
        self.replay_scroll.blockSignals(False)
        self._replay_show(self._replay_idx)
        if self._replay_idx >= len(self._replay_samples):
            self._replay_finish()  # last sample just played
            return
        self._flash_status(
            tr(
                "replay.status_tick",
                sid=self._replay_sid, idx=self._replay_idx, n=len(self._replay_samples),
            )
        )

    def _replay_stop(self) -> None:
        if self._replay_timer is not None:
            self._replay_timer.stop()
            self._replay_timer = None
        self._replay_paused = False
        self.replay_pause_btn.setText(tr("replay.pause"))
        self.replay_pause_btn.setEnabled(False)
        self._set_replay_steps_visible(False)
        self.replay_stop_btn.setEnabled(False)
        self.replay_scroll.setEnabled(False)
        self.replay_bar.setVisible(False)
        if hasattr(self, "live_bar"):
            self.live_bar.setVisible(True)
        self.replay_scroll.blockSignals(True)
        self.replay_scroll.setRange(0, 0)
        self.replay_scroll.blockSignals(False)
        n = self._replay_idx
        self._replay_samples = []
        self._replay_rpm = []
        self._replay_ect = []
        self._replay_idx = 0
        self._replay_sid = None
        if n:
            self._flash_status(tr("replay.stopped", n=n))
        self._replay_clear_charts()
        self._render_chart(len(self._live_buf))

    def _replay_finish(self) -> None:
        """Replay reached the END: stop the timer but KEEP samples and the
        seek bar usable (manual scrubbing). Only Zakończ clears everything."""
        if self._replay_timer is not None:
            self._replay_timer.stop()
            self._replay_timer = None
        # stopped but RESUMABLE: 'Wznów' plays again from the current
        # scrollbar position (scrub back to the start and resume there)
        self._replay_paused = True
        self.replay_pause_btn.setText(tr("replay.resume"))
        self.replay_pause_btn.setEnabled(True)
        self._set_replay_steps_visible(True)  # paused: arrows at bar ends
        self._flash_status(
            tr("replay.finished", n=len(self._replay_samples))
        )

    def _replay_show(self, idx: int) -> None:
        """Render the replay window ending at sample idx — the chart
        slides left/right with the seek bar (no deque appending)."""
        if not self._replay_samples:
            return
        idx = max(0, min(idx, len(self._replay_samples)))
        self._replay_idx = idx
        if idx:
            self._set_tiles(self._replay_samples[idx - 1])
        if self.samples_label is not None:
            self.samples_label.setText(f"{idx}/{len(self._replay_samples)}")
        if self.plot is not None:
            window = self._chart_window
            lo = max(0, idx - window)
            seg_samples = self._replay_samples[max(0, idx - window):idx]
            ch1raw = [s.get(self._ch1_key, 0) or 0 for s in seg_samples]
            ch2raw = [s.get(self._ch2_key, 0) or 0 for s in seg_samples]
            ch2 = self._smooth_series(ch2raw, _smooth_for(self._ch2_key))
            ch1 = self._smooth_series(ch1raw, _smooth_for(self._ch1_key))
            self.ch1_curve.setData(list(range(lo - idx, 0)), ch1)
            self.ch2_curve.setData(list(range(lo - idx, 0)), ch2)
            self.plot.getPlotItem().setXRange(-self._chart_window, 0, padding=0)
            yr = CH2_YRANGE.get(self._ch1_key)
            if yr:
                self.plot.getPlotItem().setYRange(yr[0], yr[1], padding=0)

    def _replay_step(self, delta: int) -> None:
        """Frame-by-frame step in replay (pauses playback; works while playing,
        paused or after the end so the user can inspect a single sample)."""
        if not self._replay_samples:
            return
        if self._replay_timer is not None and self._replay_timer.isActive():
            self._replay_timer.stop()
        self._replay_paused = True
        self.replay_pause_btn.setText(tr("replay.resume"))
        self.replay_pause_btn.setEnabled(True)
        self._set_replay_steps_visible(True)
        total = len(self._replay_samples)
        idx = max(0, min(total, self._replay_idx + int(delta)))
        self.replay_scroll.blockSignals(True)
        self.replay_scroll.setValue(idx)
        self.replay_scroll.blockSignals(False)
        self._replay_show(idx)
        self._flash_status(
            tr(
                "replay.status_tick",
                sid=self._replay_sid, idx=idx, n=total,
            )
        )

    def _replay_pause_resume(self) -> None:
        """Toggle replay pause/resume; after finish it replays from the
        current scrollbar position (at the end: restart from the beginning)."""
        if self._replay_timer is not None:
            if self._replay_timer.isActive():
                self._replay_timer.stop()
                self._replay_paused = True
                self.replay_pause_btn.setText(tr("replay.resume"))
                self._set_replay_steps_visible(True)
            else:
                self._replay_timer.start()
                self._replay_paused = False
                self.replay_pause_btn.setText(tr("replay.pause"))
                self._set_replay_steps_visible(False)
            return
        # timer is None -> resumable stopped state (paused or finished)
        if not self._replay_samples or not self._replay_paused:
            return
        if self._replay_idx >= len(self._replay_samples):
            # at the end: start over from the beginning
            self._replay_clear_charts()
            self._replay_idx = 0
            self.replay_scroll.blockSignals(True)
            self.replay_scroll.setValue(0)
            self.replay_scroll.blockSignals(False)
        self._replay_timer = QTimer(self)
        self._replay_timer.setInterval(self._replay_dt)
        self._replay_timer.timeout.connect(self._replay_tick)
        self._replay_timer.start()
        self._replay_paused = False
        self.replay_pause_btn.setText(tr("replay.pause"))
        self._set_replay_steps_visible(False)
        self._flash_status(
            tr(
                "replay.status_tick",
                sid=self._replay_sid, idx=self._replay_idx, n=len(self._replay_samples),
            )
        )

    def _replay_seek(self, pos: int) -> None:
        """User dragged the seek bar: jump to that sample."""
        if not self._replay_samples:
            return
        self._replay_idx = min(max(0, pos), len(self._replay_samples))
        if self._replay_idx >= len(self._replay_samples) and self._replay_timer is not None:
            self._replay_finish()  # scrubbed to the end == end of replay
            return
        if self._replay_idx:
            self._replay_show(self._replay_idx)
        if self._replay_idx >= len(self._replay_samples):
            self._replay_finish()  # last sample just played
            return
        self._flash_status(
            tr(
                "replay.status_tick",
                sid=self._replay_sid, idx=self._replay_idx, n=len(self._replay_samples),
            )
        )

    # -- slots -------------------------------------------------------------
    def _set_conn_indicator(self, color: str, text: str) -> None:
        """Connection-state indicator: dolny kolorowy pasek."""
        self.status_label.setStyleSheet(
            f"background-color: {color}; color: white;"
            f"border: 1px solid #555; border-radius: 4px; padding: 2px 8px;"
        )
        self.status_label.setText(text)

    def _set_tiles(self, sample: dict) -> None:
        """Ustaw kafelki czujnikow z probki (biezacej lub spod suwaka)."""
        for key, label in self.value_labels.items():
            cell_key = SAMPLE_TO_CELL.get(key)
            if cell_key is None:
                value = sample.get(key)
                label.setText("—" if value is None else str(value))
            else:
                label.setText(live_cells.format_cell(cell_key, sample))

    def _on_live(self, data: dict) -> None:
        # bufor zapisuj dalej (pauza zamraza tylko ekran)
        if self._replay_sid is None:
            d = dict(data)
            d["_wall"] = time.monotonic()
            self._live_buf.append(d)
            if self.samples_label is not None and not self._paused:
                self.samples_label.setText(str(len(self._live_buf)))
        if self._paused:
            return
        self._set_tiles(data)
        # render robi _chart_tick (płynny przesuw)

    def _on_frame(self, direction: str, hexstr: str) -> None:
        arrow = "▶ TX" if direction == "tx" else "◀ RX"
        self.log_view.appendPlainText(f"{arrow}  {hexstr}")

    def _on_state(self, state: str) -> None:
        color = {
            "connected": "limegreen",
            "connecting": "orange",
            "reconnecting": "orange",
            "link-lost": "red",
            "waiting": "red",
            "rom-reading": "#1e90ff",
            "flash-writing": "#1e90ff",
            "scanning": "#1e90ff",
            "disconnected": "gray",
        }.get(state, "red" if state.startswith("error") else "gray")
        self.status_label.setStyleSheet(
            f"background-color: {color}; border: 1px solid #555; border-radius: 4px;"
        )
        readable = {
            "connected": tr("st.connected"),
            "connecting": tr("st.connecting"),
            "reconnecting": tr("st.reconnecting"),
            "link-lost": tr("st.link_lost"),
            "waiting": tr("st.autoconnect_wait"),
            "rom-reading": tr("st.rom_reading"),
            "flash-writing": tr("st.flash_writing"),
            "scanning": tr("st.scanning"),
            "disconnected": tr("st.disconnected"),
        }.get(state, state)
        self._set_conn_indicator(color, readable)
        if state == "connected":
            self.connect_btn.setText(tr("conn.disconnect"))
            self.connect_btn.setEnabled(True)
            self._update_flash_button()
        elif state == "disconnected":
            self.connect_btn.setText(tr("conn.connect"))
            self.connect_btn.setEnabled(True)
        if state.startswith("error"):
            self._log(f"STATUS: {state}")

    def _on_dtc(self, dtcs: list) -> None:
        ts = time.strftime("%Y-%m-%d %H:%M:%S")
        self._dtc_read_ever = True
        self._dtc_codes = [int(c) for c in (dtcs or [])]
        self._dtc_last_ts = ts
        if not dtcs:
            self.dtc_label.setText(tr("dtc.label_none"))
            self._append_dtc_entry(ts, "read", [])
        else:
            self.dtc_label.setText(tr("dtc.label_codes", n=len(dtcs)))
            self._append_dtc_entry(ts, "read", list(dtcs))
        self._log(tr("dtc.read_log", codes=dtcs))

    def _on_dtc_cleared(self) -> None:
        self._log(tr("dtc.cleared_log"))
        self._append_dtc_entry(time.strftime("%Y-%m-%d %H:%M:%S"), "clear", [])

    def _log(self, text: str) -> None:
        self.log_view.appendPlainText(f"[i] {text}")
        try:
            self._app_log.log("APP", text)
        except Exception:
            pass

    # -- lifecycle ---------------------------------------------------------
    def closeEvent(self, event) -> None:
        if self._replay_timer is not None:
            self._replay_stop()
        if self._worker and self._worker.isRunning():
            self._worker.stop()
            self._worker.wait(3000)
        if self._updates_dlg is not None:
            try:
                self._updates_dlg.close()
            except RuntimeError:
                pass
        super().closeEvent(event)
