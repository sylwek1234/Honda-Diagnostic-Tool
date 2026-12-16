"""GUI entry point.

    hvfr-gui              real hardware (choose COM port in the window)
    hvfr-gui --sim        virtual ECU - try the whole GUI without the bike

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

import argparse
import sys

from PySide6.QtWidgets import QApplication

from .. import __app_name__, __version__, i18n
from .main_window import MainWindow

# QApplication exit code that means "the user changed the language - restart".
RESTART_EXIT_CODE = 1359


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="hvfr-gui", description=f"{__app_name__} v{__version__}")
    parser.add_argument("--sim", action="store_true", help="run against the virtual ECU")
    args = parser.parse_args(argv)

    i18n.set_language(i18n.load_saved_language())

    app = QApplication(sys.argv if argv is None else [sys.argv[0], *argv])
    code = RESTART_EXIT_CODE
    while code == RESTART_EXIT_CODE:
        window = MainWindow(sim_mode=args.sim)
        _apply_window_icon(window)
        window.show()
        code = app.exec()
    return code


def _apply_window_icon(window) -> None:
    """Use the packaged .ico when available (dev tree and PyInstaller builds)."""
    from pathlib import Path

    from PySide6.QtGui import QIcon

    icon_path = Path(__file__).with_name("hvfr.ico")
    if icon_path.exists():
        window.setWindowIcon(QIcon(str(icon_path)))


if __name__ == "__main__":
    sys.exit(main())
