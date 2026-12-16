"""Reliable request/response layer over a K-Line transport.

Handles echo suppression (KKL adapters loop the single-wire K-Line back to RX),
frame framing, checksum validation and retries.

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

from .exceptions import ChecksumError, KLineTimeout, MaxRetriesError, ProtocolError
from .transport.base import Transport
from . import frames


class RequestResult:
    __slots__ = ("rmtype", "rdata", "raw")

    def __init__(self, rmtype: bytes, rdata: bytes, raw: bytes):
        self.rmtype = rmtype  # response TYPE bytes
        self.rdata = rdata  # echo of request DATA + payload
        self.raw = raw  # full frame bytes

    def payload_for(self, request_data: bytes) -> bytes:
        """Response payload = rdata without the echoed request DATA."""
        n = len(request_data)
        if self.rdata[:n] == request_data:
            return self.rdata[n:]
        return self.rdata

    def __repr__(self) -> str:  # pragma: no cover - debug helper
        return f"RequestResult(rmtype={self.rmtype.hex()}, rdata={self.rdata.hex()})"


class KLineLink:
    def __init__(
        self,
        transport: Transport,
        echo: bool = True,
        response_timeout: float = 0.5,
        retries: int = 10,
    ):
        self.transport = transport
        self.echo = echo
        self.response_timeout = response_timeout
        self.retries = retries
        self.tx_count = 0
        self.rx_count = 0
        self.on_frame = None  # optional callback: (direction: "tx"|"rx", frame: bytes)

    def _read_exact(self, n: int, timeout: float) -> bytes | None:
        buf = self.transport.read(n, timeout)
        if len(buf) != n:
            return None
        return buf

    def send_request(
        self,
        mtype: bytes,
        data: bytes = b"",
        retries: int | None = None,
        timeout: float | None = None,
    ) -> RequestResult:
        """Send a request and return a validated response.

        Raises MaxRetriesError when the ECU does not answer properly.
        """
        retries = self.retries if retries is None else retries
        timeout = self.response_timeout if timeout is None else timeout
        msg = frames.build_request(mtype, data)
        type_len = len(mtype)

        last_error: Exception | None = None
        for _ in range(retries + 1):
            self.transport.write(msg)
            self.tx_count += len(msg)
            if self.on_frame:
                self.on_frame("tx", msg)

            # K-Line is half duplex over a single wire: KKL adapters loop our
            # own transmission back to RX. Discard it before reading the reply.
            if self.echo and self._read_exact(len(msg), timeout) is None:
                last_error = KLineTimeout("no echo from adapter")
                continue

            head = self._read_exact(type_len + 1, timeout)
            if head is None:
                last_error = KLineTimeout("no response header")
                continue
            rmtype, length = head[:type_len], head[type_len]
            # NOTE: the response TYPE header is NOT validated - Honda's
            # convention differs per command family (diagnostic frames echo
            # type&0x0F, flash/security frames do not always). The real gate
            # is frame length + checksum, exactly like the proven HondaECU
            # reference implementation.
            if length < type_len + 3:
                last_error = ProtocolError(
                    f"bad response length {length} (header {rmtype.hex()})"
                )
                continue

            rest = self._read_exact(length - type_len - 1, timeout)
            if rest is None:
                last_error = KLineTimeout("truncated response")
                continue

            frame = head + rest
            self.rx_count += len(frame)
            if self.on_frame:
                self.on_frame("rx", frame)
            if not frames.validate_frame(frame):
                last_error = ChecksumError(f"bad checksum: {frame.hex()}")
                continue

            return RequestResult(rmtype, frame[type_len + 1 : -1], frame)

        raise MaxRetriesError(f"no valid response after {retries + 1} attempts") from last_error
