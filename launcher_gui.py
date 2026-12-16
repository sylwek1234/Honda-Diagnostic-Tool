"""PyInstaller entry point - absolute imports only.

Build (build-exe.bat) uses THIS file, not ui/app.py, so that the package
context is preserved in the frozen application.

SPDX-License-Identifier: GPL-3.0-or-later
"""

import sys

from honda_vfr800f_diagnostic.ui.app import main

if __name__ == "__main__":
    sys.exit(main())
