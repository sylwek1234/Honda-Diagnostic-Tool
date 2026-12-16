"""Frame layer tests - checksum vectors from captured reference frames.

SPDX-License-Identifier: GPL-3.0-or-later
"""

from honda_vfr800f_diagnostic.core import frames


def test_checksum_known_vectors():
    # init / diagnostic mode entry: 72 05 00 F0 99
    assert frames.checksum_honda(bytes([0x72, 0x05, 0x00, 0xF0])) == 0x99
    # wake frame: FE 04 72 8C
    assert frames.checksum_honda(bytes([0xFE, 0x04, 0x72])) == 0x8C
    # table read: 72 05 71 11 07
    assert frames.checksum_honda(bytes([0x72, 0x05, 0x71, 0x11])) == 0x07
    assert frames.checksum_honda(bytes([0x72, 0x05, 0x71, 0x13])) == 0x05
    # range read: 72 07 72 11 00 14 F0
    assert frames.checksum_honda(bytes([0x72, 0x07, 0x72, 0x11, 0x00, 0x14])) == 0xF0
    # DTC clear: 72 04 70 1A
    assert frames.checksum_honda(bytes([0x72, 0x04, 0x70])) == 0x1A


def test_build_request():
    assert frames.build_request(b"\x72", b"\x00\xf0") == bytes.fromhex("720500F099")
    assert frames.build_request(b"\xfe", b"\x72") == bytes.fromhex("FE04728C")
    assert frames.build_request(b"\x72", b"\x71\x11") == bytes.fromhex("7205711107")
    assert frames.build_request(b"\x72", b"\x72\x11\x00\x14") == bytes.fromhex("720772110014F0")
    assert frames.build_request(b"\x72", b"\x70") == bytes.fromhex("7204701A")


def test_response_type_nibble():
    assert frames.response_type_for(b"\x72") == b"\x02"
    assert frames.response_type_for(b"\xfe") == b"\x0e"
    assert frames.response_type_for(b"\x82\x82\x00") == b"\x02\x02\x00"


def test_validate_frame():
    # documented ECU answers
    assert frames.validate_frame(bytes.fromhex("020400FA"))  # init ok
    assert frames.validate_frame(bytes.fromhex("0E04727C"))  # wake ack
    assert not frames.validate_frame(bytes.fromhex("020400FB"))
    assert not frames.validate_frame(b"\x02")
