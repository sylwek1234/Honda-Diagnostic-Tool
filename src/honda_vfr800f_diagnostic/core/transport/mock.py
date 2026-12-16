"""Mock transport hosting a VirtualECU - full stack without hardware.

Behaves like a KKL adapter: echoes everything written (single-wire bus)
and injects the virtual ECU's response right after the echo.

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

from ...sim.ecu import VirtualECU
from .base import Transport


class MockEcuTransport(Transport):
    def __init__(self, ecu: VirtualECU | None = None, echo: bool = True):
        self.ecu = ecu or VirtualECU()
        self.echo = echo
        self._rx = bytearray()
        self._open = False

    @property
    def is_open(self) -> bool:
        return self._open

    def open(self) -> None:
        self._open = True

    def close(self) -> None:
        self._open = False
        self._rx.clear()

    def write(self, data: bytes) -> None:
        response = self.ecu.process(data)
        if self.echo:
            self._rx += data
        self._rx += response

    def read(self, n: int, timeout: float) -> bytes:
        chunk = bytes(self._rx[:n])
        del self._rx[:n]
        return chunk

    def wake_pulse(self) -> None:
        self.ecu.on_break()
