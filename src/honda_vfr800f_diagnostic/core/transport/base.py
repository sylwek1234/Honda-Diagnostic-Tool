"""Transport abstraction for the K-Line physical layer.

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

from abc import ABC, abstractmethod


class Transport(ABC):
    """Byte transport between the app and the K-Line bus.

    Implementations must behave like a transparent serial pipe:
    writes go onto the bus, reads return bytes as they arrive
    (including the echo of our own transmissions on KKL adapters).
    """

    @abstractmethod
    def open(self) -> None: ...

    @abstractmethod
    def close(self) -> None: ...

    @property
    @abstractmethod
    def is_open(self) -> bool: ...

    @abstractmethod
    def write(self, data: bytes) -> None:
        """Put bytes on the bus."""

    @abstractmethod
    def read(self, n: int, timeout: float) -> bytes:
        """Read up to n bytes; return fewer bytes only on timeout."""

    def wake_pulse(self) -> None:
        """Generate the Honda wake-up pulse (K low 70 ms, high >=120 ms).

        Transport-specific; the virtual ECU and the FTDI/KKL adapter
        implement this differently.
        """
        raise NotImplementedError("this transport cannot generate a wake pulse")

    def __enter__(self) -> "Transport":
        self.open()
        return self

    def __exit__(self, *exc) -> None:
        self.close()
