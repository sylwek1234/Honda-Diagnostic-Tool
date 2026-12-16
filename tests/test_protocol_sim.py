"""Full protocol session tests against the virtual ECU.

SPDX-License-Identifier: GPL-3.0-or-later
"""

import time

import pytest

from honda_vfr800f_diagnostic.core.exceptions import MaxRetriesError
from honda_vfr800f_diagnostic.core.link import KLineLink
from honda_vfr800f_diagnostic.core.protocol import HondaECU
from honda_vfr800f_diagnostic.core.transport import MockEcuTransport
from honda_vfr800f_diagnostic.sim import VirtualECU


@pytest.fixture
def ecu():
    transport = MockEcuTransport(VirtualECU())
    link = KLineLink(transport, echo=True)
    session = HondaECU(link)
    with transport:
        yield session


def test_wake_and_init(ecu):
    assert ecu.wake_and_init() is True


def test_ecm_id(ecu):
    ecu.wake_and_init()
    payload = ecu.ecm_id()
    assert payload[:5] == bytes([0x01, 0x01, 0x7A, 0x01, 0x03])


def test_live_table_detection_and_poll(ecu):
    ecu.wake_and_init()
    assert ecu.detect_live_table() == 0x10
    data = ecu.read_live()
    assert data["rpm"] > 0
    assert 0 < data["battery_v"] < 16
    assert 0 <= data["throttle_pct"] <= 100


def test_o2_tables(ecu):
    ecu.wake_and_init()
    d = ecu.read_o2(1)
    assert 0 < d["o1_sensor_v"] <= 5.0
    assert 0 <= d["o1_heater_v"] <= 5.0  # realny payload: grzalka 0 V


def test_dtc_read_and_clear(ecu):
    ecu.wake_and_init()
    assert ecu.read_dtcs() == []  # realny custom ECU: brak DTC
    ecu.clear_dtcs()
    assert ecu.read_dtcs() == []


def test_no_wake_means_no_response():
    transport = MockEcuTransport(VirtualECU())
    session = HondaECU(KLineLink(transport, echo=True))
    with transport:
        # sleeping ECU, no wake pulse -> request must time out
        with pytest.raises(MaxRetriesError):
            session.link.send_request(b"\x72", b"\x71\x11", retries=1)


def test_corrupted_response_is_retried():
    sim = VirtualECU()
    transport = MockEcuTransport(sim)
    session = HondaECU(KLineLink(transport, echo=True, retries=5))
    with transport:
        assert session.wake_and_init()
        sim.corrupt_next = True
        payload = session.read_table(0x10)  # first response corrupted, retry recovers
        assert len(payload) == 17


def test_idle_ecu_goes_to_sleep():
    sim = VirtualECU(idle_timeout=0.05)
    transport = MockEcuTransport(sim)
    session = HondaECU(KLineLink(transport, echo=True))
    with transport:
        assert session.wake_and_init()
        time.sleep(0.08)  # longer than the ECU idle timeout
        with pytest.raises(MaxRetriesError):
            session.read_table(0x00)


def test_keepalive_reinit_after_sleep():
    sim = VirtualECU(idle_timeout=0.05)
    transport = MockEcuTransport(sim)
    session = HondaECU(KLineLink(transport, echo=True))
    with transport:
        assert session.wake_and_init()
        time.sleep(0.08)
        # ensure_awake with a tight threshold re-initialises the session
        session.ensure_awake(max_idle=0.02)
        assert len(session.read_table(0x00)) > 0
