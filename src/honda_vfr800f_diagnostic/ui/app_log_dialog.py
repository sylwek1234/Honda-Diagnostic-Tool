"""Diagnostic log viewer — Windows counterpart of Android ``ui/AppLogDialog.kt``.

Shows the global diagnostic log (or the communication log of one session) with
buttons: Send to server, Copy, Save, Share, Clear and Close.

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

import time

from PySide6.QtCore import Qt, QThread, Signal
from PySide6.QtGui import QGuiApplication
from PySide6.QtWidgets import (
    QDialog,
    QFileDialog,
    QHBoxLayout,
    QLabel,
    QMessageBox,
    QPlainTextEdit,
    QPushButton,
    QVBoxLayout,
)

from ..i18n import tr

DISPLAY_BYTES = 256 * 1024


class _UploadThread(QThread):
    done = Signal(str)

    def __init__(self, logger, text: str, parent=None):
        super().__init__(parent)
        self._logger = logger
        self._text = text

    def run(self) -> None:  # noqa: D401 - Qt entry point
        try:
            msg = self._logger.upload_to_server(self._text)
        except Exception as exc:  # never let a thread die silently
            msg = tr("applog.upload_err", err=str(exc)[:80])
        self.done.emit(msg)


class AppLogDialog(QDialog):
    def __init__(self, logger, session_id: int | None = None, parent=None,
                 fallback_text: str | None = None):
        super().__init__(parent)
        self._logger = logger
        self._session_id = session_id
        self._fallback_text = fallback_text
        self._thread: _UploadThread | None = None
        self._session_mode = session_id is not None

        if self._session_mode:
            self.setWindowTitle(tr("applog.session_title", id=session_id))
        else:
            self.setWindowTitle(tr("applog.title"))
        self.resize(900, 600)

        outer = QVBoxLayout(self)
        if self._session_mode:
            ctx = QLabel(f"{tr('applog.comm_context')} — #{session_id}")
            ctx.setStyleSheet("color: gray;")
            outer.addWidget(ctx)

        self.text_view = QPlainTextEdit()
        self.text_view.setReadOnly(True)
        self.text_view.setLineWrapMode(QPlainTextEdit.NoWrap)
        self.text_view.setTextInteractionFlags(
            Qt.TextSelectableByMouse | Qt.TextSelectableByKeyboard
        )
        outer.addWidget(self.text_view, 1)

        self.status_label = QLabel("")
        self.status_label.setWordWrap(True)
        self.status_label.setStyleSheet("color: gray;")
        outer.addWidget(self.status_label)

        row = QHBoxLayout()
        self.send_btn = QPushButton(tr("applog.send_btn"))
        self.send_btn.clicked.connect(self._send)
        row.addWidget(self.send_btn)
        self.copy_btn = QPushButton(tr("applog.copy_btn"))
        self.copy_btn.clicked.connect(self._copy)
        row.addWidget(self.copy_btn)
        self.save_btn = QPushButton(tr("applog.save_btn"))
        self.save_btn.clicked.connect(lambda: self._save(copy_also=False))
        row.addWidget(self.save_btn)
        self.share_btn = QPushButton(tr("applog.share_btn"))
        self.share_btn.setVisible(not self._session_mode)
        self.share_btn.clicked.connect(lambda: self._save(copy_also=True))
        row.addWidget(self.share_btn)
        if self._session_mode:
            self.clear_session_btn = QPushButton(tr("applog.clear_session_btn"))
            self.clear_session_btn.clicked.connect(self._clear_session_log)
            row.addWidget(self.clear_session_btn)
        else:
            self.clear_btn = QPushButton(tr("applog.clear_btn"))
            self.clear_btn.clicked.connect(self._clear)
            row.addWidget(self.clear_btn)
        row.addStretch(1)
        close_btn = QPushButton(tr("applog.close"))
        close_btn.clicked.connect(self.accept)
        row.addWidget(close_btn)
        outer.addLayout(row)

        self.reload()

    # -- content -----------------------------------------------------------
    def current_text(self) -> str:
        if self._session_mode:
            comm = None
            try:
                comm = self._logger.session_log_file(self._session_id)
            except Exception:
                comm = None
            if comm is not None and comm.is_file():
                # 0-byte file = session log cleared by the user (Android parity)
                return self._logger.get_session_log(self._session_id) or ""
            direct = self._logger.get_session_log(self._session_id)
            if direct:
                return direct
            return self._fallback_text or ""
        text = self._logger.get_disk_log(DISPLAY_BYTES)
        if not text.strip():
            return tr("applog.empty")
        return text

    def reload(self) -> None:
        if self._session_mode:
            text = self.current_text()
            if not text:
                text = tr("applog.session_empty")
            self.text_view.setPlainText(text)
        else:
            self.text_view.setPlainText(self.current_text())
        self.text_view.verticalScrollBar().setValue(
            self.text_view.verticalScrollBar().maximum()
        )

    # -- actions -----------------------------------------------------------
    def _copy(self) -> None:
        cb = QGuiApplication.clipboard()
        if cb is not None:
            cb.setText(self.text_view.toPlainText())
        self.status_label.setText(tr("applog.copied"))

    def _save(self, copy_also: bool = False) -> None:
        stamp = time.strftime("%Y%m%d_%H%M")
        if self._session_mode:
            default = f"hvfr_log_sesja_{self._session_id}_{stamp}.txt"
        else:
            default = f"hvfr_log_diagnostyczny_{stamp}.txt"
        path, _filter = QFileDialog.getSaveFileName(
            self, tr("applog.save_dialog"), default, "Tekst (*.txt)"
        )
        if not path:
            return
        text = self.text_view.toPlainText()
        try:
            with open(path, "w", encoding="utf-8") as fh:
                fh.write(text + "\n")
        except Exception as exc:
            QMessageBox.warning(self, tr("applog.title"), tr("common.save_error", err=exc))
            return
        if copy_also:
            cb = QGuiApplication.clipboard()
            if cb is not None:
                cb.setText(text)
        self.status_label.setText(tr("applog.saved", path=path))

    def _send(self) -> None:
        if self._thread is not None and self._thread.isRunning():
            return
        text = self.current_text()
        if self._session_mode and not text.strip():
            self.status_label.setText(tr("applog.session_empty"))
            return
        self.status_label.setText(
            tr("applog.uploading_session") if self._session_mode
            else tr("applog.sending")
        )
        if self.send_btn is not None:
            self.send_btn.setEnabled(False)
        thread = _UploadThread(self._logger, text, self)
        thread.done.connect(self._on_sent)
        thread.finished.connect(thread.deleteLater)
        thread.finished.connect(lambda: setattr(self, "_thread", None))
        self._thread = thread
        thread.start()

    def _on_sent(self, status: str) -> None:
        if self.send_btn is not None:
            self.send_btn.setEnabled(True)
        self.status_label.setText(status)
        self.reload()

    def _clear(self) -> None:
        self._logger.clear()
        self.reload()
        self.status_label.setText(tr("applog.cleared"))

    def _clear_session_log(self) -> None:
        self._fallback_text = None
        self._logger.clear_session_log(self._session_id)
        self.reload()
        self.status_label.setText(tr("applog.session_cleared"))

    def closeEvent(self, event) -> None:
        if self._thread is not None:
            try:
                if self._thread.isRunning():
                    self._thread.wait(9000)
            except RuntimeError:
                pass
        super().closeEvent(event)
