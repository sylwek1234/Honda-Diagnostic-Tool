"""Application-wide light/dark theme (Fusion palette + a small stylesheet).

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

from PySide6.QtGui import QColor, QPalette
from PySide6.QtWidgets import QApplication

DARK_STYLESHEET = """
QToolTip { color: #e6e6e6; background-color: #2b2b2b; border: 1px solid #555; }
QPlainTextEdit, QTextEdit, QListWidget {
    background-color: #1b1b1b;
    color: #e6e6e6;
    border: 1px solid #444;
}
QGroupBox {
    border: 1px solid #4a4a4a;
    border-radius: 4px;
    margin-top: 10px;
    padding-top: 6px;
}
QGroupBox::title {
    subcontrol-origin: margin;
    left: 8px;
    padding: 0 4px;
}
QComboBox, QPushButton, QLineEdit {
    background-color: #2d2d2d;
    color: #e6e6e6;
    border: 1px solid #555;
    border-radius: 3px;
    padding: 3px 8px;
}
QPushButton:hover { background-color: #3a3a3a; }
QPushButton:disabled { color: #888; background-color: #262626; }
QProgressBar {
    border: 1px solid #555;
    border-radius: 3px;
    text-align: center;
    background-color: #222;
    color: #e6e6e6;
}
QProgressBar::chunk { background-color: #1c6dd0; }
QScrollBar:horizontal, QScrollBar:vertical { background: #222; }
QScrollBar::handle:horizontal, QScrollBar::handle:vertical {
    background: #555; border-radius: 3px; min-height: 14px; min-width: 14px;
}
QMenuBar, QMenu { background-color: #262626; color: #e6e6e6; }
QMenu::item:selected { background-color: #1c6dd0; }
"""

_light_palette: QPalette | None = None


def _dark_palette() -> QPalette:
    pal = QPalette()
    window = QColor(45, 45, 45)
    base = QColor(30, 30, 30)
    alt = QColor(52, 52, 52)
    text = QColor(230, 230, 230)
    accent = QColor(28, 109, 208)
    for group in (QPalette.Active, QPalette.Inactive, QPalette.Disabled):
        pal.setColor(group, QPalette.Window, window)
        pal.setColor(group, QPalette.WindowText, text)
        pal.setColor(group, QPalette.Base, base)
        pal.setColor(group, QPalette.AlternateBase, alt)
        pal.setColor(group, QPalette.Text, text)
        pal.setColor(group, QPalette.Button, QColor(52, 52, 52))
        pal.setColor(group, QPalette.ButtonText, text)
        pal.setColor(group, QPalette.ToolTipBase, alt)
        pal.setColor(group, QPalette.ToolTipText, text)
        pal.setColor(group, QPalette.Highlight, accent)
        pal.setColor(group, QPalette.HighlightedText, QColor(255, 255, 255))
        pal.setColor(group, QPalette.PlaceholderText, QColor(150, 150, 150))
    pal.setColor(QPalette.Disabled, QPalette.Text, QColor(130, 130, 130))
    pal.setColor(QPalette.Disabled, QPalette.ButtonText, QColor(130, 130, 130))
    pal.setColor(QPalette.Disabled, QPalette.WindowText, QColor(130, 130, 130))
    return pal


def apply_theme(dark: bool) -> None:
    """Apply the light or dark palette app-wide (safe before any window exists)."""
    global _light_palette
    app = QApplication.instance()
    if app is None:
        return
    if app.style().objectName().lower() != "fusion":
        app.setStyle("Fusion")
    if _light_palette is None:
        _light_palette = QPalette(app.palette())
    if dark:
        app.setPalette(_dark_palette())
        app.setStyleSheet(DARK_STYLESHEET)
    else:
        app.setPalette(_light_palette)
        app.setStyleSheet("")
