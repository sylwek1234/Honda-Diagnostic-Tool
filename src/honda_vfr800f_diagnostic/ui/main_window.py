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
    QListWidget,
    QListWidgetItem,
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

from ..core import updater
from ..core.dtc_db import describe, load_descriptions
from .. import i18n
from ..i18n import tr
from .. import __app_name__, __author__, __email__, __license__, __version__
from .update_worker import UpdateCheckThread, UpdateDownloadThread
from .worker import EcuWorker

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

CH2_CHANNELS = (
    ("ect_c", "dash.ect"),
    ("throttle_pct", "dash.tps"),
    ("iat_c", "dash.iat"),
    ("map_mbar", "MAP"),
    ("battery_v", "dash.battery"),
    ("speed_kmh", "dash.speed"),
    ("injector_ms", "dash.injector"),
    ("ignition_deg", "dash.ignition"),
    ("fuel_lh", "dash.fuel_lh"),
)
CH2_UNITS = {
    "ect_c": "°C", "throttle_pct": "%", "iat_c": "°C", "map_mbar": "mBar",
    "battery_v": "V", "speed_kmh": "km/h", "injector_ms": "ms",
    "ignition_deg": "°", "fuel_lh": "L/h",
}
CH2_YRANGE = {
    "ect_c": (0, 110),   # temperatura plynu: fizyczny zakres
    "iat_c": (0, 50),    # temperatura dolotu
    "battery_v": (10.5, 15.5),  # napiecie instalacji
    "throttle_pct": (0, 100),  # przepustnica: pelny zakres pedalow
    "map_mbar": (0, 1000),   # wolnossacy V4: atmosfera ~1013 mBar = max
}
CH2_TICKS = {
    # przepustnica: stala podzialka co 10% (lista poziomow [[...]]!)
    "throttle_pct": [[(v, str(v)) for v in range(0, 101, 10)]],
    # MAP: co 100 mBar
    "map_mbar": [[(v, str(v)) for v in range(0, 1001, 100)]],
}
CH2_SMOOTH = {
    "ect_c": 15,   # kwantyzacja 1 C — wygladzenie ~3-6 s
    "iat_c": 15,
}
RPM_SMOOTH = 3     # lekkie wygladzenie obrotow (szum faz)
LOG_LIMIT = 4000


