"""Full session text log + session store helper tests.

SPDX-License-Identifier: GPL-3.0-or-later
"""

from honda_vfr800f_diagnostic import i18n
from honda_vfr800f_diagnostic.core import full_log
from honda_vfr800f_diagnostic.core.storage import SessionStore


def test_full_log_from_store(tmp_path, monkeypatch):
    i18n.set_language("pl")
    monkeypatch.setenv("HVFR_LOG_DIR", str(tmp_path / "custom_logs"))
    store = SessionStore(tmp_path / "sessions.db")
    sid = store.start_session(label="COM3", ecm_id="00 11 22")
    store.add_sample(sid, {
        "rpm": 4500, "ect_c": 82.34, "throttle_pct": 23.46, "map_mbar": 540,
        "battery_v": 13.86, "speed_kmh": 100, "injector_ms": 3.216,
        "ignition_deg": 32.5, "iat_c": 24.6, "fuel_lh": 6.3,
    })
    store.add_dtc_event(sid, "read", [21])
    store.add_dtc_event(sid, "read", [])
    store.end_session(sid)

    text = full_log.build_from_store(store, sid, app_version="9.9.9",
                                     generated="2026-12-22 10:00:00")
    assert "v9.9.9" in text and "pełny log sesji" in text
    assert "Wygenerowano: 2026-12-22 10:00:00" in text
    assert f"Sesja: #{sid}" in text
    assert "Etykieta: COM3" in text
    assert "ECM ID: 00 11 22" in text
    assert "Próbki: 1" in text
    assert "Zdarzenia DTC: 2" in text
    assert "ODCZYT - kody błędów (1):" in text
    assert "0x15 - 21 (Sonda lambda #1 (O2))" in text
    assert "ODCZYT: brak zapisanych błędów" in text
    assert "PRÓBKI (1):" in text
    assert "ts\trpm\tect_c\tthrottle_pct\tmap_mbar\tbattery_v\tspeed_kmh" in text
    row = text.splitlines()[-1].split("\t")
    assert row[1:] == ["4500", "82.3", "23.5", "540", "13.9", "100", "3.22", "32.5", "24.6", "6.30"]

    path = full_log.save_full_log_from_store(store, sid, full_log.logs_dir(tmp_path / "sessions.db"))
    assert path.name == f"session_{sid}.log"
    assert path.parent == tmp_path / "custom_logs"
    saved = path.read_text(encoding="utf-8")
    assert "pełny log sesji" in saved and "PRÓBKI (1):" in saved
    store.close()


def test_full_log_empty_events_and_clear_event(tmp_path):
    i18n.set_language("en")
    store = SessionStore(tmp_path / "sessions.db")
    sid = store.start_session(label="", ecm_id="")
    store.add_dtc_event(sid, "clear", [1, 2])
    store.end_session(sid)
    text = full_log.build_from_store(store, sid, app_version="1.0")
    assert "full session log" in text
    assert "Label: -" in text and "ECM ID: -" in text
    assert "DTC EVENTS:" in text
    assert "[CLEAR]" in text or "CLEAR: 0x01 0x02" in text
    assert "SAMPLES (0):" in text
    store.close()


def test_full_log_none_events(tmp_path):
    i18n.set_language("en")
    store = SessionStore(tmp_path / "sessions.db")
    sid = store.start_session(label="X", ecm_id="Y")
    store.end_session(sid)
    text = full_log.build_from_store(store, sid, app_version="1.0")
    assert "(none)" in text
    assert "(ongoing)" not in text
    store.close()


def test_store_session_helpers_and_delete(tmp_path):
    store = SessionStore(tmp_path / "sessions.db")
    sid = store.start_session(label="L", ecm_id="E")
    store.add_sample(sid, {"rpm": 1000})
    store.add_dtc_event(sid, "read", [7])
    store.add_raw_table(sid, 1, "AA BB")
    meta = store.get_session(sid)
    assert meta["id"] == sid and meta["label"] == "L" and meta["ended"] is None
    events = store.get_dtc_events(sid)
    assert events[0]["action"] == "read" and events[0]["codes"] == [7]
    assert store.delete_session(sid) is True
    assert store.delete_session(sid) is False
    assert store.get_session(sid) is None
    assert store.list_sessions() == []
    store.close()
