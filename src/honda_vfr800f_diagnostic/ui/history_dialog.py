"""Session history panel/window — Windows counterpart of Android ``ui/HistoryDialog.kt``.

``HistoryPanel`` is embedded directly in the History tab: one row per saved
session with label, time span, samples/DTC/ECM stats and buttons:
▶ Odtwórz, Podsumowanie, Log, 🗑 (delete with confirmation), Udostępnij (.hvfr)
and Log sesji (full text log).

``HistoryDialog`` is a thin modal wrapper around the same panel (kept for
standalone use and tests).

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

from collections.abc import Callable

from PySide6.QtCore import Qt
from PySide6.QtWidgets import (
    QDialog,
    QFrame,
    QHBoxLayout,
    QLabel,
    QMessageBox,
    QPushButton,
    QScrollArea,
    QVBoxLayout,
    QWidget,
)

from ..i18n import tr


class SessionRow(QFrame):
    """One saved session with its action buttons."""

    def __init__(self, meta: dict, handlers: dict, parent=None):
        super().__init__(parent)
        self.meta = dict(meta)
        self.setFrameShape(QFrame.NoFrame)
        self.setStyleSheet(
            "SessionRow { border-bottom: 1px solid rgba(127,127,127,0.35); }"
        )
        vbox = QVBoxLayout(self)
        vbox.setContentsMargins(4, 8, 4, 10)
        vbox.setSpacing(4)

        sid = meta.get("id")
        label_text = (meta.get("label") or "").strip() or tr("hist.session_word")
        ended = meta.get("ended") or tr("hist.ongoing")

        top = QHBoxLayout()
        self.label_lbl = QLabel(label_text)
        f = self.label_lbl.font()
        f.setBold(True)
        self.label_lbl.setFont(f)
        color = "#0a84ff" if "symulator" in label_text.lower() else "#30a14e"
        self.label_lbl.setStyleSheet(f"color: {color};")
        top.addWidget(self.label_lbl)
        top.addStretch(1)
        self.span_lbl = QLabel(f"{meta.get('started', '')} → {ended}")
        top.addWidget(self.span_lbl)
        vbox.addLayout(top)

        stats = QHBoxLayout()
        stats.setSpacing(8)
        self.samples_lbl = QLabel(tr("hist.row_samples", n=meta.get("n_samples", 0)))
        stats.addWidget(self.samples_lbl)
        dot = QLabel("•")
        stats.addWidget(dot)
        dtc_n = int(meta.get("dtc_count", 0) or 0)
        self.dtc_lbl = QLabel(tr("hist.row_dtc", n=dtc_n))
        if dtc_n > 0:
            self.dtc_lbl.setStyleSheet("color: #ff453a; font-weight: bold;")
        stats.addWidget(self.dtc_lbl)
        ecm = (meta.get("ecm_id") or "").strip()
        if ecm:
            stats.addWidget(QLabel("•"))
            self.ecm_lbl = QLabel(f"ECM: {ecm}")
            stats.addWidget(self.ecm_lbl)
        stats.addStretch(1)
        vbox.addLayout(stats)

        actions = QHBoxLayout()
        actions.setSpacing(6)
        self.replay_btn = QPushButton(tr("hist.row_replay"))
        self.replay_btn.clicked.connect(lambda: handlers["replay"](sid))
        actions.addWidget(self.replay_btn)
        self.summary_btn = QPushButton(tr("hist.row_summary"))
        self.summary_btn.clicked.connect(lambda: handlers["summary"](sid))
        actions.addWidget(self.summary_btn)
        self.log_btn = QPushButton(tr("hist.row_log"))
        self.log_btn.clicked.connect(lambda: handlers["log"](sid))
        actions.addWidget(self.log_btn)
        self.delete_btn = QPushButton(tr("hist.row_delete"))
        self.delete_btn.setToolTip(tr("hist.row_delete_tip"))
        self.delete_btn.setStyleSheet("color: #ff453a;")
        self.delete_btn.clicked.connect(lambda: handlers["delete"](sid))
        actions.addWidget(self.delete_btn)
        actions.addStretch(1)
        vbox.addLayout(actions)

        exports = QHBoxLayout()
        exports.setSpacing(6)
        self.share_btn = QPushButton(tr("hist.row_share"))
        self.share_btn.clicked.connect(lambda: handlers["share"](sid))
        exports.addWidget(self.share_btn)
        self.full_log_btn = QPushButton(tr("hist.row_full_log"))
        self.full_log_btn.clicked.connect(lambda: handlers["full_log"](sid))
        exports.addWidget(self.full_log_btn)
        exports.addStretch(1)
        vbox.addLayout(exports)


class HistoryPanel(QWidget):
    """History content: header (title, count, Import), message, session rows.

    ``db_path`` may be a string or a zero-argument callable (so the embedding
    window can change its DB path at runtime).
    """

    def __init__(
        self,
        db_path: str | Callable[[], str],
        *,
        on_replay=None,
        on_summary=None,
        on_open_log=None,
        on_share_session=None,
        on_share_full_log=None,
        on_delete=None,
        on_import=None,
        on_close=None,
        embedded: bool = False,
        parent=None,
    ):
        super().__init__(parent)
        self._db_path = db_path
        self.embedded = embedded
        self.selected_sid: int | None = None
        self._cb = {
            "replay": on_replay,
            "summary": on_summary,
            "log": on_open_log,
            "share": on_share_session,
            "full_log": on_share_full_log,
            "delete": on_delete,
            "import": on_import,
        }
        self.rows: list[SessionRow] = []
        self._sessions: list[dict] = []

        outer = QVBoxLayout(self)
        if embedded:
            outer.setContentsMargins(0, 4, 0, 0)
        else:
            outer.setContentsMargins(14, 10, 14, 10)
        outer.setSpacing(8)

        header = QHBoxLayout()
        self.title_label = QLabel(tr("hist.dialog_title"))
        tf = self.title_label.font()
        tf.setBold(True)
        tf.setPointSizeF(tf.pointSizeF() + 2.0)
        self.title_label.setFont(tf)
        header.addWidget(self.title_label)
        self.count_label = QLabel("")
        self.count_label.setStyleSheet("color: gray;")
        header.addWidget(self.count_label)
        header.addStretch(1)
        self.import_btn = QPushButton(tr("hist.dialog_import"))
        self.import_btn.clicked.connect(self._import)
        header.addWidget(self.import_btn)
        self.close_btn: QPushButton | None = None
        if on_close is not None:
            self.close_btn = QPushButton(tr("hist.dialog_close"))
            self.close_btn.clicked.connect(on_close)
            header.addWidget(self.close_btn)
        outer.addLayout(header)

        self.message_label = QLabel("")
        self.message_label.setWordWrap(True)
        self.message_label.setVisible(False)
        outer.addWidget(self.message_label)

        self.empty_label = QLabel(tr("hist.empty"))
        self.empty_label.setAlignment(Qt.AlignCenter)
        self.empty_label.setWordWrap(True)
        self.empty_label.setStyleSheet("color: gray;")
        outer.addWidget(self.empty_label, 1)

        self.scroll = QScrollArea()
        self.scroll.setWidgetResizable(True)
        self.scroll.setFrameShape(QFrame.NoFrame)
        self._list_host = QWidget()
        self._list_layout = QVBoxLayout(self._list_host)
        self._list_layout.setContentsMargins(0, 0, 0, 0)
        self._list_layout.setSpacing(0)
        self._list_layout.addStretch(1)
        self.scroll.setWidget(self._list_host)
        outer.addWidget(self.scroll, 1)

        self.refresh()

    # -- data ---------------------------------------------------------------
    def _resolve_db_path(self) -> str:
        p = self._db_path
        return p() if callable(p) else p

    def refresh(self) -> None:
        try:
            from ..core.storage import SessionStore
            store = SessionStore(self._resolve_db_path())
            sessions = store.list_sessions()
            store.close()
        except Exception as exc:
            self._sessions = []
            self.set_message(tr("hist.db_unavailable", err=exc), error=True)
            sessions = []
        self._sessions = sessions
        while self._list_layout.count():
            item = self._list_layout.takeAt(0)
            widget = item.widget()
            if widget is not None:
                widget.deleteLater()
        self.rows = []
        self.count_label.setText(f"({len(sessions)})" if sessions else "")
        has = bool(sessions)
        self.empty_label.setVisible(not has)
        self.scroll.setVisible(has)
        if has:
            handlers = {
                "replay": lambda sid: self._call("replay", sid),
                "summary": lambda sid: self._call("summary", sid),
                "log": lambda sid: self._call("log", sid),
                "share": self._share,
                "full_log": self._full_log,
                "delete": self._delete,
            }
            for meta in sessions:
                row = SessionRow(meta, handlers)
                self._list_layout.addWidget(row)
                self.rows.append(row)
            self._list_layout.addStretch(1)

    def session(self, session_id: int) -> dict | None:
        for meta in self._sessions:
            if meta.get("id") == session_id:
                return meta
        return None

    def set_message(self, text: str | None, error: bool = False) -> None:
        if not text:
            self.message_label.setVisible(False)
            self.message_label.setText("")
            return
        self.message_label.setText(text)
        if error:
            self.message_label.setStyleSheet(
                "background-color: rgba(255,69,58,0.18); padding: 6px; border-radius: 4px;"
            )
        else:
            self.message_label.setStyleSheet(
                "background-color: rgba(48,209,88,0.16); padding: 6px; border-radius: 4px;"
            )
        self.message_label.setVisible(True)

    # -- actions ------------------------------------------------------------
    def _call(self, key: str, sid: int):
        self.selected_sid = sid
        cb = self._cb.get(key)
        if cb is not None:
            cb(sid)

    @staticmethod
    def _is_error(msg: str | None) -> bool:
        low = (msg or "").lower()
        return "nie uda" in low or "could not" in low or "błąd" in low

    def _import(self) -> None:
        cb = self._cb.get("import")
        if cb is None:
            return
        msg = cb()
        self.refresh()
        self.set_message(msg, error=self._is_error(msg))

    def _share(self, sid: int) -> None:
        self.selected_sid = sid
        cb = self._cb.get("share")
        if cb is None:
            return
        msg = cb(sid)
        self.set_message(msg, error=self._is_error(msg))

    def _full_log(self, sid: int) -> None:
        self.selected_sid = sid
        cb = self._cb.get("full_log")
        if cb is None:
            return
        msg = cb(sid)
        self.set_message(msg, error=self._is_error(msg))

    def _confirm_delete(self, meta: dict) -> bool:
        box = QMessageBox(self)
        box.setIcon(QMessageBox.Warning)
        box.setWindowTitle(tr("hist.delete_confirm_title"))
        box.setText(tr(
            "hist.delete_confirm_text",
            id=meta.get("id"),
            started=meta.get("started", ""),
            n=meta.get("n_samples", 0),
        ))
        delete_btn = box.addButton(tr("hist.delete_btn"), QMessageBox.DestructiveRole)
        box.addButton(tr("common.cancel"), QMessageBox.RejectRole)
        box.exec()
        return box.clickedButton() is delete_btn

    def _delete(self, sid: int) -> None:
        self.selected_sid = sid
        meta = self.session(sid)
        if meta is None or not self._confirm_delete(meta):
            return
        cb = self._cb.get("delete")
        msg = cb(sid) if cb is not None else None
        self.refresh()
        self.set_message(msg, error=self._is_error(msg))


class HistoryDialog(QDialog):
    """Modal wrapper around ``HistoryPanel`` (standalone use / tests)."""

    def __init__(
        self,
        db_path: str | Callable[[], str],
        *,
        on_replay=None,
        on_summary=None,
        on_open_log=None,
        on_share_session=None,
        on_share_full_log=None,
        on_delete=None,
        on_import=None,
        parent=None,
    ):
        super().__init__(parent)
        self.setWindowTitle(tr("hist.dialog_title"))
        self.setMinimumWidth(640)
        self.resize(900, 660)
        outer = QVBoxLayout(self)
        outer.setContentsMargins(0, 0, 0, 0)
        self.panel = HistoryPanel(
            db_path,
            on_replay=on_replay,
            on_summary=on_summary,
            on_open_log=on_open_log,
            on_share_session=on_share_session,
            on_share_full_log=on_share_full_log,
            on_delete=on_delete,
            on_import=on_import,
            on_close=self.accept,
            parent=self,
        )
        outer.addWidget(self.panel)

    # convenience delegates (same API as the old single-class dialog)
    @property
    def rows(self) -> list[SessionRow]:
        return self.panel.rows

    @property
    def empty_label(self) -> QLabel:
        return self.panel.empty_label

    @property
    def scroll(self) -> QScrollArea:
        return self.panel.scroll

    @property
    def message_label(self) -> QLabel:
        return self.panel.message_label

    @property
    def count_label(self) -> QLabel:
        return self.panel.count_label

    @property
    def import_btn(self) -> QPushButton:
        return self.panel.import_btn

    @property
    def close_btn(self) -> QPushButton | None:
        return self.panel.close_btn

    def refresh(self) -> None:
        self.panel.refresh()

    def session(self, session_id: int) -> dict | None:
        return self.panel.session(session_id)

    def set_message(self, text: str | None, error: bool = False) -> None:
        self.panel.set_message(text, error)
