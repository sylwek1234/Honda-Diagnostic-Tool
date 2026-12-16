"""Decoders for Honda live-data tables (Keihin PEP/SPC family).

Table layouts and conversion factors mirror the field-proven HondaECU
reference (GPL-3.0, src/frames/data.py: prepare_data1). Formats:

    0x10: ">H12BHB"      (no IACV fields)
    0x11: ">H12BHBBH"    (IACV pulse + command)
    0x13: ">H12B"        (padded with 2x 0xFF at value index 9)
    0x17: ">H12BHBBB"    (padded with 2x 0xFF at value index 9)

Layout after decoding (value indices, matching HondaECU):

    [0]  RPM (rpm)
    [1]  TPS voltage (V)
    [2]  throttle position (%)          raw / 1.6
    [3]  ECT voltage (V)
    [4]  ECT temperature (degC)         raw - 40
    [5]  IAT voltage (V)
    [6]  IAT temperature (degC)         raw - 40
    [7]  MAP voltage (V)
    [8]  MAP pressure (mBar)            raw * 10
    [9]  unknown raw
    [10] unknown raw
    [11] battery voltage (V)            raw / 10
    [12] vehicle speed (km/h)
    [13] injector duration (ms)         raw / 65535 * 265.5
    [14] ignition advance (deg)         -64 + raw / 255 * 127.5
    [15] IACV pulse count               (0x11 only)
    [16] IACV command                   (0x11 only)

O2 tables (3-byte payload):
    0x20 = O2 sensor #1, 0x21 = O2 sensor #2
    [0] O2 voltage (V)  [1] STFT  [2] heater voltage (V)

NOTE: scaling for 0x13/0x17 and O2 STFT follows the HondaECU reference and
must be verified against a real bike during M5 (table scanner session).

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

import struct

LIVE_FORMATS = {
    0x10: ">H12BHB",
    0x11: ">H12BHBBH",
    0x13: ">H12B",
    0x17: ">H12BHBBB",
}

O2_FORMAT = ">3B"


# Fuel-flow calibration constant:
# L/h = RPM * PW_ms * K, where PW = injector pulse width (ms).
# K validated against the owner's real-world data point:
#   6000 RPM ~ 140 km/h (6th gear), ~6 L/100 km  ->  8.4 L/h  ->  PW ~ 5.0 ms
# Idle sanity: 1200 RPM * 3 ms ~ 1.0 L/h. WOT: 9000 * 12 ~ 30 L/h (~25 L/100 km).
# 2 injections per engine revolution (4 cyl, 4-stroke), injector rate ~2.3 cc/s.
# NOTE: displayed consumption is an ESTIMATE - confirm with tank-method and
# tune K if the PW decode scale (265.5 ms factor, from HondaECU) differs.
FUEL_K = 2.78e-4


def _conv(values: list[float], table_id: int) -> dict[str, float | int]:
    out: dict[str, float | int] = {
        "rpm": values[0],
        "tps_v": round(values[1] / 0xFF * 5.0, 2),
        "throttle_pct": round(values[2] / 1.6, 1),
        "ect_v": round(values[3] / 0xFF * 5.0, 2),
        "ect_c": round(values[4] - 40, 1),
        "iat_v": round(values[5] / 0xFF * 5.0, 2),
        "iat_c": round(values[6] - 40, 1),
        "map_v": round(values[7] / 0xFF * 5.0, 2),
        "map_mbar": round(values[8] * 10),
        "battery_v": round(values[11] / 10.0, 2),
        "speed_kmh": values[12],
        "injector_ms": round(values[13] / 0xFFFF * 265.5, 2),
        "ignition_deg": round(-64 + values[14] / 0xFF * 127.5, 1),
    }
    # instantaneous fuel consumption estimate (client-side derived):
    # PW_ms first (raw -> ms), then L/h = RPM * PW_ms * K
    pw_ms = values[13] / 0xFFFF * 265.5
    fuel_lh = values[0] * pw_ms * FUEL_K
    out["fuel_lh"] = round(fuel_lh, 2)
    speed = values[12]
    out["fuel_l100"] = round(fuel_lh / speed * 100.0, 2) if speed > 1 else None
    if table_id == 0x11:
        out["iacv_pulse"] = values[15]
        out["iacv_cmd"] = round(values[16] / 0xFFFF * 8.0, 3)
    return out


def decode_live(table_id: int, payload: bytes) -> dict[str, float | int]:
    """Decode a live-data table payload into named engineering values."""
    fmt = LIVE_FORMATS.get(table_id)
    if fmt is None:
        raise ValueError(f"no live decoder for table 0x{table_id:02X}")
    values = list(struct.unpack(fmt, payload))
    if table_id in (0x13, 0x17):
        values = values[:9] + [0xFF, 0xFF] + values[9:]
    return _conv(values, table_id)


def decode_o2(table_id: int, payload: bytes) -> dict[str, float]:
    """Decode O2 sensor tables 0x20 / 0x21 (3-byte payload)."""
    if table_id not in (0x20, 0x21):
        raise ValueError(f"not an O2 table: 0x{table_id:02X}")
    o2_v, stft, heater_v = struct.unpack(O2_FORMAT, payload)
    side = 1 if table_id == 0x20 else 2
    return {
        f"o{side}_sensor_v": round(o2_v / 0xFF * 5.0, 2),
        f"o{side}_stft": round(stft / 0xFF * 2.0, 3),
        f"o{side}_heater_v": round(heater_v / 0xFF * 5.0, 2),
    }
