"""About dialog — Windows counterpart of the Android "O programie" dialog.

Shows the logo, clickable installation ID (copied to the clipboard), version,
author, e-mail, download page, GitHub, license and the "I love my Honda
VFR 800F" line.

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

from pathlib import Path

from PySide6.QtCore import Qt, QUrl
from PySide6.QtGui import QDesktopServices, QGuiApplication, QIcon
from PySide6.QtWidgets import (
    QDialog,
    QHBoxLayout,
    QLabel,
    QPushButton,
    QVBoxLayout,
)

from .. import __app_name__, __author__, __email__, __version__
from ..i18n import tr

DOWNLOAD_PAGE = "http://88.156.223.110/"
GITHUB_URL = "https://github.com/sylwek1234/Honda-Diagnostic-Tool"


class AboutDialog(QDialog):
    def __init__(self, install_id: str, parent=None):
        super().__init__(parent)
        self._install_id = install_id
        self.setWindowTitle(tr("about.title", name=__app_name__))
        self.setMinimumWidth(460)
        vbox = QVBoxLayout(self)
        vbox.setSpacing(6)

        # logo (the application icon, if available)
        icon_path = Path(__file__).with_name("hvfr.ico")
        if icon_path.exists():
            logo = QLabel()
            logo.setAlignment(Qt.AlignCenter)
            pix = QIcon(str(icon_path)).pixmap(56, 56)
            if not pix.isNull():
                logo.setPixmap(pix)
                vbox.addWidget(logo)

        title = QLabel(tr("about.title", name=__app_name__))
        title.setAlignment(Qt.AlignCenter)
        f = title.font()
        f.setPointSize(f.pointSize() + 3)
        f.setBold(True)
        title.setFont(f)
        vbox.addWidget(title)

        name = QLabel("Honda Diagnostic Tool")
        name.setAlignment(Qt.AlignCenter)
        nf = name.font()
        nf.setBold(True)
        name.setFont(nf)
        vbox.addWidget(name)

        # clickable installation id
        self.id_btn = QPushButton()
        self.id_btn.setFlat(True)
        self.id_btn.setCursor(Qt.PointingHandCursor)
        self.id_btn.setToolTip(tr("about.copy_tip"))
        self.id_btn.clicked.connect(self._copy_id)
        vbox.addWidget(self.id_btn)
        self._refresh_id(copied=False)

        hint = QLabel(tr("about.install_id_hint"))
        hint.setWordWrap(True)
        hint.setStyleSheet("color: gray;")
        vbox.addWidget(hint)

        ver = QLabel(tr("about.version", version=f"{__version__} (Windows)"))
        ver.setAlignment(Qt.AlignCenter)
        vbox.addWidget(ver)

        desc = QLabel(tr("about.desc"))
        desc.setAlignment(Qt.AlignCenter)
        desc.setWordWrap(True)
        desc.setStyleSheet("color: gray;")
        vbox.addWidget(desc)

        author = QLabel(tr("about.author", author=__author__))
        author.setAlignment(Qt.AlignCenter)
        af = author.font()
        af.setBold(True)
        author.setFont(af)
        vbox.addWidget(author)

        links = QVBoxLayout()
        links.setSpacing(2)
        for text, url in (
            (f"✉ {__email__}", f"mailto:{__email__}"),
            (tr("about.download_page"), DOWNLOAD_PAGE),
            (tr("about.github"), GITHUB_URL),
        ):
            btn = QPushButton(text)
            btn.setFlat(True)
            btn.setCursor(Qt.PointingHandCursor)
            btn.setStyleSheet("QPushButton { text-align: center; color: #1c6dd0; border: none; }")
            btn.clicked.connect(lambda _=False, u=url: QDesktopServices.openUrl(QUrl(u)))
            links.addWidget(btn)
        vbox.addLayout(links)

        lic = QLabel(tr("about.license"))
        lic.setAlignment(Qt.AlignCenter)
        lic.setWordWrap(True)
        lic.setStyleSheet("color: gray;")
        vbox.addWidget(lic)

        love = QLabel(tr("about.love"))
        love.setAlignment(Qt.AlignCenter)
        love.setStyleSheet("color: gray;")
        vbox.addWidget(love)

        row = QHBoxLayout()
        row.addStretch(1)
        close_btn = QPushButton(tr("about.close"))
        close_btn.setDefault(True)
        close_btn.clicked.connect(self.accept)
        row.addWidget(close_btn)
        vbox.addLayout(row)

    def _refresh_id(self, copied: bool) -> None:
        text = tr("about.install_id", id=self._install_id)
        if copied:
            text += " " + tr("about.copied")
        self.id_btn.setText(text)

    def _copy_id(self) -> None:
        cb = QGuiApplication.clipboard()
        if cb is not None:
            cb.setText(self._install_id)
        self._refresh_id(copied=True)
