"""Flash-read robustness tests - regression for the garage ROM-dump failure.

The link must NOT reject responses with unexpected TYPE headers (Honda's
convention differs per command family); length + checksum are the gate.

SPDX-License-Identifier: GPL-3.0-or-later
"""

from honda_vfr800f_diagnostic.core.flash import HondaFlasher
from honda_vfr800f_diagnostic.core.link import KLineLink
from honda_vfr800f_diagnostic.core.protocol import HondaECU
from honda_vfr800f_diagnostic.core.transport import MockEcuTransport
from honda_vfr800f_diagnostic.sim import VirtualECU


def test_flash_read_with_unexpected_response_types(tmp_path):
    """ECU answers security with type 0x02 instead of 0x07 -> dump must work."""
    sim = VirtualECU(rom_size_kb=2)
    sim.alt_response_type = True
    transport = MockEcuTransport(sim)
    session = HondaECU(KLineLink(transport, echo=True))
    f = HondaFlasher(session)
    out = tmp_path / "rom.bin"
    with transport:
        session.wake_and_init()
        report = f.read_flash(out, rom_size_kb=2)
    assert report["bytes"] == 2048
    assert out.read_bytes() == bytes(sim.rom)
    assert report["checksum_ok"] is True


def test_flash_read_survives_silent_security(tmp_path):
    """If the ECU ignores security frames entirely, the dump must still run."""
    sim = VirtualECU(rom_size_kb=2)
    sim.silent_security = True
    transport = MockEcuTransport(sim)
    session = HondaECU(KLineLink(transport, echo=True))
    f = HondaFlasher(session)
    out = tmp_path / "rom.bin"
    with transport:
        session.wake_and_init()
        report = f.read_flash(out, rom_size_kb=2, retries=1)
    assert report["bytes"] == 2048
    assert report["checksum_ok"] is True
