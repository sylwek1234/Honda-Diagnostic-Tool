"""Table scanner + DTC database tests (against the virtual ECU).

SPDX-License-Identifier: GPL-3.0-or-later
"""

from honda_vfr800f_diagnostic.core.dtc_db import describe, load_descriptions
from honda_vfr800f_diagnostic.core.link import KLineLink
from honda_vfr800f_diagnostic.core.protocol import HondaECU
from honda_vfr800f_diagnostic.core.transport import MockEcuTransport
from honda_vfr800f_diagnostic.sim import VirtualECU
from honda_vfr800f_diagnostic.ui.worker import EcuWorker


def _scan_all(session, first=0x00, last=0xFF):
    results = {}
    for tid in range(first, last + 1):
        try:
            results[tid] = session.read_table(tid).hex(" ").upper()
        except Exception:
            results[tid] = ""
    return results


def test_scan_finds_known_tables():
    sim = VirtualECU()
    transport = MockEcuTransport(sim)
    session = HondaECU(KLineLink(transport, echo=True))
    with transport:
        session.wake_and_init()
        results = _scan_all(session, 0x00, 0xFF)
    assert results[0x00] != ""   # ECM ID
    assert results[0x10] != ""   # main live table (real D14 layout)
    assert results[0x11] == ""   # empty on the real ECU
    assert results[0x20] != ""   # O2 #1
    assert results[0x60] != ""   # live-mirror table
    assert results[0x70] != ""   # O2-like table
    assert results[0xD0] != "" and results[0xD1] != ""  # service tables
    assert results[0x55] == ""   # unsupported -> empty
    assert sum(1 for h in results.values() if h) == 7  # jak na realnym ECU


def test_scan_survives_sleep(tmp_path):
    """If the session drops mid-scan, the worker re-initialises and keeps going."""
    import json
    import os
    import time

    sim = VirtualECU(idle_timeout=0.05)
    transport = MockEcuTransport(sim)
    worker = EcuWorker(transport, echo=True, record=False)
    session = HondaECU(KLineLink(transport, echo=True))
    with transport:
        session.wake_and_init()
        time.sleep(0.08)  # ECU falls asleep before the scan starts
        base = str(tmp_path / "scan")
        worker._run_table_scan(session, base)
    assert os.path.exists(base + ".json")
    data = json.loads(open(base + ".json", encoding="utf-8").read())
    assert data["0x10"] != ""  # live table answered again after re-init


def test_dtc_descriptions_and_overrides(tmp_path):
    d = load_descriptions()
    assert d[21]["pl"].startswith("Sonda lambda")
    assert "wyłączonej lambdzie" in d[21]["note"]
    assert describe(21, d).startswith("21 (Sonda lambda #1")
    assert describe(99, d) == "99"

    override = tmp_path / "dtc_overrides.json"
    override.write_text('{"7": {"pl": "Moje opisanie ECT", "en": "", "note": "x"}}',
                        encoding="utf-8")
    d2 = load_descriptions(tmp_path)
    assert d2[7]["pl"] == "Moje opisanie ECT"
