"""Honda ECU session: wake-up, init, live tables, DTC (PEP/SPC family).

Command reference: HondaECU (GPL-3.0). DTC read/clear format is our
convention pending on-bike verification (M5) - marked experimental.

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

import time

from ..exceptions import MaxRetriesError
from ..frames import (
    CMD_CLEAR_DTC,
    CMD_ENTER_DIAG,
    CMD_READ_RANGE,
    CMD_READ_TABLE,
    DIAG_MODE_NORMAL,
    TYPE_DIAG,
    WAKE_TYPE,
)
from ..link import KLineLink
from .decode import decode_live, decode_o2

# Candidate "main" live tables, richest first (HondaECU auto-detects the same way)
LIVE_TABLE_CANDIDATES = (0x11, 0x17, 0x13, 0x10)
LIVE_PAYLOAD_SIZES = {0x10: 17, 0x11: 20, 0x13: 14, 0x17: 19}

O2_TABLES = {1: 0x20, 2: 0x21}


class HondaECU:
    def __init__(self, link: KLineLink):
        self.link = link
        self.initialized = False
        self.live_table: int | None = None
        self.last_activity = 0.0

    # -- session -----------------------------------------------------------
    def wake_and_init(self, attempts: int = 3) -> bool:
        """Wake the ECU (break pulse + wake frame) and enter diagnostic mode."""
        for _ in range(attempts):
            self.link.transport.wake_pulse()
            try:
                wake = self.link.send_request(
                    bytes([WAKE_TYPE]), bytes([TYPE_DIAG]), retries=0, timeout=0.6
                )
            except MaxRetriesError:
                continue
            if wake.rdata[:1] != bytes([TYPE_DIAG]):
                continue
            self.link.send_request(
                bytes([TYPE_DIAG]),
                bytes([CMD_ENTER_DIAG, DIAG_MODE_NORMAL]),
                retries=2,
            )
            self.initialized = True
            self.last_activity = time.monotonic()
            return True
        self.initialized = False
        return False

    def ensure_awake(self, max_idle: float = 1.2) -> None:
        """Keep-alive: re-initialise when idle too long (ECU sleeps after ~2 s)."""
        if not self.initialized or (time.monotonic() - self.last_activity) > max_idle:
            if not self.wake_and_init():
                raise MaxRetriesError("ECU did not wake up")

    def _table_request(self, cmd: int, tid: int, extra: bytes = b"") -> bytes:
        self.ensure_awake()
        req_data = bytes([cmd, tid]) + extra
        result = self.link.send_request(bytes([TYPE_DIAG]), req_data)
        self.last_activity = time.monotonic()
        return result.payload_for(req_data)

    # -- data --------------------------------------------------------------
    def ecm_id(self) -> bytes:
        """ECM identification table (0x00)."""
        return self._table_request(CMD_READ_TABLE, 0x00)

    def read_table(self, table_id: int) -> bytes:
        return self._table_request(CMD_READ_TABLE, table_id)

    def read_range(self, table_id: int, start: int, end: int) -> bytes:
        return self._table_request(CMD_READ_RANGE, table_id, bytes([start, end]))

    def detect_live_table(self) -> int:
        """Find which main live table this ECU answers with."""
        for tid in LIVE_TABLE_CANDIDATES:
            payload = self.read_table(tid)
            if len(payload) == LIVE_PAYLOAD_SIZES[tid]:
                self.live_table = tid
                return tid
        raise MaxRetriesError("no supported live table found (0x10/0x11/0x13/0x17)")

    def read_live(self, table_id: int | None = None) -> dict:
        tid = table_id or self.live_table or self.detect_live_table()
        payload = self.read_table(tid)
        if len(payload) != LIVE_PAYLOAD_SIZES[tid]:
            self.live_table = None
            raise MaxRetriesError(f"unexpected payload size for table 0x{tid:02X}")
        return decode_live(tid, payload)

    def read_o2(self, side: int = 1) -> dict:
        tid = O2_TABLES[side]
        payload = self._table_request(CMD_READ_TABLE, tid)
        if len(payload) != 3:
            raise MaxRetriesError(f"unexpected O2 payload for table 0x{tid:02X}")
        return decode_o2(tid, payload)

    # -- DTC (experimental: format verified against real 38770-MJM 2026-12) -
    def read_dtcs(self) -> list[int]:
        """Read DTCs from the ECM ID table.

        Layout observed on the real 38770-MJM (soft 01017A):
            payload = [01 01 7A 01 03 | DTC-area...]
        DTC area: byte 5 = fault count, bytes 6.. = codes; zeros = no faults.
        Zero bytes are never valid codes - filtered out.
        """
        payload = self.ecm_id()
        if len(payload) < 6:
            return []
        count = min(payload[5], 64)
        codes = [c for c in payload[6 : 6 + count] if c != 0]
        return codes

    def clear_dtcs(self) -> None:
        """Clear stored DTCs (experimental command)."""
        self.ensure_awake()
        req_data = bytes([CMD_CLEAR_DTC])
        result = self.link.send_request(bytes([TYPE_DIAG]), req_data)
        self.last_activity = time.monotonic()
        # any valid frame is treated as acknowledgement
        _ = result.payload_for(req_data)
