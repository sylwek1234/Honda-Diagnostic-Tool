"""Diagnostics support package (ZIP) test.

SPDX-License-Identifier: GPL-3.0-or-later
"""

from honda_vfr800f_diagnostic.core.support import build_support_package
from honda_vfr800f_diagnostic.core.storage import SessionStore


def test_support_package_roundtrip(tmp_path):
    db = tmp_path / "sessions.db"
    store = SessionStore(db)
    sid = store.start_session(label="test", ecm_id="01 01 7A 01 03")
    for rpm in (1000, 2000, 3000):
        store.add_sample(sid, {"rpm": rpm, "ect_c": 20.0, "battery_v": 12.5})
    store.add_dtc_event(sid, "read", [])
    store.add_raw_table(sid, 0xD0, "82 00 9E")
    store.end_session(sid)
    store.close()

    scans = tmp_path / "scans"
    scans.mkdir()
    (scans / "scan_auto_1.json").write_text("{}", encoding="utf-8")
    (scans / "scan_auto_1.txt").write_text("scan", encoding="utf-8")
    frames = tmp_path
    (frames / "frames_20261213_120000.log").write_text("TX 00\n", encoding="utf-8")

    out = tmp_path / "pakiet.zip"
    res = build_support_package(db, out, "0.8.7",
                                scans_dir=scans, frames_dir=frames)
    assert res["sessions"] == 1
    assert res["samples"] == 3
    assert res["scans"] == 2
    assert res["frames"] == 1
    assert res["ecm_ids"] == ["01 01 7A 01 03"]

    import zipfile
    with zipfile.ZipFile(out) as z:
        names = z.namelist()
        assert "README.txt" in names and "meta.json" in names
        assert "sessions.db" in names
        assert "scans/scan_auto_1.json" in names
        assert "frames/frames_20261213_120000.log" in names
        meta = z.read("meta.json").decode("utf-8")
        assert "01 01 7A 01 03" in meta
    # tmp snapshot posprzatany
    assert not (tmp_path / "pakiet.tmp.db").exists()
