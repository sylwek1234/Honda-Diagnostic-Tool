"""Preliminary DTC descriptions for Honda PGM-FI (PEP/SPC family).

!!! PRELIMINARY - based on common Honda PGM-FI blink-code numbering.
The authoritative list for the RC79 is in the Service Manual (chapter FI);
override/extend via dtc_overrides.json next to the database:
    {"21": {"pl": "...", "en": "...", "note": "..."}, ...}

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

import json
from pathlib import Path

# code: (pl, en, note_pl, note_en)
DTC_DESCRIPTIONS: dict[int, tuple[str, str, str, str]] = {
    1: ("Czujnik MAP", "MAP sensor", "", ""),
    7: ("Czujnik temperatury płynu (ECT)", "ECT sensor", "", ""),
    8: ("Czujnik położenia przepustnicy (TPS)", "TPS sensor", "", ""),
    9: ("Czujnik temperatury dolotu (IAT)", "IAT sensor", "", ""),
    11: ("Czujnik prędkości (VSS)", "Vehicle speed sensor", "", ""),
    12: ("Wtryskiwacz", "Injector", "", ""),
    21: ("Sonda lambda #1 (O2)", "O2 sensor #1",
         "typowe przy wyłączonej lambdzie w mapie", "typical with the lambda disabled in the map"),
    23: ("Sonda lambda #2 (O2)", "O2 sensor #2",
         "typowe przy wyłączonej lambdzie w mapie", "typical with the lambda disabled in the map"),
    29: ("Układ zapłonowy / sygnał ICM", "Ignition control module", "", ""),
    33: ("Pamięć ECM (EEPROM)", "ECM EEPROM", "", ""),
}

OVERRIDE_FILE = "dtc_overrides.json"


def load_descriptions(db_dir: str | Path | None = None) -> dict[int, dict]:
    """Return {code: {pl, en, note, note_en}} merged with optional user overrides."""
    out = {code: {"pl": pl, "en": en, "note": note_pl, "note_en": note_en or note_pl}
           for code, (pl, en, note_pl, note_en) in DTC_DESCRIPTIONS.items()}
    if db_dir is not None:
        path = Path(db_dir) / OVERRIDE_FILE
        if path.exists():
            try:
                overrides = json.loads(path.read_text(encoding="utf-8"))
                for key, value in overrides.items():
                    out[int(key)] = {
                        "pl": value.get("pl", ""),
                        "en": value.get("en", ""),
                        "note": value.get("note", ""),
                        "note_en": value.get("note", ""),
                    }
            except (ValueError, OSError):
                pass  # broken override file must never break diagnostics
    return out


def describe(code: int, descriptions: dict[int, dict] | None = None, lang: str | None = None) -> str:
    """One-line description of a DTC code in the current (or given) language."""
    from .. import i18n
    d = (descriptions or load_descriptions()).get(code)
    if not d:
        return str(code)
    lang = lang or i18n.get_language()
    base = d.get(lang) or d["pl"] or d["en"]
    note = d.get("note_en") if lang == "en" else d.get("note")
    note = note or d.get("note") or ""
    return f"{code} ({base})" + (f" [{note}]" if note else "")
