"""Serial (KKL/FTDI) K-Line transport.

Works with any transparent K-Line USB adapter that exposes a COM port
(FTDI FT232RL, CH340, ...). The Honda wake-up pulse is generated with
serial break: TX low 70 ms, then high >=120 ms - the same approach used
by HondaECU (GPL-3.0) with FTDI hardware.

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

import time

from ..exceptions import KLineError
from .base import Transport

BREAK_SECONDS = 0.070
WAKE_HIGH_SECONDS = 0.130
BYTE_TIME = 10.0 / 10400.0  # 10 bits per byte at 10400 baud (~0.96 ms)


def list_ports() -> list[str]:
    """List available serial ports (COMx on Windows). pyserial is lazy-imported."""
    try:
        from serial.tools import list_ports as _lp
    except ImportError as exc:  # pragma: no cover
        raise KLineError("pyserial is not installed (pip install pyserial)") from exc
    return [p.device for p in _lp.comports()]


class SerialKLineTransport(Transport):
    def __init__(
        self,
        port: str,
        baudrate: int = 10400,
        echo: bool = True,
    ):
        self.port_name = port
        self.baudrate = baudrate
        self.echo = echo
        self._ser = None

    @property
    def is_open(self) -> bool:
        return self._ser is not None and self._ser.is_open

    def open(self) -> None:
        if self.is_open:
            return
        import serial  # lazy import so the simulator runs without pyserial

        self._ser = serial.Serial(
            port=self.port_name,
            baudrate=self.baudrate,
            bytesize=serial.EIGHTBITS,
            parity=serial.PARITY_NONE,
            stopbits=serial.STOPBITS_ONE,
            timeout=0.05,
            write_timeout=1.0,
        )

    def close(self) -> None:
        if self._ser is not None:
            self._ser.close()
            self._ser = None

    def write(self, data: bytes) -> None:
        assert self._ser is not None, "transport not open"
        self._ser.reset_input_buffer()
        self._ser.write(data)
        self._ser.flush()
        # Let the transmission drain before reading the reply/echo.
        time.sleep(len(data) * BYTE_TIME * 1.2 + 0.002)

    def read(self, n: int, timeout: float) -> bytes:
        assert self._ser is not None, "transport not open"
        self._ser.timeout = max(timeout, 0.01)
        return self._ser.read(n)

    def wake_pulse(self) -> None:
        assert self._ser is not None, "transport not open"
        self._ser.send_break(duration=BREAK_SECONDS)
        time.sleep(WAKE_HIGH_SECONDS)
        self._ser.reset_input_buffer()
