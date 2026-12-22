"""Settings dialog: dark mode, live values (max 8), autoconnect, session/log
saving and KKL adapter echo — the Windows counterpart of Android
``ui/SettingsDialog.kt``. Every switch applies immediately and is persisted.

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

from PySide6.QtCore import Qt
from PySide6.QtWidgets import (
    QCheckBox,
    QDialog,
    QGridLayout,
    QHBoxLayout,
    QLabel,
    QPushButton,
    QScrollArea,
    QVBoxLayout,
    QWidget,
)

from .. import i18n
from ..core import live_cells
from ..i18n import tr


class SettingsDialog(QDialog):
    def __init__(self, data: dict, on_change, parent=None):
        super().__init__(parent)
        self._on_change = on_change
        self._cells = set(live_cells.enabled(data.get("live_cells", live_cells.DEFAULT)))
        self.setWindowTitle(tr("settings.title"))
        self.setMinimumWidth(560)
        self.resize(620, 640)

        outer = QVBoxLayout(self)
        body = QWidget()
        vbox = QVBoxLayout(body)
        vbox.setSpacing(12)

        # -- dark mode ------------------------------------------------------
        self.dark_check = self._add_switch(
            vbox, tr("settings.dark"), tr("settings.dark_desc"),
            bool(data.get("dark_theme", False)),
            lambda checked: self._changed("dark_theme", checked),
        )

        # -- live values selection (max 8) ----------------------------------
        self.live_title = QLabel()
        self.live_title.setStyleSheet("font-weight: bold;")
        vbox.addWidget(self.live_title)
        live_desc = QLabel(tr("settings.live_desc"))
        live_desc.setWordWrap(True)
        live_desc.setStyleSheet("color: gray;")
        vbox.addWidget(live_desc)
        grid = QGridLayout()
        self.cell_checks: dict[str, QCheckBox] = {}
        for i, key in enumerate(live_cells.ORDER):
            cb = QCheckBox(tr(live_cells.label_key(key)))
            cb.setChecked(key in self._cells)
            cb.toggled.connect(lambda checked, k=key: self._toggle_cell(k, checked))
            grid.addWidget(cb, i // 2, i % 2)
            self.cell_checks[key] = cb
        vbox.addLayout(grid)
        self._refresh_cells()

        # -- switches -------------------------------------------------------
        self.autoconnect_check = self._add_switch(
            vbox, tr("settings.autoconnect"), tr("settings.autoconnect_desc"),
            bool(data.get("autoconnect", True)),
            lambda checked: self._changed("autoconnect", checked),
        )
        self.save_sessions_check = self._add_switch(
            vbox, tr("settings.save_sessions"), tr("settings.save_sessions_desc"),
            bool(data.get("save_sessions", True)),
            lambda checked: self._changed("save_sessions", checked),
        )
        self.save_logs_check = self._add_switch(
            vbox, tr("settings.save_logs"), tr("settings.save_logs_desc"),
            bool(data.get("save_logs", True)),
            lambda checked: self._changed("save_logs", checked),
        )
        self.echo_check = self._add_switch(
            vbox, tr("settings.echo"), tr("settings.echo_desc"),
            bool(data.get("echo_mode", True)),
            lambda checked: self._changed("echo_mode", checked),
        )
        vbox.addStretch(1)

        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setFrameShape(QScrollArea.NoFrame)
        scroll.setWidget(body)
        outer.addWidget(scroll, 1)

        row = QHBoxLayout()
        row.addStretch(1)
        close_btn = QPushButton(tr("settings.close"))
        close_btn.setDefault(True)
        close_btn.clicked.connect(self.accept)
        row.addWidget(close_btn)
        outer.addLayout(row)

    def _add_switch(self, parent_layout, title: str, desc: str, checked: bool, on_toggle) -> QCheckBox:
        holder = QVBoxLayout()
        holder.setSpacing(2)
        cb = QCheckBox(title)
        cb.setChecked(checked)
        f = cb.font()
        f.setBold(True)
        cb.setFont(f)
        cb.toggled.connect(on_toggle)
        holder.addWidget(cb)
        lbl = QLabel(desc)
        lbl.setWordWrap(True)
        lbl.setStyleSheet("color: gray;")
        lbl.setContentsMargins(20, 0, 0, 0)
        holder.addWidget(lbl)
        parent_layout.addLayout(holder)
        return cb

    def _toggle_cell(self, key: str, checked: bool) -> None:
        before = set(self._cells)
        if checked:
            self._cells = live_cells.toggle(self._cells, key)
        else:
            self._cells = live_cells.toggle(self._cells, key)
        if self._cells == before:
            # rejected (limit reached) - revert the checkbox visual
            self.cell_checks[key].blockSignals(True)
            self.cell_checks[key].setChecked(key in self._cells)
            self.cell_checks[key].blockSignals(False)
            return
        self._refresh_cells()
        self._changed("live_cells", live_cells.enabled(self._cells))

    def _refresh_cells(self) -> None:
        count = len(self._cells)
        self.live_title.setText(tr("settings.live_title", n=count, max=live_cells.MAX))
        for key, cb in self.cell_checks.items():
            checked = key in self._cells
            cb.blockSignals(True)
            cb.setChecked(checked)
            cb.setEnabled(checked or count < live_cells.MAX)
            cb.blockSignals(False)

    def _changed(self, key: str, value) -> None:
        if self._on_change is not None:
            self._on_change(key, value)
