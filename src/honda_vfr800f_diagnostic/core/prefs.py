"""User preferences shared by the GUI (port of Android ``hvfr_settings``).

Stored as a small JSON file next to the sessions DB:
``%LOCALAPPDATA%\\HVFR\\prefs.json``. The ``HVFR_PREFS_FILE`` environment
variable overrides the location (used by tests). Loading never raises: a
broken or missing file falls back to the defaults.

Defaults mirror the Android app:
    save_sessions      True   - auto-save sessions to history
    save_logs          True   - write the readable full session .txt log
    echo_mode          True   - KKL adapter echo (TX echo) handling
    autoconnect        True   - connect/retry automatically while cable attached
    dark_theme         False  - dark theme
    live_cells         LiveCells.DEFAULT (8 values, max 8)
    chart_left_metric  "rpm"  - live chart left axis sample key
    chart_right_metric "ect_c" - live chart right axis sample key
    install_id         ""     - generated on first use (UUID4)

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

import json
import os
import uuid
from pathlib import Path

from . import live_cells

BOOL_KEYS = ("save_sessions", "save_logs", "echo_mode", "autoconnect", "dark_theme")

DEFAULTS: dict = {
    "save_sessions": True,
    "save_logs": True,
    "echo_mode": True,
    "autoconnect": True,
    "dark_theme": False,
    "live_cells": list(live_cells.DEFAULT),
    "chart_left_metric": "rpm",
    "chart_right_metric": "ect_c",
    "install_id": "",
}


def path() -> Path:
    """Location of the preferences file."""
    override = os.environ.get("HVFR_PREFS_FILE")
    if override:
        return Path(override)
    base = os.environ.get("LOCALAPPDATA") or os.path.expanduser("~")
    return Path(base) / "HVFR" / "prefs.json"


def defaults() -> dict:
    data = dict(DEFAULTS)
    data["live_cells"] = list(DEFAULTS["live_cells"])
    return data


def _sanitize(raw: dict) -> dict:
    data = defaults()
    if not isinstance(raw, dict):
        return data
    for key in BOOL_KEYS:
        if key in raw and isinstance(raw[key], bool):
            data[key] = raw[key]
    if "live_cells" in raw and isinstance(raw["live_cells"], (list, tuple, set)):
        data["live_cells"] = live_cells.enabled(raw["live_cells"])
    for key in ("chart_left_metric", "chart_right_metric", "install_id"):
        if key in raw and isinstance(raw[key], str):
            data[key] = raw[key]
    return data


def load(p=None) -> dict:
    """Read preferences; missing/broken file -> defaults."""
    cfg = Path(p) if p is not None else path()
    try:
        if cfg.exists():
            return _sanitize(json.loads(cfg.read_text(encoding="utf-8")))
    except (ValueError, OSError):
        pass
    return defaults()


def save(data: dict, p=None) -> None:
    """Persist the whole preferences dict (best effort, never raises)."""
    cfg = Path(p) if p is not None else path()
    try:
        cfg.parent.mkdir(parents=True, exist_ok=True)
        cfg.write_text(json.dumps(_sanitize(data), ensure_ascii=False, indent=1),
                       encoding="utf-8")
    except OSError:
        pass


def get(key: str, default=None, p=None):
    data = load(p)
    if key in data:
        return data[key]
    return DEFAULTS.get(key, default) if default is None else default


def set(key: str, value, p=None) -> None:  # noqa: A001 - mirrors Android prefs.edit().put*
    data = load(p)
    data[key] = value
    save(data, p)


def update(p=None, **kwargs) -> dict:
    data = load(p)
    data.update(kwargs)
    data = _sanitize(data)
    save(data, p)
    return data


def install_id(p=None) -> str:
    """Unique installation id (UUID4 string), generated and stored on first use."""
    data = load(p)
    ident = data.get("install_id") or ""
    if not ident:
        ident = str(uuid.uuid4())
        data["install_id"] = ident
        save(data, p)
    return ident
