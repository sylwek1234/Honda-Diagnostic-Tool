"""Preferences + live cells tests (ports of Android LiveCells / Settings).

SPDX-License-Identifier: GPL-3.0-or-later
"""

import json

from honda_vfr800f_diagnostic.core import live_cells, prefs


def test_live_cells_order_and_defaults():
    assert live_cells.ORDER == (
        "rpm", "speed", "tps", "map", "inj", "ign", "ect", "iat", "bat", "fuel",
    )
    assert live_cells.MAX == 8
    assert len(live_cells.DEFAULT) == 8
    assert "iat" not in live_cells.DEFAULT
    assert "bat" not in live_cells.DEFAULT
    assert "fuel" in live_cells.DEFAULT


def test_live_cells_enabled_filters_and_caps():
    assert live_cells.enabled({"fuel", "rpm", "nope"}) == ["rpm", "fuel"]
    assert live_cells.enabled(None) == []
    assert live_cells.enabled([]) == []
    assert live_cells.enabled(live_cells.ORDER) == list(live_cells.ORDER[:8])
    # canonical order, not selection order
    assert live_cells.enabled(["fuel", "ect", "rpm"]) == ["rpm", "ect", "fuel"]


def test_live_cells_toggle():
    s = set(live_cells.DEFAULT)
    assert len(s) == live_cells.MAX
    assert live_cells.toggle(s, "rpm") == s - {"rpm"}
    assert live_cells.toggle(s, "iat") == s  # limit reached: unchanged
    assert live_cells.toggle(s - {"rpm"}, "iat") == (s - {"rpm"}) | {"iat"}
    assert live_cells.toggle(s, "unknown") == s
    # selections are not mutated
    assert "rpm" in s


def test_fuel_display():
    assert live_cells.fuel_display(2.5, 0) == "2.5 L/h"
    assert live_cells.fuel_display(8.4, 140) == "6.0 L/100"


def test_format_cell():
    sample = {
        "rpm": 4500, "speed_kmh": 100, "throttle_pct": 23.46,
        "map_mbar": 540, "injector_ms": 3.21, "ignition_deg": 32.5,
        "ect_c": 82.34, "iat_c": 24.6, "battery_v": 13.86, "fuel_lh": 6.3,
    }
    assert live_cells.format_cell("rpm", sample) == "4500"
    assert live_cells.format_cell("speed", sample) == "100"
    assert live_cells.format_cell("tps", sample) == "23.5"
    assert live_cells.format_cell("map", sample) == "540"
    assert live_cells.format_cell("inj", sample) == "3.2"
    assert live_cells.format_cell("ign", sample) == "32.5"
    assert live_cells.format_cell("ect", sample) == "82.3"
    assert live_cells.format_cell("iat", sample) == "24.6"
    assert live_cells.format_cell("bat", sample) == "13.9"
    assert live_cells.format_cell("fuel", sample) == "6.3 L/100"
    assert live_cells.format_cell("fuel", {"fuel_lh": 1.2, "speed_kmh": 0}) == "1.2 L/h"
    assert live_cells.format_cell("rpm", {}) == live_cells.DASH
    assert live_cells.format_cell("fuel", {}) == live_cells.DASH


def test_prefs_defaults_and_roundtrip(tmp_path):
    p = tmp_path / "prefs.json"
    assert prefs.load(p) == prefs.defaults()
    data = prefs.load(p)
    data.update(dark_theme=True, echo_mode=False, save_logs=False, autoconnect=False,
                live_cells=["rpm", "iat"], chart_left_metric="SPEED")
    prefs.save(data, p)
    loaded = prefs.load(p)
    assert loaded["dark_theme"] is True
    assert loaded["echo_mode"] is False
    assert loaded["save_logs"] is False
    assert loaded["autoconnect"] is False
    assert loaded["live_cells"] == ["rpm", "iat"]
    assert loaded["chart_left_metric"] == "SPEED"


def test_prefs_sanitizes_bad_values(tmp_path):
    p = tmp_path / "prefs.json"
    p.write_text(json.dumps({
        "live_cells": ["fuel", "rpm", "bogus"],
        "dark_theme": "yes",
        "save_sessions": 1,
        "unknown_key": 123,
        "install_id": 42,
    }), encoding="utf-8")
    data = prefs.load(p)
    assert data["live_cells"] == ["rpm", "fuel"]
    assert data["dark_theme"] is False
    assert data["save_sessions"] is True
    assert "unknown_key" not in data
    assert data["install_id"] == ""


def test_prefs_caps_live_cells_at_max(tmp_path):
    p = tmp_path / "prefs.json"
    p.write_text(json.dumps({"live_cells": list(live_cells.ORDER)}), encoding="utf-8")
    assert prefs.load(p)["live_cells"] == list(live_cells.ORDER[:live_cells.MAX])


def test_prefs_broken_file_falls_back_to_defaults(tmp_path):
    p = tmp_path / "prefs.json"
    p.write_text("{not json", encoding="utf-8")
    assert prefs.load(p) == prefs.defaults()


def test_prefs_set_get_update(tmp_path):
    p = tmp_path / "prefs.json"
    prefs.set("dark_theme", True, p)
    assert prefs.get("dark_theme", p=p) is True
    prefs.update(p, echo_mode=False, live_cells=["rpm"])
    assert prefs.get("echo_mode", p=p) is False
    assert prefs.get("live_cells", p=p) == ["rpm"]
    assert prefs.get("dark_theme", p=p) is True


def test_install_id_generated_and_stable(tmp_path):
    p = tmp_path / "prefs.json"
    first = prefs.install_id(p)
    assert len(first) >= 32
    assert prefs.install_id(p) == first
    assert prefs.load(p)["install_id"] == first


def test_prefs_env_override(monkeypatch, tmp_path):
    target = tmp_path / "custom_prefs.json"
    monkeypatch.setenv("HVFR_PREFS_FILE", str(target))
    assert prefs.path() == target
    prefs.set("dark_theme", True)
    assert target.exists()
    assert prefs.load()["dark_theme"] is True
