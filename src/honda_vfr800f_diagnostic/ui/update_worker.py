"""Background threads for the update check and download (UI stays responsive).

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

import threading

from PySide6.QtCore import QThread, Signal

from ..core import updater


class UpdateCheckThread(QThread):
    """Fetch the manifest and compare versions off the GUI thread."""

    found = Signal(object)   # updater.UpdateInfo | None
    failed = Signal(str)

    def __init__(self, url: str, current: str, parent=None):
        super().__init__(parent)
        self._url = url
        self._current = current

    def run(self) -> None:  # noqa: D401 - Qt entry point
        try:
            info = updater.check_for_update(current=self._current, url=self._url)
        except Exception as exc:  # never let a thread die silently
            self.failed.emit(str(exc))
            return
        self.found.emit(info)


class UpdateDownloadThread(QThread):
    """Download the new EXE with progress and cancellation."""

    progressed = Signal(int, int)  # bytes done, total (0 = unknown)
    done = Signal(str)             # local path
    failed = Signal(str)
    cancelled = Signal()

    def __init__(self, info: updater.UpdateInfo, parent=None):
        super().__init__(parent)
        self._info = info
        self._cancel = threading.Event()

    def cancel(self) -> None:
        self._cancel.set()

    def run(self) -> None:  # noqa: D401 - Qt entry point
        try:
            path = updater.download(self._info, progress=self._on_progress)
        except updater.UpdateCancelled:
            self.cancelled.emit()
            return
        except Exception as exc:
            self.failed.emit(str(exc))
            return
        self.done.emit(str(path))

    def _on_progress(self, done: int, total: int) -> bool:
        self.progressed.emit(done, total)
        return not self._cancel.is_set()
