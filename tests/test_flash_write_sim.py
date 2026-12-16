"""Flash WRITE path tests - full protocol against the virtual ECU.

SPDX-License-Identifier: GPL-3.0-or-later
"""

import struct

import pytest

from honda_vfr800f_diagnostic.core.exceptions import KLineError
from honda_vfr800f_diagnostic.core.flash import (
    CHECKSUM_ADDRESSES,
    HondaFlasher,
    checksum_carry,
    checksum_honda,
    validate_rom_checksum,
)
from honda_vfr800f_diagnostic.core.link import KLineLink
from honda_vfr800f_diagnostic.core.protocol import HondaECU
from honda_vfr800f_diagnostic.core.transport import MockEcuTransport
from honda_vfr800f_diagnostic.sim import VirtualECU


@pytest.fixture
def env(tmp_path):
    sim = VirtualECU(rom_size_kb=2)
    transport = MockEcuTransport(sim)
    session = HondaECU(KLineLink(transport, echo=True))
    with transport:
        session.wake_and_init()
        flasher = HondaFlasher(session)
        yield flasher, sim, tmp_path


def _make_bin(sim, mutate=False):
    data = bytearray(sim.rom)
    if mutate:
        data[0x100] ^= 0xFF
    # valid checksum for the (possibly mutated) image
    addr = len(data) - 8
    data[addr] = checksum_honda(bytes(data[:addr]) + bytes(data[addr + 1 :]))
    return bytes(data)


def test_write_flash_via_sim(env):
    f, sim, tmp_path = env
    bin_path = tmp_path / "mod.bin"
    original = _make_bin(sim)
    modified = bytearray(original)
    modified[0x150] ^= 0xFF  # the "new map"
    modified[0x150 + 1] = 0x5A
    # recompute checksum for the modified image
    addr = len(modified) - 8
    modified[addr] = checksum_honda(bytes(modified[:addr]) + bytes(modified[addr + 1 :]))
    bin_path.write_bytes(bytes(modified))

    report = f.write_flash(str(bin_path), rom_size_kb=2, erase_wait=0)

    assert report["blocks"] == 16
    assert report["checksum_fixed"] is False
    assert report["verify"] is True
    assert bytes(sim.rom) == bytes(modified)  # ECU now holds the new image


def test_write_flash_bad_checksum_aborts(env):
    f, sim, tmp_path = env
    bin_path = tmp_path / "bad.bin"
    data = bytearray(sim.rom)
    bin_path.write_bytes(bytes(data))  # checksum deliberately broken below
    data[len(data) - 8] ^= 0xFF
    bin_path.write_bytes(bytes(data))
    with pytest.raises(Exception, match="checksuma"):
        f.write_flash(str(bin_path), rom_size_kb=2, erase_wait=0)
    # ECU image must be untouched after the aborted write
    assert bytes(sim.rom) == _make_bin(sim)


def test_write_flash_fix_checksum(env):
    f, sim, tmp_path = env
    bin_path = tmp_path / "fixme.bin"
    data = bytearray(sim.rom)
    data[0x200] ^= 0xFF  # mutate without fixing checksum -> invalid
    bin_path.write_bytes(bytes(data))
    sim_backup = bytes(sim.rom)

    report = f.write_flash(str(bin_path), rom_size_kb=2, fix_checksum=True, erase_wait=0)

    assert report["checksum_fixed"] is True
    fixed = bytearray(data)
    addr = len(fixed) - 8
    fixed[addr] = checksum_honda(bytes(fixed[:addr]) + bytes(fixed[addr + 1 :]))
    assert bytes(sim.rom) == bytes(fixed)


def test_checksum_carry():
    # sum < 0x100 -> 0xFF ; sum >= 0x100 -> 0xFE
    assert checksum_carry(bytes([0x10])) == 0xFF
    assert checksum_carry(bytes([0xFF, 0xFF])) == 0xFE


def test_validate_rom_checksum_gate():
    sim = VirtualECU(rom_size_kb=2)
    data = bytes(sim.rom)
    assert validate_rom_checksum(data, len(data) - 8)[2] is True
    corrupt = bytearray(data)
    corrupt[500] ^= 0xFF
    assert validate_rom_checksum(bytes(corrupt), len(data) - 8)[2] is False
