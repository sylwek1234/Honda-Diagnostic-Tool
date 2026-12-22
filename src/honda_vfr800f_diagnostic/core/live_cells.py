"""User-configurable live values (port of Android ``ui/LiveCells.kt``).

Which live parameters are shown on the Dashboard (max 8, chosen in Settings).
The sample counter ("Próbki") is always shown in addition to the selected ones.
Pure data/logic - no Qt import, so it is reusable from tests and core code.

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

MAX = 8

# Canonical display order (key = preference/selection key).
ORDER = ("rpm", "speed", "tps", "map", "inj", "ign", "ect", "iat", "bat", "fuel")

# Default selection before the user customises it (8 values, without IAT/bat).
DEFAULT = ("rpm", "speed", "tps", "map", "inj", "ign", "ect", "fuel")

# key -> decoded sample key (see core/protocol/decode.py)
SAMPLE_KEYS = {
    "rpm": "rpm",
    "speed": "speed_kmh",
    "tps": "throttle_pct",
    "map": "map_mbar",
    "inj": "injector_ms",
    "ign": "ignition_deg",
    "ect": "ect_c",
    "iat": "iat_c",
    "bat": "battery_v",
    "fuel": "fuel_lh",
}

# key -> i18n label key (live cell name)
LABEL_KEYS = {
    "rpm": "live.rpm",
    "speed": "live.speed",
    "tps": "live.tps",
    "map": "live.map",
    "inj": "live.inj",
    "ign": "live.ign",
    "ect": "live.ect",
    "iat": "live.iat",
    "bat": "live.bat",
    "fuel": "live.fuel",
}

# key -> unit shown next to the value ("" = unit is part of the value text)
UNITS = {
    "rpm": "rpm",
    "speed": "km/h",
    "tps": "%",
    "map": "mBar",
    "inj": "ms",
    "ign": "°",
    "ect": "°C",
    "iat": "°C",
    "bat": "V",
    "fuel": "",
}

# key -> number of decimals in the live tile
DECIMALS = {
    "rpm": 0,
    "speed": 0,
    "tps": 1,
    "map": 0,
    "inj": 1,
    "ign": 1,
    "ect": 1,
    "iat": 1,
    "bat": 1,
    "fuel": 1,
}

DASH = "—"


def label_key(key: str) -> str:
    """i18n key of the human-readable label for a live value key."""
    return LABEL_KEYS.get(key, key)


def enabled(selected) -> list[str]:
    """Enabled keys in canonical display order, capped at MAX; unknown keys
    are dropped. Never returns more than MAX entries."""
    if not selected:
        return []
    chosen = set(selected)
    return [k for k in ORDER if k in chosen][:MAX]


def toggle(selected, key: str) -> set[str]:
    """Toggle key: remove it, or add it when under MAX (else unchanged)."""
    s = set(selected or ())
    if key not in ORDER:
        return s
    if key in s:
        return s - {key}
    if len(s) >= MAX:
        return s
    return s | {key}


def fuel_display(fuel_lh: float, speed_kmh: float) -> str:
    """Android ``fuelDisplay``: L/100 km while moving, L/h at standstill."""
    if speed_kmh > 0:
        return f"{fuel_lh * 100.0 / speed_kmh:.1f} L/100"
    return f"{fuel_lh:.1f} L/h"


def format_cell(key: str, sample: dict) -> str:
    """Format one live cell value from a decoded sample (display only)."""
    if not sample:
        return DASH
    if key == "fuel":
        fuel = sample.get("fuel_lh")
        if fuel is None:
            return DASH
        speed = sample.get("speed_kmh") or 0
        try:
            return fuel_display(float(fuel), float(speed))
        except (TypeError, ValueError):
            return str(fuel)
    sample_key = SAMPLE_KEYS.get(key)
    if sample_key is None:
        return DASH
    value = sample.get(sample_key)
    if value is None:
        return DASH
    try:
        number = float(value)
    except (TypeError, ValueError):
        return str(value)
    decimals = DECIMALS.get(key, 1)
    if decimals == 0:
        return f"{number:.0f}"
    return f"{number:.{decimals}f}"