class MainWindow(QMainWindow):
    def __init__(self, transport_factory=None, sim_mode: bool = False):
        super().__init__()
        self.setWindowTitle(f"{__app_name__} v{__version__}")
        self.resize(1150, 780)
        self._worker: EcuWorker | None = None
        self._staged_bin: str | None = None
        self._sim_mode = sim_mode
        self._factory = transport_factory
        self._live_buf = deque(maxlen=6000)   # probki live do przewijania wykresu
        self._chart_follow = True             # podazaj za koncem (LIVE)
        self._paused = False                  # pauza ekranu (zapis dziala)
        self._ch2_key = "ect_c"               # kanal prawej osi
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
        self._upd_check_thread = None
        self._upd_dl_thread = None
        self._upd_progress = None
        self._upd_info = None
        self._upd_manual = False

        base = os.environ.get("LOCALAPPDATA") or os.path.expanduser("~")
        self._db_path = str(Path(base) / "HVFR" / "sessions.db")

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
        if not self._chart_follow or self._paused or self._replay_sid is not None:
            return
        if not self._live_buf or self.plot is None:
            return
        self._render_chart(len(self._live_buf), wall_now=time.monotonic())

    def _flash_restore(self) -> None:
        """Czysci komunikat tymczasowy po timeout."""
        self.msg_label.setText("")

    def _build_menu(self) -> None:
        upd_menu = self.menuBar().addMenu(tr("menu.updates"))
        check_action = QAction(tr("menu.check_updates"), self)
        check_action.triggered.connect(lambda: self._check_updates(manual=True))
        upd_menu.addAction(check_action)
        self._auto_upd_action = QAction(tr("menu.auto_updates"), self)
        self._auto_upd_action.setCheckable(True)
        self._auto_upd_action.setChecked(updater.get_auto_update())
        self._auto_upd_action.toggled.connect(updater.set_auto_update)
        upd_menu.addAction(self._auto_upd_action)

        help_menu = self.menuBar().addMenu(tr("menu.help"))
        about_action = QAction(tr("menu.about"), self)
        about_action.triggered.connect(self._show_about)
        help_menu.addAction(about_action)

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
        """Save the choice and offer an immediate restart (menus rebuild on start)."""
        if code == i18n.get_language():
            return
        i18n.set_language(code)
        i18n.save_language(code)
        for lang_code, act in self._lang_actions.items():
            act.setChecked(lang_code == code)
        answer = self._ask(tr("menu.language"), tr("restart.question"))
        if answer:
            from .app import RESTART_EXIT_CODE
            self.close()
            QApplication.instance().exit(RESTART_EXIT_CODE)

    def _show_about(self) -> None:
        self._msg(QMessageBox.Information, tr("about.title", name=__app_name__),
            tr(
                "about.text",
                name=__app_name__, version=__version__,
                author=__author__, email=__email__,
            ),
        )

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
        if self._thread_running(self._upd_check_thread):
            return
        self._upd_manual = manual
        if manual:
            self._flash_status(tr("upd.checking"), 20000)
        thread = UpdateCheckThread(updater.manifest_url(), __version__, self)
        thread.found.connect(self._on_update_found)
        thread.failed.connect(self._on_update_check_failed)
        thread.finished.connect(thread.deleteLater)
        thread.finished.connect(lambda: setattr(self, "_upd_check_thread", None))
        self._upd_check_thread = thread
        thread.start()

    def _on_update_check_failed(self, err: str) -> None:
        if self._upd_manual:
            self._msg(QMessageBox.Warning, tr("upd.title"), tr("upd.check_failed", err=err))

    def _on_update_found(self, info) -> None:
        if info is None:
            if self._upd_manual:
                self._msg(QMessageBox.Information, tr("upd.title"),
                          tr("upd.latest", version=__version__))
            return
        if not self._upd_manual and updater.get_skipped_version() == info.version:
            return
        self._upd_info = info
        box = QMessageBox(self)
        box.setIcon(QMessageBox.Information)
        box.setWindowTitle(tr("upd.title"))
        box.setText(tr("upd.available", new=info.version, current=__version__))
        notes = info.notes()
        box.setInformativeText(tr("upd.notes", notes=notes) if notes else tr("upd.no_notes"))
        box.setTextInteractionFlags(Qt.TextSelectableByMouse)
        now_btn = box.addButton(tr("upd.now"), QMessageBox.AcceptRole)
        box.addButton(tr("upd.later"), QMessageBox.RejectRole)
        skip_btn = box.addButton(tr("upd.skip"), QMessageBox.DestructiveRole)
        box.exec()
        clicked = box.clickedButton()
        if clicked is skip_btn:
            updater.set_skipped_version(info.version)
        elif clicked is now_btn:
            self._download_update(info)

    def _download_update(self, info) -> None:
        self._upd_info = info
        dlg = QProgressDialog(tr("upd.downloading"), tr("upd.cancel"), 0, 100, self)
        dlg.setWindowTitle(tr("upd.title"))
        dlg.setWindowModality(Qt.WindowModal)
        dlg.setMinimumDuration(0)
        dlg.setAutoClose(False)
        dlg.setAutoReset(False)
        dlg.setValue(0)
        thread = UpdateDownloadThread(info, self)
        dlg.canceled.connect(thread.cancel)
        thread.progressed.connect(lambda done, total: self._on_download_progress(dlg, done, total))
        thread.done.connect(self._on_download_done)
        thread.failed.connect(self._on_download_failed)
        thread.cancelled.connect(self._on_download_cancelled)
        thread.finished.connect(dlg.close)
        thread.finished.connect(thread.deleteLater)
        thread.finished.connect(lambda: setattr(self, "_upd_dl_thread", None))
        self._upd_progress = dlg
        self._upd_dl_thread = thread
        dlg.show()
        thread.start()

    def _on_download_progress(self, dlg, done: int, total: int) -> None:
        if total > 0:
            dlg.setMaximum(total)
            dlg.setValue(done)
            dlg.setLabelText(
                tr("upd.downloading")
                + f"\n{done / 1048576:.1f} / {total / 1048576:.1f} MB"
            )
        else:
            dlg.setMaximum(0)

    def _on_download_done(self, path: str) -> None:
        if self._upd_progress is not None:
            self._upd_progress.close()
        version = self._upd_info.version if self._upd_info else "?"
        if not updater.is_frozen():
            self._msg(QMessageBox.Information, tr("upd.title"),
                      tr("upd.dev_mode", path=path))
            return
        if not self._ask(tr("upd.title"), tr("upd.ready", version=version)):
            return
        try:
            updater.install_and_restart(Path(path))
        except Exception as exc:
            self._msg(QMessageBox.Warning, tr("upd.title"),
                      tr("upd.install_failed", err=exc))
            return
        self._flash_status(tr("upd.installing"), 60000)
        QApplication.instance().quit()

    def _on_download_failed(self, err: str) -> None:
        if self._upd_progress is not None:
            self._upd_progress.close()
        self._msg(QMessageBox.Warning, tr("upd.title"), tr("upd.download_failed", err=err))

    def _on_download_cancelled(self) -> None:
        if self._upd_progress is not None:
            self._upd_progress.close()
        self._flash_status(tr("upd.cancelled"), 5000)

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
        """Auto-refresh the History list when entering its tab."""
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
        self.echo_check.setChecked(True)
        self.echo_check.setToolTip(tr("conn.echo_tip"))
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
        self.dtc_clear_journal_btn = QPushButton(tr("dtc.clear_journal_btn"))
        self.dtc_clear_journal_btn.clicked.connect(
            lambda: self.dtc_log_view.clear()
        )
        row.addWidget(self.dtc_read_btn)
        row.addWidget(self.dtc_clear_btn)
        row.addWidget(self.dtc_save_btn)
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
        cards = QGridLayout(box)
        self.value_labels: dict[str, QLabel] = {}
        for key, label, unit, row_i, col_i in DASH_TILES:
            name = QLabel(f"{tr(label)}:")
            value = QLabel("—")
            value.setAlignment(Qt.AlignRight | Qt.AlignVCenter)
            value.setStyleSheet("font-weight: bold; font-size: 14pt;")
            unit_lbl = QLabel(tr("unit.rpm") if key == "rpm" else unit)
            cards.addWidget(name, row_i, col_i * 3)
            cards.addWidget(value, row_i, col_i * 3 + 1)
            cards.addWidget(unit_lbl, row_i, col_i * 3 + 2)
            self.value_labels[key] = value
        grid.addWidget(box)

        if HAS_PYQTGRAPH:
            pg.setConfigOptions(antialias=True)
            self.plot = pg.PlotWidget(title=tr("plot.title_dyn", w=self._chart_window))
            self.plot.addLegend()
            self.plot.setLabel("left", "RPM")
            self.plot.setLabel("bottom", tr("plot.sample"))
            self.rpm_curve = self.plot.plot(pen=pg.mkPen("#d33", width=2), name="RPM")

            # second Y axis for ECT (pyqtgraph dual-viewbox recipe)
            self.ect_view = pg.ViewBox()
            pi = self.plot.getPlotItem()
            pi.showAxis("right")  # right axis is hidden by default in PlotItem
            self.plot.scene().addItem(self.ect_view)
            axis_ect = pi.getAxis("right")
            axis_ect.linkToView(self.ect_view)
            axis_left = self.plot.getPlotItem().getAxis("left")
            axis_left.setTicks(
                [[(v, str(v // 1000)) for v in range(0, 13001, 1000)]]
            )
            axis_left.setLabel(tr("chart.rpm_axis"))
            axis_ect.setLabel("ECT °C")
            self._axis_right = axis_ect
            self.ect_view.setYRange(0, 110, padding=0)
            self.ect_view.setXLink(pi.vb)
            self.ch2_curve = pg.PlotCurveItem(pen=pg.mkPen("#36c", width=2))

            def _update_views():
                self.ect_view.setGeometry(pi.vb.sceneBoundingRect())
                self.ect_view.linkedViewChanged(pi.vb, self.ect_view.XAxis)

            pi.vb.sigResized.connect(_update_views)
            _update_views()
            self.ect_view.addItem(self.ch2_curve)
            # curves in the second ViewBox are not auto-registered in the legend
            if pi.legend is not None:
                pi.legend.addItem(self.ch2_curve, "ECT °C")

            crow = QHBoxLayout()
            crow.addWidget(QLabel(tr("chart.ch2_label")))
            self.ch2_combo = QComboBox()
            for key, label_key in CH2_CHANNELS:
                self.ch2_combo.addItem(tr(label_key), userData=key)
            self.ch2_combo.currentIndexChanged.connect(self._on_ch2_changed)
            crow.addWidget(self.ch2_combo)
            crow.addWidget(QLabel(tr("chart.window_label")))
            self.window_combo = QComboBox()
            for wv in (50, 100, 150, 300, 600):
                self.window_combo.addItem(str(wv), userData=wv)
            self.window_combo.setCurrentIndex(2)  # 150
            self.window_combo.currentIndexChanged.connect(self._on_window_changed)
            crow.addWidget(self.window_combo)
            crow.addStretch(1)
            grid.addLayout(crow)

            grid.addWidget(self.plot, 1)
            self.plot.setMinimumHeight(300)

            lrow = QHBoxLayout()
            self.live_scroll = QScrollBar(Qt.Horizontal)
            self.live_scroll.setEnabled(False)
            self.live_scroll.setRange(0, 0)
            self.live_scroll.valueChanged.connect(self._on_live_scroll)
            lrow.addWidget(self.live_scroll, 1)
            self.live_btn = QPushButton(tr("chart.live_btn"))
            self.live_btn.setEnabled(False)
            self.live_btn.clicked.connect(self._return_to_live)
            lrow.addWidget(self.live_btn)
            grid.addLayout(lrow)
        else:
            self.plot = None
            grid.addWidget(QLabel(tr("dash.no_pyqtgraph")))

        # replay controls: seek bar + pause/resume + end (shown during replay)
        self.replay_bar = QWidget()
        rrow = QHBoxLayout(self.replay_bar)
        rrow.setContentsMargins(0, 0, 0, 0)
        self.replay_scroll = QScrollBar(Qt.Horizontal)
        self.replay_scroll.setEnabled(False)
        self.replay_bar.setVisible(False)
        self.replay_scroll.setRange(0, 0)
        self.replay_scroll.valueChanged.connect(self._replay_seek)
        rrow.addWidget(self.replay_scroll, 1)
        self.replay_pause_btn = QPushButton(tr("replay.pause"))
        self.replay_pause_btn.setEnabled(False)
        self.replay_pause_btn.clicked.connect(self._replay_pause_resume)
        rrow.addWidget(self.replay_pause_btn)
        self.replay_stop_btn = QPushButton(tr("replay.stop"))
        self.replay_stop_btn.setEnabled(False)
        self.replay_stop_btn.clicked.connect(self._replay_stop)
        rrow.addWidget(self.replay_stop_btn)
        grid.addWidget(self.replay_bar)
        self.replay_bar.setVisible(False)
        return panel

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
        self.hist_export_btn = QPushButton(tr("hist.export_btn"))
        self.hist_export_btn.clicked.connect(self._export_csv)
        row.addWidget(self.hist_export_btn)
        self.hist_import_btn = QPushButton(tr("hist.import_btn"))
        self.hist_import_btn.clicked.connect(self._import_session)
        row.addWidget(self.hist_import_btn)
        self.hist_support_btn = QPushButton(tr("hist.support_btn"))
        self.hist_support_btn.clicked.connect(self._export_support_package)
        row.addWidget(self.hist_support_btn)
        self.hist_play_btn = QPushButton(tr("hist.play"))
        self.hist_play_btn.clicked.connect(self._replay_start)
        row.addWidget(self.hist_play_btn)
        self.hist_stop_btn = QPushButton(tr("hist.stop"))
        self.hist_stop_btn.setEnabled(False)
        self.hist_stop_btn.clicked.connect(self._replay_stop)
        row.addWidget(self.hist_stop_btn)
        row.addStretch(1)
        vbox.addLayout(row)
        self.hist_list = QListWidget()
        vbox.addWidget(self.hist_list, 1)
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
            record=not use_sim,
            db_path=self._db_path,
            label=label,
            auto_scan=not use_sim,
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
        self.hist_list.clear()
        try:
            from ..core.storage import SessionStore
            store = SessionStore(self._db_path)
            sessions = store.list_sessions()
            store.close()
        except Exception as exc:
            self._log(tr("hist.db_unavailable", err=exc))
            return
        for s in sessions:
            label = (f"#{s['id']}  {s['started']}  → {s['ended'] or tr('hist.ongoing')}  "
                     f"[{s['label']}]  {tr('hist.samples', n=s['n_samples'])}"
                     + (f"  ECM: {s['ecm_id'][:23]}…" if s['ecm_id'] else ""))
            item = QListWidgetItem(label)
            item.setData(Qt.UserRole, s["id"])
            self.hist_list.addItem(item)

    def _export_csv(self) -> None:
        """Export the selected session to a single .hvfr file."""
        selected = self.hist_list.currentItem()
        if selected is None:
            self._msg(QMessageBox.Information, tr("hist.export_title"), tr("hist.select_session"))
            return
        session_id = selected.data(Qt.UserRole)
        stamp = time.strftime("%Y%m%d_%H%M")
        default = str(Path.home() / f"hvfr_sesja_{session_id}_{stamp}.hvfr")
        path, _filter = QFileDialog.getSaveFileName(
            self, tr("hist.export_dialog"), default, tr("hist.files_filter")
        )
        if not path:
            return
        try:
            from ..core.storage import SessionStore
            store = SessionStore(self._db_path)
            result = store.export_session_file(session_id, path)
            store.close()
        except Exception as exc:
            self._msg(QMessageBox.Warning, tr("hist.export_title"), tr("common.error", err=exc))
            return
        self._log(tr("hist.exported_log", path=path))
        self._msg(QMessageBox.Information, tr("hist.export_done"),
            tr(
                "hist.export_summary",
                path=result['path'], n=result['samples'],
                d=result['dtc'], t=result['tables'],
            ),
        )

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

    def _import_session(self) -> None:
        """Import a .hvfr session file as a new replayable session."""
        path, _filter = QFileDialog.getOpenFileName(
            self, tr("hist.import_dialog"), str(Path.home()), tr("hist.files_filter")
        )
        if not path:
            return
        try:
            from ..core.storage import SessionStore
            store = SessionStore(self._db_path)
            result = store.import_session_file(path)
            store.close()
        except Exception as exc:
            self._msg(QMessageBox.Warning, tr("hist.import_title"), tr("common.error", err=exc))
            return
        self._refresh_history()
        self._log(tr("hist.imported_log", path=path))
        self._msg(QMessageBox.Information, tr("hist.import_title"),
            tr("hist.import_done", sid=result['session_id'], n=result['samples']),
        )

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
        rpm = [s.get("rpm", 0) or 0 for s in seg]
        ch2raw = [s.get(self._ch2_key, 0) or 0 for s in seg]
        ch2 = self._smooth_series(ch2raw, CH2_SMOOTH.get(self._ch2_key, 5))
        rpm_s = self._smooth_series(rpm, RPM_SMOOTH)
        if self.plot is not None:
            self.rpm_curve.setData(xs, rpm_s)
            self.ch2_curve.setData(xs, ch2)
            # stała skala: liczba próbek wstecz (0 = najnowsza) — w obu trybach
            self.plot.getPlotItem().setXRange(-self._chart_window, 0, padding=0)
            self.plot.getPlotItem().getAxis("bottom").setLabel(tr("chart.samples_axis"))
            # obroty: stały zakres lewej osi
            self.plot.getPlotItem().setYRange(0, 13000, padding=0)
        self.live_scroll.blockSignals(True)
        self.live_scroll.setRange(0, max(0, len(buf) - self._chart_window))
        if self._chart_follow:
            self.live_scroll.setValue(max(0, len(buf) - self._chart_window))
        self.live_scroll.blockSignals(False)
        self.live_scroll.setEnabled(len(buf) > self._chart_window)

    def _on_live_scroll(self, value: int) -> None:
        """User dragged the live scrollbar: show an older window."""
        total = len(self._live_buf)
        end = min(value + self._chart_window, total)
        follow = end >= total
        if follow != self._chart_follow:
            self._chart_follow = follow
            self.live_btn.setEnabled(not follow)
            self._paused = not follow  # ruszenie suwakiem = pauza ekranu
        if not follow:
            self._render_chart(end)
        else:
            self._render_chart(total)
        # kafelki pokazuja probe, na ktora patrzy wykres
        if total:
            self._set_tiles(self._live_buf[end - 1])

    def _return_to_live(self) -> None:
        self._paused = False  # LIVE = wznowienie
        self._chart_follow = True
        self.live_btn.setEnabled(False)
        self._render_chart(len(self._live_buf))
        if self._live_buf and not self._paused:
            self._set_tiles(self._live_buf[-1])

    def _on_ch2_changed(self, index: int) -> None:
        key = self.ch2_combo.itemData(index)
        if key:
            self._ch2_key = key
        label = self.ch2_combo.currentText()
        unit = CH2_UNITS.get(self._ch2_key, "")
        if self.plot is not None:
            axis = self.plot.getPlotItem().getAxis("right")
            axis.setLabel(f"{label} [{unit}]" if unit else label)
            yr = CH2_YRANGE.get(self._ch2_key)
            if yr:
                self.ect_view.setYRange(yr[0], yr[1], padding=0)
            else:
                self.ect_view.enableAutoRange(y=True)
            axis.setTicks(CH2_TICKS.get(self._ch2_key))
            try:
                leg = self.plot.getPlotItem().legend
                leg.removeItem(self.ch2_curve)
                leg.addItem(self.ch2_curve, label)
            except Exception:
                pass
        if self._replay_samples:
            self._replay_show(self._replay_idx)
        else:
            self._render_chart(len(self._live_buf))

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

    def _replay_start(self) -> None:
        if self._worker and self._worker.isRunning():
            self._msg(QMessageBox.Information, tr("replay.box_title"), tr("replay.disconnect_first"))
            return
        selected = self.hist_list.currentItem()
        if selected is None:
            self._msg(QMessageBox.Information, tr("replay.box_title"), tr("replay.select_session"))
            return
        session_id = selected.data(Qt.UserRole)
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
        self.hist_play_btn.setEnabled(False)
        self.hist_stop_btn.setEnabled(True)
        self._replay_paused = False
        self.replay_pause_btn.setText(tr("replay.pause"))
        self.replay_scroll.blockSignals(True)
        self.replay_scroll.setRange(0, len(samples))
        self.replay_scroll.setValue(0)
        self.replay_scroll.blockSignals(False)
        self.replay_bar.setVisible(True)
        self.replay_pause_btn.setVisible(True)
        self.replay_scroll.setEnabled(True)
        self.replay_pause_btn.setEnabled(True)
        self.replay_stop_btn.setEnabled(True)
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
        self.hist_play_btn.setEnabled(True)
        self.hist_stop_btn.setEnabled(False)
        self._replay_paused = False
        self.replay_pause_btn.setText(tr("replay.pause"))
        self.replay_pause_btn.setEnabled(False)
        self.replay_stop_btn.setEnabled(False)
        self.replay_scroll.setEnabled(False)
        self.replay_bar.setVisible(False)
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
        self.hist_play_btn.setEnabled(True)
        self.hist_stop_btn.setEnabled(False)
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
            data = self._replay_samples[idx - 1]
            for key, lbl in self.value_labels.items():
                value = data.get(key)
                lbl.setText("—" if value is None else str(value))
        if self.plot is not None:
            window = self._chart_window
            lo = max(0, idx - window)
            seg_samples = self._replay_samples[max(0, idx - window):idx]
            rpm = [s.get("rpm", 0) or 0 for s in seg_samples]
            ch2raw = [s.get(self._ch2_key, 0) or 0 for s in seg_samples]
            ch2 = self._smooth_series(ch2raw, CH2_SMOOTH.get(self._ch2_key, 5))
            rpm_s = self._smooth_series(rpm, RPM_SMOOTH)
            self.rpm_curve.setData(list(range(lo - idx, 0)), rpm_s)
            self.ch2_curve.setData(list(range(lo - idx, 0)), ch2)
            self.plot.getPlotItem().setXRange(-self._chart_window, 0, padding=0)
            self.plot.getPlotItem().setYRange(0, 13000, padding=0)

    def _replay_pause_resume(self) -> None:
        """Toggle replay pause/resume; after finish it replays from the
        current scrollbar position (at the end: restart from the beginning)."""
        if self._replay_timer is not None:
            if self._replay_timer.isActive():
                self._replay_timer.stop()
                self._replay_paused = True
                self.replay_pause_btn.setText(tr("replay.resume"))
            else:
                self._replay_timer.start()
                self._replay_paused = False
                self.replay_pause_btn.setText(tr("replay.pause"))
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
            value = sample.get(key)
            label.setText("—" if value is None else str(value))

    def _on_live(self, data: dict) -> None:
        # bufor zapisuj dalej (pauza zamraza tylko ekran)
        if self._replay_sid is None:
            d = dict(data)
            d["_wall"] = time.monotonic()
            self._live_buf.append(d)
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

    # -- lifecycle ---------------------------------------------------------
    def closeEvent(self, event) -> None:
        if self._replay_timer is not None:
            self._replay_stop()
        if self._worker and self._worker.isRunning():
            self._worker.stop()
            self._worker.wait(3000)
        if self._thread_running(self._upd_dl_thread):
            try:
                self._upd_dl_thread.cancel()
                self._upd_dl_thread.wait(3000)
            except RuntimeError:
                pass
        if self._thread_running(self._upd_check_thread):
            try:
                self._upd_check_thread.wait(9000)
            except RuntimeError:
                pass
        super().closeEvent(event)
