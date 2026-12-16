"""Session store tests.

SPDX-License-Identifier: GPL-3.0-or-later
"""

from honda_vfr800f_diagnostic.core.storage import SessionStore


def test_session_lifecycle_and_export(tmp_path):
    db = tmp_path / "sessions.db"
    store = SessionStore(db)

    sid = store.start_session(label="COM3", ecm_id="00 11 22")
    store.add_sample(sid, {"rpm": 1200, "ect_c": 25.0, "battery_v": 13.9})
    store.add_sample(sid, {"rpm": 1500, "ect_c": 26.0, "battery_v": 13.9, "extra": 1})
    store.add_dtc_event(sid, "read", [21, 23])
    store.end_session(sid)

    sessions = store.list_sessions()
    assert len(sessions) == 1
    assert sessions[0]["id"] == sid
    assert sessions[0]["n_samples"] == 2
    assert sessions[0]["ended"] is not None

    samples = store.get_samples(sid)
    assert samples[0]["rpm"] == 1200
    assert samples[1]["extra"] == 1

    csv_path = tmp_path / "sesja.csv"
    rows = store.export_csv(sid, csv_path)
    assert rows == 2
    text = csv_path.read_text(encoding="utf-8")
    assert "rpm" in text and "extra" in text
    store.close()


def test_second_session_lists_descending(tmp_path):
    db = tmp_path / "sessions.db"
    store = SessionStore(db)
    a = store.start_session(label="A")
    b = store.start_session(label="B")
    store.close()
    store = SessionStore(db)  # reopen - schema must not be recreated
    ids = [s["id"] for s in store.list_sessions()]
    assert ids == [b, a]
    store.close()
