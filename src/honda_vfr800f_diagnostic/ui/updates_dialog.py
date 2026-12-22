"""Updates window — Windows counterpart of the Android "Aktualizacje" dialog.

Shows the installed version, check/download status, progress bar, release
notes, skipped-version info and the update source; buttons: Check for updates,
Download / Install, Skip this version, Close.

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

from pathlib import Path

from PySide6.QtCore import Qt, QTimer
from PySide6.QtWidgets import (
    QApplication,
    QDialog,
    QHBoxLayout,
    QLabel,
    QMessageBox,
    QProgressBar,
    QPushButton,
    QVBoxLayout,
)

from .. import __version__
from ..core import updater
from ..i18n import tr
from .update_worker import UpdateCheckThread, UpdateDownloadThread


class UpdatesDialog(QDialog):
    def __init__(self, parent=None, logger=None):
        super().__init__(parent)
        self._logger = logger
        self._info = None
        self._downloaded: str | None = None
        self._check_thread: UpdateCheckThread | None = None
        self._dl_thread: UpdateDownloadThread | None = None
        self._silent = False
        self._open_on_found = False
        self._checking = False
        self._downloading = False

        self.setWindowTitle(tr("upd.dialog_title"))
        self.setMinimumWidth(480)
        self.resize(560, 420)

        outer = QVBoxLayout(self)
        outer.setSpacing(8)

        self.installed_label = QLabel(
            tr("upd.installed_version", version=__version__)
        )
        f = self.installed_label.font()
        f.setBold(True)
        self.installed_label.setFont(f)
        outer.addWidget(self.installed_label)

        self.status_label = QLabel("")
        self.status_label.setWordWrap(True)
        outer.addWidget(self.status_label)

        self.progress_bar = QProgressBar()
        self.progress_bar.setRange(0, 100)
        self.progress_bar.setValue(0)
        self.progress_bar.setVisible(False)
        outer.addWidget(self.progress_bar)

        self.notes_label = QLabel("")
        self.notes_label.setWordWrap(True)
        self.notes_label.setTextInteractionFlags(Qt.TextSelectableByMouse)
        self.notes_label.setStyleSheet(
            "background-color: rgba(127,127,127,0.12); border-radius: 4px; padding: 6px;"
        )
        self.notes_label.setVisible(False)
        outer.addWidget(self.notes_label, 1)

        self.skipped_label = QLabel(tr("upd.skip_state"))
        self.skipped_label.setWordWrap(True)
        self.skipped_label.setStyleSheet("color: #c07000;")
        self.skipped_label.setVisible(False)
        outer.addWidget(self.skipped_label)

        self.source_label = QLabel(
            tr("upd.source", url=updater.manifest_url())
        )
        self.source_label.setWordWrap(True)
        self.source_label.setStyleSheet("color: gray;")
        outer.addWidget(self.source_label)

        row = QHBoxLayout()
        self.check_btn = QPushButton(tr("upd.check_btn"))
        self.check_btn.clicked.connect(lambda: self.check(silent=False))
        row.addWidget(self.check_btn)
        self.action_btn = QPushButton("")
        self.action_btn.clicked.connect(self._on_action)
        self.action_btn.setVisible(False)
        row.addWidget(self.action_btn)
        self.skip_btn = QPushButton(tr("upd.skip"))
        self.skip_btn.clicked.connect(self._skip)
        self.skip_btn.setVisible(False)
        row.addWidget(self.skip_btn)
        row.addStretch(1)
        self.close_btn = QPushButton(tr("upd.close"))
        self.close_btn.clicked.connect(self.accept)
        row.addWidget(self.close_btn)
        outer.addLayout(row)

        self._update_ui()

    # -- logging helper ----------------------------------------------------
    def _log(self, tag: str, message: str) -> None:
        if self._logger is not None:
            try:
                self._logger.log(tag, message)
            except Exception:
                pass

    # -- checking ----------------------------------------------------------
    def check(self, silent: bool = False, open_on_found: bool = False) -> None:
        if self._checking:
            return
        self._checking = True
        self._silent = silent
        self._open_on_found = open_on_found
        if not silent:
            self.status_label.setText(tr("upd.checking"))
        self._update_ui()
        thread = UpdateCheckThread(updater.manifest_url(), __version__, self)
        thread.found.connect(self._on_check_found)
        thread.failed.connect(self._on_check_failed)
        thread.finished.connect(thread.deleteLater)
        thread.finished.connect(self._on_check_thread_finished)
        self._check_thread = thread
        thread.start()

    def _on_check_thread_finished(self) -> None:
        self._checking = False
        self._check_thread = None
        self._update_ui()

    def _on_check_found(self, info) -> None:
        self._checking = False
        if info is None:
            self._info = None
            self._downloaded = None
            if not self._silent:
                self.status_label.setText(tr("upd.latest", version=__version__))
            self._update_ui()
            return
        self._info = info
        self._downloaded = None
        self.status_label.setText(
            tr("upd.available", new=info.version, current=__version__)
        )
        self._log(
            "UPDATE",
            f"Dostępna wersja {info.version} (zainstalowana {__version__})",
        )
        self._update_ui()
        if self._open_on_found and updater.get_skipped_version() != info.version:
            self._log(
                "UPDATE",
                f"Start: dostępna wersja {info.version} - otwieram okno aktualizacji",
            )
            self.show()
            self.raise_()
            self.activateWindow()
        self._open_on_found = False

    def _on_check_failed(self, err: str) -> None:
        self._checking = False
        self.status_label.setText(tr("upd.check_err_status", err=err))
        self._log("UPDATE", f"Błąd sprawdzania aktualizacji: {err}")
        self._update_ui()

    # -- download / install ------------------------------------------------
    def _on_action(self) -> None:
        if self._info is None:
            return
        if self._downloaded and Path(self._downloaded).is_file():
            self._install()
        else:
            self._download()

    def _download(self) -> None:
        if self._info is None or self._downloading:
            return
        self._downloading = True
        self._downloaded = None
        self.progress_bar.setRange(0, 100)
        self.progress_bar.setValue(0)
        self.progress_bar.setVisible(True)
        self.status_label.setText(tr("upd.downloading_ver", version=self._info.version))
        self._log("UPDATE", f"Pobieram wersję {self._info.version}...")
        thread = UpdateDownloadThread(self._info, self)
        thread.progressed.connect(self._on_dl_progress)
        thread.done.connect(self._on_dl_done)
        thread.failed.connect(self._on_dl_failed)
        thread.cancelled.connect(self._on_dl_cancelled)
        thread.finished.connect(thread.deleteLater)
        thread.finished.connect(self._on_dl_thread_finished)
        self._dl_thread = thread
        self._update_ui()
        thread.start()

    def _on_dl_thread_finished(self) -> None:
        self._downloading = False
        self._dl_thread = None
        self._update_ui()

    def _on_dl_progress(self, done: int, total: int) -> None:
        self.progress_bar.setVisible(True)
        if total > 0:
            self.progress_bar.setRange(0, 100)
            pct = int(done * 100 / total)
            self.progress_bar.setValue(pct)
            if self._info is not None:
                self.status_label.setText(tr(
                    "upd.downloading_pct", pct=pct,
                    done=f"{done / 1048576:.1f}", total=f"{total / 1048576:.1f}",
                ))
        else:
            self.progress_bar.setRange(0, 0)

    def _on_dl_done(self, path: str) -> None:
        self._downloading = False
        self._downloaded = path
        self.progress_bar.setVisible(False)
        if self._info is not None:
            self.status_label.setText(
                tr("upd.downloaded_status", version=self._info.version)
            )
        self._log("UPDATE", f"Pobrano i zweryfikowano: {path}")
        self._update_ui()

    def _on_dl_failed(self, err: str) -> None:
        self._downloading = False
        self.progress_bar.setVisible(False)
        self.status_label.setText(tr("upd.download_err_status", err=err))
        self._log("UPDATE", f"Błąd pobierania: {err}")
        self._update_ui()

    def _on_dl_cancelled(self) -> None:
        self._downloading = False
        self.progress_bar.setVisible(False)
        self.status_label.setText(tr("upd.cancelled"))
        self._update_ui()

    def _install(self) -> None:
        if self._info is None or not self._downloaded:
            return
        if not updater.is_frozen():
            QMessageBox.information(
                self, tr("upd.title"), tr("upd.dev_mode", path=self._downloaded)
            )
            return
        answer = QMessageBox.question(
            self, tr("upd.title"), tr("upd.ready", version=self._info.version),
            QMessageBox.Yes | QMessageBox.No, QMessageBox.No,
        )
        if answer != QMessageBox.Yes:
            return
        try:
            updater.install_and_restart(Path(self._downloaded))
        except Exception as exc:
            QMessageBox.warning(
                self, tr("upd.title"), tr("upd.install_failed", err=exc)
            )
            return
        self.status_label.setText(tr("upd.installing"))
        self._log("UPDATE", "Instaluję aktualizację i uruchamiam ponownie...")
        QTimer.singleShot(0, QApplication.instance().quit)

    def _skip(self) -> None:
        if self._info is None:
            return
        updater.set_skipped_version(self._info.version)
        self.status_label.setText(tr("upd.skipped_log", version=self._info.version))
        self._log(
            "UPDATE",
            f"Użytkownik pominął wersję {self._info.version} - "
            "nie będzie proponowana przy starcie",
        )
        self._update_ui()

    # -- UI state ----------------------------------------------------------
    def _update_ui(self) -> None:
        info = self._info
        self.setWindowTitle(
            tr("upd.dialog_title_available") if info is not None
            else tr("upd.dialog_title")
        )
        self.check_btn.setEnabled(not self._checking and not self._downloading)
        self.check_btn.setText(
            tr("upd.check_btn_busy") if self._checking else tr("upd.check_btn")
        )
        if info is not None:
            notes = info.notes()
            self.notes_label.setText(
                tr("upd.notes", notes=notes) if notes.strip() else tr("upd.no_notes")
            )
            self.notes_label.setVisible(True)
            skipped = updater.get_skipped_version() == info.version
            self.skipped_label.setVisible(skipped)
            self.action_btn.setVisible(True)
            self.action_btn.setEnabled(not self._downloading)
            if self._downloaded and Path(self._downloaded).is_file():
                self.action_btn.setText(tr("upd.install_btn", version=info.version))
            elif self._downloading:
                self.action_btn.setText(tr("upd.download_btn_busy"))
            else:
                self.action_btn.setText(tr("upd.download_btn", version=info.version))
            self.skip_btn.setVisible(not skipped)
            self.skip_btn.setEnabled(not self._downloading)
        else:
            self.notes_label.setVisible(False)
            self.skipped_label.setVisible(False)
            self.action_btn.setVisible(False)
            self.skip_btn.setVisible(False)

    def closeEvent(self, event) -> None:
        for thread in (self._check_thread,):
            if thread is not None:
                try:
                    if thread.isRunning():
                        thread.wait(9000)
                except RuntimeError:
                    pass
        if self._dl_thread is not None:
            try:
                if self._dl_thread.isRunning():
                    self._dl_thread.cancel()
                    self._dl_thread.wait(3000)
            except RuntimeError:
                pass
        super().closeEvent(event)
