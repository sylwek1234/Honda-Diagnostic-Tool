"""Decoder tests for live-data tables.

SPDX-License-Identifier: GPL-3.0-or-later
"""

import struct

from honda_vfr800f_diagnostic.core.protocol.decode import decode_live, decode_o2


def test_decode_live_0x11():
    payload = struct.pack(
        ">H12BHBBH",
        5200,  # rpm
        128, 160,  # TPS V raw, throttle % raw
        128, 128,  # ECT V raw, ECT temp raw
        62, 62,  # IAT V raw, IAT temp raw
        96, 96,  # MAP V raw, MAP mBar raw
        0, 0,  # unknown
        139, 0,  # battery raw, speed
        12345, 128, 7, 8192,  # injector H, ignition B, IACV pulse B, IACV cmd H
    )
    d = decode_live(0x11, payload)
    assert d["rpm"] == 5200
    assert d["tps_v"] == 2.51
    assert d["throttle_pct"] == 100.0
    assert d["ect_c"] == 88.0
    assert d["iat_c"] == 22.0
    assert d["map_v"] == 1.88
    assert d["map_mbar"] == 960
    assert d["battery_v"] == 13.9
    assert d["speed_kmh"] == 0
    assert d["injector_ms"] == round(12345 / 65535 * 265.5, 2)
    assert d["ignition_deg"] == 0.0
    assert d["iacv_pulse"] == 7
    assert d["iacv_cmd"] == 1.0
    # fuel estimate: 5200 RPM * PW(unrounded ms) * 2.78e-4
    pw_ms = 12345 / 65535 * 265.5
    assert d["fuel_lh"] == round(5200 * pw_ms * 2.78e-4, 2)
    assert d["fuel_l100"] is None  # speed == 0 -> not applicable


def test_decode_0x17_padding_matches_reference():
    # 0x17 payload unpacks with ">H12BHBBB", then gets 2x 0xFF padded at index 9
    payload = struct.pack(">H12BHBBB", 1500, 10, 16, 113, 113, 62, 62, 96, 96, 0, 0, 138, 0, 5000, 128, 6, 0)
    d = decode_live(0x17, payload)
    assert d["rpm"] == 1500
    assert "iacv_pulse" not in d  # IACV fields only exist in 0x11


def test_decode_o2():
    d = decode_o2(0x20, bytes([118, 128, 230]))
    assert d["o1_sensor_v"] == round(118 / 255 * 5.0, 2)
    assert d["o1_stft"] == round(128 / 255 * 2.0, 3)
    assert d["o1_heater_v"] == round(230 / 255 * 5.0, 2)
    d2 = decode_o2(0x21, bytes([118, 128, 230]))
    assert "o2_sensor_v" in d2 and "o1_sensor_v" not in d2
