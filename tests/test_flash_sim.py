"""ROM backup tests against the virtual ECU (full flash-read protocol).

SPDX-License-Identifier: GPL-3.0-or-later
"""

import os

import pytest

from honda_vfr800f_diagnostic.core.flash import HondaFlasher, validate_rom_checksum
from honda_vfr800f_diagnostic.core.link import KLineLink
from honda_vfr800f_diagnostic.core.protocol import HondaECU
from honda_vfr800f_diagnostic.core.transport import MockEcuTransport
from honda_vfr800f_diagnostic.sim import VirtualECU


@pytest.fixture
def flasher(tmp_path):
    sim = VirtualECU(rom_size_kb=2)  # small ROM -> fast test
    transport = MockEcuTransport(sim)
    session = HondaECU(KLineLink(transport, echo=True))
    with transport:
        session.wake_and_init()
        fl = HondaFlasher(session)
        yield fl, sim, session, tmp_path


def test_rom_read_full_dump(flasher, tmp_path):
    f, sim, _session, _tmp = flasher
    out = tmp_path / "rom.bin"
    report = f.read_flash(rom_size_kb=2, out_path=str(out))

    assert report["bytes"] == 2048
    assert report["aborted"] is False
    data = out.read_bytes()
    assert data == bytes(sim.rom)  # byte-exact dump
    assert report["checksum_ok"] is True
    assert report["checksum_stored"] == data[2048 - 8]


def test_rom_read_progress_and_cancel(flasher, tmp_path):
    f, _sim, _session, _tmp = flasher
    out = tmp_path / "rom.bin"
    calls = []

    def progress(done, total):
        calls.append(done)
        return False

    f.read_flash(rom_size_kb=2, out_path=str(out), progress_cb=progress)
    assert len(calls) > 2  # progress was reported
    assert calls[-1] == 2048


def test_rom_read_cancel_keeps_partial(flasher, tmp_path):
    f, _sim, _session, _tmp = flasher
    out = tmp_path / "rom.bin"

    def cancel_early(done, total):
        return done >= 512  # abort after 512 bytes

    report = f.read_flash(rom_size_kb=2, out_path=str(out), progress_cb=cancel_early)
    assert report["aborted"] is True
    assert report["bytes"] >= 512
    assert len(out.read_bytes()) == report["bytes"]  # partial dump saved
    assert report["checksum_ok"] is None  # incomplete -> not validated


def test_read_flash_initializes_session():
    # read_flash() must bootstrap the session itself (ensure_awake inside)
    sim = VirtualECU(rom_size_kb=2)
    transport = MockEcuTransport(sim)
    session = HondaECU(KLineLink(transport, echo=True))
    f = HondaFlasher(session)
    out = "/tmp/hvfr-test-rom.bin"
    with transport:
        report = f.read_flash(out, rom_size_kb=2)
    os.remove(out)
    assert report["bytes"] == 2048
    assert report["checksum_ok"] is True


def test_validate_rom_checksum():
    sim = VirtualECU(rom_size_kb=2)
    data = bytes(sim.rom)
    stored, computed, ok = validate_rom_checksum(data, len(data) - 8)
    assert ok is True
    corrupt = bytearray(data)
    corrupt[100] ^= 0xFF
    _s, _c, ok2 = validate_rom_checksum(bytes(corrupt), len(data) - 8)
    assert ok2 is False


def test_rom_read_auto_detect_size(flasher, tmp_path):
    """AUTO: czyta az do milczenia ECU — dla sima (2 kB ROM) = 2048 B."""
    f, sim, _session, _tmp = flasher
    out = tmp_path / "rom_auto.bin"
    report = f.read_flash(out_path=str(out), rom_size_kb=0, auto_size=True)
    assert report["bytes"] == 2 * 1024
    assert report["aborted"] is False
    data = out.read_bytes()
    assert len(data) == 2 * 1024
    stored, computed, ok = validate_rom_checksum(data, len(data) - 8)
    assert ok


def test_rom_detect_size_probe(flasher):
    """Sonda: 2 kB sim odpowiada na koniec 2 kB; 256/512/1024 — milczy."""
    f, sim, _session, _tmp = flasher
    assert f._detect_rom_size(candidates=(2,)) == 2 * 1024
    assert f._detect_rom_size() == 0


def test_rom_read_auto_with_probe(flasher, tmp_path, monkeypatch):
    """AUTO z wykrytym rozmiarem: total == bytes (pasek postępu prawidłowy)."""
    f, sim, _session, _tmp = flasher
    monkeypatch.setattr(f, "_detect_rom_size", lambda *a, **k: 2 * 1024)
    out = tmp_path / "rom_auto_probe.bin"
    report = f.read_flash(out_path=str(out), rom_size_kb=0, auto_size=True)
    assert report["total"] == 2 * 1024
    assert report["bytes"] == 2 * 1024
    assert report["detected_kb"] == 2
    assert report["checksum_ok"] is True
