"""Single-file session export/import (.hvfr) round-trip test.

SPDX-License-Identifier: GPL-3.0-or-later
"""

from honda_vfr800f_diagnostic.core.storage import SessionStore


def test_hvfr_roundtrip(tmp_path):
    src_db = tmp_path / "src.db"
    store = SessionStore(src_db)
    sid = store.start_session(label="test", ecm_id="01 01 7A 01 03")
    for rpm in (900, 1800, 2700):
        store.add_sample(sid, {"rpm": rpm, "ect_c": 20.0, "battery_v": 12.5})
    store.add_dtc_event(sid, "read", [21, 21])
    store.add_raw_table(sid, 0xD0, "82 00 9E")
    store.end_session(sid)

    out = tmp_path / "sesja.hvfr"
    res = store.export_session_file(sid, out)
    assert res["samples"] == 3
    assert res["dtc"] == 1
    assert res["tables"] == 1
    assert out.exists() and out.stat().st_size > 0
    store.close()

    # import do INNEJ bazy (inny komputer)
    dst_db = tmp_path / "dst.db"
    store2 = SessionStore(dst_db)
    res2 = store2.import_session_file(out)
    sessions = store2.list_sessions()
    assert len(sessions) == 1
    assert sessions[0]["label"].startswith("IMPORT")
    assert sessions[0]["ecm_id"] == "01 01 7A 01 03"
    assert sessions[0]["n_samples"] == 3

    # probki identyczne (ts + dane) -> replay dziala
    orig = SessionStore(src_db).get_samples(sid)
    imp = store2.get_samples(res2["session_id"])
    assert len(orig) == len(imp)
    for o, i in zip(orig, imp):
        assert o["ts"] == i["ts"]
        assert o["rpm"] == i["rpm"]
    assert store2.conn.execute(
        "SELECT codes FROM dtc_events").fetchone()[0] == "[21, 21]"
    assert store2.conn.execute(
        "SELECT payload FROM raw_tables").fetchone()[0] == "82 00 9E"
    store2.close()


def test_hvfr_import_rejects_garbage(tmp_path):
    from honda_vfr800f_diagnostic.core.storage import SessionStore
    bad = tmp_path / "bad.hvfr"
    bad.write_text("not a zip", encoding="utf-8")
    store = SessionStore(tmp_path / "x.db")
    try:
        store.import_session_file(bad)
        assert False, "should have raised"
    except Exception:
        pass
    store.close()
