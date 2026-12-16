"""Honda K-Line frame building and parsing (Keihin PEP/SPC family).

Frame layout
------------
    request:   TYPE...  LEN  DATA...  CKSUM
    response:  TYPE'...  LEN  DATA...  CKSUM

    TYPE' = request TYPE & 0x0F (per byte, e.g. 0x72 -> 0x02, 0xFE -> 0x0E)
    LEN   = total frame length (including TYPE, LEN and CKSUM bytes)
    DATA  = responses start with an echo of the request DATA, followed by payload

Checksum
--------
    CK = (0x100 - (sum(frame_without_ck) & 0xFF)) & 0xFF
    equivalently: sum(all bytes including CKSUM) & 0xFF == 0

Wake-up
-------
    K-line low 70 ms, high >=120 ms, then frame: FE 04 72 8C
    expected answer:                             0E 04 72 7C
    then diagnostic mode entry:                  72 05 00 F0 99
    expected answer:                             02 04 00 FA

Reference implementations (GPL-3.0): HondaECU (roccofz1 / aeaphichart),
protocol notes: gonzos.net/ctx-obd, AutotronicCommunity.

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

WAKE_TYPE = 0xFE
TYPE_DIAG = 0x72

# Request DATA payloads (after the TYPE header)
CMD_ENTER_DIAG = 0x00  # data [0x00, 0xF0] -> diagnostic mode
CMD_CLEAR_DTC = 0x70  # data [0x70]       -> clear DTCs (experimental)
CMD_READ_TABLE = 0x71  # data [0x71, T]    -> read whole table T
CMD_READ_RANGE = 0x72  # data [0x72, T, S, E] -> read table T registers S..E
CMD_SECURITY = 0x27  # flash access (phase 2)
CMD_FLASH_READ = 0x82  # flash read (phase 2 / M7)

DIAG_MODE_NORMAL = 0xF0
DIAG_MODE_ENHANCED = 0xF1


def checksum_honda(data: bytes) -> int:
    """Honda 8-bit checksum: two's complement of the byte sum."""
    return ((sum(data) ^ 0xFF) + 1) & 0xFF


def checksum_carry(data: bytes) -> int:
    """Carry-flag checksum used by flash write blocks (HondaECU: checksum8bit).

    0xFF when the byte sum fits in 8 bits, 0xFE when it carries into bit 8.
    """
    return 0xFF - ((sum(data) - 1) >> 8)


def build_request(mtype: bytes, data: bytes = b"") -> bytes:
    """Build a complete request frame (with length and checksum)."""
    size = 0x02 + len(mtype) + len(data)
    msg = bytes(mtype) + bytes([size]) + bytes(data)
    return msg + bytes([checksum_honda(msg)])


def response_type_for(mtype: bytes) -> bytes:
    """Expected response TYPE for a given request TYPE (each byte & 0x0F)."""
    return bytes(b & 0x0F for b in mtype)


def parse_ecm_id(payload: bytes) -> dict:
    """Decode the ECM ID table (0x00) payload.

    Observed on 38770-MJM (soft 01017A):
        01 01 7A 01 03 00 00 00 00 00
    bytes 0-2 pack the software id: 01 01 7A -> "01017A"
    (bytes 0,1 are decimal digits, byte 2 carries two hex nibbles 7,A).
    byte 3: variant/hw code; byte 4: size code (03 ~ 512 kB);
    bytes 5..: DTC area - zeros mean no stored faults (format under
    verification: count is expected at byte 5, codes follow).
    """
    if len(payload) < 3:
        return {"raw": payload.hex(" ").upper(), "version": "?"}
    version = f"{payload[0]:02d}{payload[1]:02d}{payload[2]:02X}"
    return {
        "raw": payload.hex(" ").upper(),
        "version": version,
        "variant": payload[3] if len(payload) > 3 else None,
        "size_code": payload[4] if len(payload) > 4 else None,
        "dtc_area": payload[5:].hex(" ").upper() if len(payload) > 5 else "",
    }


def validate_frame(frame: bytes) -> bool:
    """True when the frame checksum is valid (sum incl. checksum == 0 mod 256)."""
    if len(frame) < 3:
        return False
    return (sum(frame) & 0xFF) == 0


def hexdump(data: bytes) -> str:
    return " ".join(f"{b:02X}" for b in data)
