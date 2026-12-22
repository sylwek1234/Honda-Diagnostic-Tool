"""SQLite session storage: telemetry, DTC events, raw table scans.

Schema (auto-created):
    sessions(id, started, ended, label, ecm_id)
    samples(id, session_id, ts, data)          -- data = JSON of decoded values
    dtc_events(id, session_id, ts, action, codes)
    raw_tables(id, session_id, ts, table_id, payload)

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

import json
import sqlite3
import time
from pathlib import Path

SCHEMA = """
CREATE TABLE IF NOT EXISTS sessions (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    started TEXT NOT NULL,
    ended TEXT,
    label TEXT,
    ecm_id TEXT
);
CREATE TABLE IF NOT EXISTS samples (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    session_id INTEGER NOT NULL REFERENCES sessions(id),
    ts REAL NOT NULL,
    data TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS dtc_events (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    session_id INTEGER NOT NULL REFERENCES sessions(id),
    ts TEXT NOT NULL,
    action TEXT NOT NULL,
    codes TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS raw_tables (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    session_id INTEGER NOT NULL REFERENCES sessions(id),
    ts TEXT NOT NULL,
    table_id INTEGER NOT NULL,
    payload TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS scan_registry (
    ecm_id TEXT PRIMARY KEY,
    ts TEXT NOT NULL,
    tables_found INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_samples_session ON samples(session_id, id);
"""


def _now() -> str:
    return time.strftime("%Y-%m-%d %H:%M:%S")


class SessionStore:
    def __init__(self, db_path: str | Path):
        self.db_path = str(db_path)
        Path(self.db_path).parent.mkdir(parents=True, exist_ok=True)
        self.conn = sqlite3.connect(self.db_path)
        self.conn.executescript(SCHEMA)
        self.conn.commit()

    def close(self) -> None:
        self.conn.close()

    # -- sessions ----------------------------------------------------------
    def start_session(self, label: str = "", ecm_id: str = "") -> int:
        cur = self.conn.execute(
            "INSERT INTO sessions(started, label, ecm_id) VALUES (?, ?, ?)",
            (_now(), label, ecm_id),
        )
        self.conn.commit()
        return cur.lastrowid

    def end_session(self, session_id: int) -> None:
        self.conn.execute("UPDATE sessions SET ended = ? WHERE id = ?", (_now(), session_id))
        self.conn.commit()

    def list_sessions(self) -> list[dict]:
        rows = self.conn.execute(
            """SELECT s.id, s.started, s.ended, s.label, s.ecm_id,
                      (SELECT COUNT(*) FROM samples WHERE session_id = s.id) AS n_samples,
                      (SELECT COUNT(*) FROM dtc_events WHERE session_id = s.id) AS dtc_count
               FROM sessions s ORDER BY s.id DESC"""
        ).fetchall()
        keys = ("id", "started", "ended", "label", "ecm_id", "n_samples", "dtc_count")
        return [dict(zip(keys, r)) for r in rows]

    # -- telemetry ---------------------------------------------------------
    def add_sample(self, session_id: int, data: dict) -> None:
        self.conn.execute(
            "INSERT INTO samples(session_id, ts, data) VALUES (?, ?, ?)",
            (session_id, time.time(), json.dumps(data, ensure_ascii=False)),
        )
        self.conn.commit()

    def get_samples(self, session_id: int) -> list[dict]:
        rows = self.conn.execute(
            "SELECT ts, data FROM samples WHERE session_id = ? ORDER BY id", (session_id,)
        ).fetchall()
        out = []
        for ts, raw in rows:
            d = json.loads(raw)
            d["ts"] = ts
            out.append(d)
        return out

    # -- DTC ---------------------------------------------------------------
    def add_dtc_event(self, session_id: int, action: str, codes: list[int]) -> None:
        self.conn.execute(
            "INSERT INTO dtc_events(session_id, ts, action, codes) VALUES (?, ?, ?, ?)",
            (session_id, _now(), action, json.dumps(codes)),
        )
        self.conn.commit()

    # -- raw tables --------------------------------------------------------
    def add_raw_table(self, session_id: int, table_id: int, payload_hex: str) -> None:
        self.conn.execute(
            "INSERT INTO raw_tables(session_id, ts, table_id, payload) VALUES (?, ?, ?, ?)",
            (session_id, _now(), table_id, payload_hex),
        )
        self.conn.commit()

    def scanned_tids_for(self, ecm_id_hex: str) -> set[int]:
        """Table ids already captured for this ECU (any session with same ECM id)."""
        rows = self.conn.execute(
            """SELECT DISTINCT rt.table_id FROM raw_tables rt
               JOIN sessions s ON rt.session_id = s.id
               WHERE s.ecm_id = ?""",
            (ecm_id_hex,),
        ).fetchall()
        return {r[0] for r in rows}

    def mark_scan_done(self, ecm_id_hex: str, tables_found: int) -> None:
        self.conn.execute(
            "INSERT OR REPLACE INTO scan_registry(ecm_id, ts, tables_found) VALUES (?, ?, ?)",
            (ecm_id_hex, _now(), tables_found),
        )
        self.conn.commit()

    def scan_exists_for(self, ecm_id_hex: str) -> bool:
        row = self.conn.execute(
            "SELECT tables_found FROM scan_registry WHERE ecm_id = ?", (ecm_id_hex,)
        ).fetchone()
        return row is not None and row[0] > 0

    def get_session(self, session_id: int) -> dict | None:
        row = self.conn.execute(
            "SELECT id, started, ended, label, ecm_id FROM sessions WHERE id = ?",
            (session_id,),
        ).fetchone()
        if row is None:
            return None
        return dict(zip(("id", "started", "ended", "label", "ecm_id"), row))

    def get_dtc_events(self, session_id: int) -> list[dict]:
        rows = self.conn.execute(
            "SELECT ts, action, codes FROM dtc_events WHERE session_id = ? ORDER BY id",
            (session_id,),
        ).fetchall()
        return [
            {"ts": ts, "action": action, "codes": json.loads(codes)}
            for ts, action, codes in rows
        ]

    def delete_session(self, session_id: int) -> bool:
        """Delete a session with its samples, DTC events and raw tables."""
        row = self.conn.execute(
            "SELECT 1 FROM sessions WHERE id = ?", (session_id,)
        ).fetchone()
        if row is None:
            return False
        for table in ("samples", "dtc_events", "raw_tables"):
            self.conn.execute(f"DELETE FROM {table} WHERE session_id = ?", (session_id,))
        self.conn.execute("DELETE FROM sessions WHERE id = ?", (session_id,))
        self.conn.commit()
        return True

    # -- export ------------------------------------------------------------
    def export_csv(self, session_id: int, out_path: str | Path) -> int:
        """Export one session's samples to CSV; returns row count."""
        samples = self.get_samples(session_id)
        if not samples:
            return 0
        keys = sorted({k for s in samples for k in s if k != "ts"})
        import csv

        with open(out_path, "w", newline="", encoding="utf-8") as f:
            w = csv.writer(f)
            w.writerow(["ts"] + keys)
            for s in samples:
                w.writerow([time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(s["ts"]))]
                           + [s.get(k, "") for k in keys])
        return len(samples)

    def export_session_bundle(self, session_id: int, out_dir: str | Path) -> dict:
        """Full analysis export of one session into a folder:

            telemetria.csv   -- all samples, all channels
            dtc_zdarzenia.csv-- DTC read/clear events
            tabele_surowe.csv-- raw table payloads captured in this session
            meta.json        -- session metadata (times, label, ECM id)
        Returns {"telemetry_rows": n, "dtc_rows": n, "tables": n, "dir": out_dir}.
        """
        import csv
        import json as _json

        out_dir = Path(out_dir)
        out_dir.mkdir(parents=True, exist_ok=True)

        meta_row = self.conn.execute(
            "SELECT started, ended, label, ecm_id FROM sessions WHERE id = ?", (session_id,)
        ).fetchone()

        # 1. telemetry
        telemetry_rows = self.export_csv(session_id, out_dir / "telemetria.csv")

        # 2. DTC events
        dtc_rows = self.conn.execute(
            "SELECT ts, action, codes FROM dtc_events WHERE session_id = ? ORDER BY id",
            (session_id,),
        ).fetchall()
        with open(out_dir / "dtc_zdarzenia.csv", "w", newline="", encoding="utf-8") as f:
            w = csv.writer(f)
            w.writerow(["ts", "akcja", "kody"])
            for ts, action, codes in dtc_rows:
                w.writerow([ts, action, " ".join(str(c) for c in json.loads(codes))])

        # 3. raw tables
        raw_rows = self.conn.execute(
            "SELECT ts, table_id, payload FROM raw_tables WHERE session_id = ? ORDER BY table_id",
            (session_id,),
        ).fetchall()
        with open(out_dir / "tabele_surowe.csv", "w", newline="", encoding="utf-8") as f:
            w = csv.writer(f)
            w.writerow(["ts", "tabela", "payload_hex"])
            for ts, table_id, payload in raw_rows:
                w.writerow([ts, f"0x{table_id:02X}", payload])

        # 4. metadata
        meta = {
            "session_id": session_id,
            "started": meta_row[0] if meta_row else None,
            "ended": meta_row[1] if meta_row else None,
            "label": meta_row[2] if meta_row else None,
            "ecm_id_hex": meta_row[3] if meta_row else None,
            "telemetry_rows": telemetry_rows,
            "dtc_events": len(dtc_rows),
            "raw_tables": len(raw_rows),
            "generated_by": "Honda VFR800F RC79 Diagnostic Tool",
        }
        (out_dir / "meta.json").write_text(
            _json.dumps(meta, indent=1, ensure_ascii=False), encoding="utf-8"
        )
        return {
            "telemetry_rows": telemetry_rows,
            "dtc_rows": len(dtc_rows),
            "tables": len(raw_rows),
            "dir": str(out_dir),
        }


    # -- single-file export / import (.hvfr = zip container) -----------------
    def export_session_file(self, session_id: int, out_path: str | Path) -> dict:
        """Export one session to a SINGLE .hvfr file (zip) that can be
        imported back on any machine (Historia -> Importuj sesję) and replayed.
        Returns {"path", "samples", "dtc", "tables"}."""
        import zipfile

        from .. import __version__

        samples = self.get_samples(session_id)
        meta_row = self.conn.execute(
            "SELECT started, ended, label, ecm_id FROM sessions WHERE id = ?", (session_id,)
        ).fetchone()
        dtc_rows = self.conn.execute(
            "SELECT ts, action, codes FROM dtc_events WHERE session_id = ? ORDER BY id",
            (session_id,),
        ).fetchall()
        raw_rows = self.conn.execute(
            "SELECT ts, table_id, payload FROM raw_tables WHERE session_id = ? ORDER BY id",
            (session_id,),
        ).fetchall()
        meta = {
            "format": "hvfr-session",
            "format_version": 1,
            "app_version": __version__,
            "source_session_id": session_id,
            "started": meta_row[0] if meta_row else None,
            "ended": meta_row[1] if meta_row else None,
            "label": meta_row[2] if meta_row else None,
            "ecm_id_hex": meta_row[3] if meta_row else None,
            "samples": len(samples),
            "dtc_events": len(dtc_rows),
            "raw_tables": len(raw_rows),
            "exported": _now(),
        }
        out_path = Path(out_path)
        with zipfile.ZipFile(out_path, "w", zipfile.ZIP_DEFLATED) as z:
            z.writestr("meta.json", json.dumps(meta, indent=1, ensure_ascii=False))
            z.writestr("samples.json", json.dumps(samples, ensure_ascii=False))
            z.writestr(
                "dtc_events.json",
                json.dumps(
                    [{"ts": ts, "action": a, "codes": json.loads(c)} for ts, a, c in dtc_rows],
                    ensure_ascii=False,
                ),
            )
            z.writestr(
                "raw_tables.json",
                json.dumps(
                    [{"ts": ts, "table_id": tid, "payload": p} for ts, tid, p in raw_rows],
                    ensure_ascii=False,
                ),
            )
        return {
            "path": str(out_path),
            "samples": len(samples),
            "dtc": len(dtc_rows),
            "tables": len(raw_rows),
        }

    def import_session_file(self, path: str | Path) -> dict:
        """Import a .hvfr file as a NEW session (label prefixed 'IMPORT'),
        so it shows up in Historia and can be replayed like any other.
        Returns {"session_id", "samples", "dtc", "tables"}."""
        import zipfile

        path = Path(path)
        with zipfile.ZipFile(path) as z:
            meta = json.loads(z.read("meta.json"))
            samples = json.loads(z.read("samples.json"))
            dtc_events = json.loads(z.read("dtc_events.json"))
            raw_tables = json.loads(z.read("raw_tables.json"))
        if meta.get("format") != "hvfr-session":
            raise ValueError("to nie jest plik sesji .hvfr / not a .hvfr session file")
        label = f"IMPORT {meta.get('label') or path.stem}"
        sid = self.start_session(label=label, ecm_id=meta.get("ecm_id_hex") or "")
        self.conn.execute(
            "UPDATE sessions SET started = ?, ended = ? WHERE id = ?",
            (meta.get("started") or _now(), meta.get("ended"), sid),
        )
        for s in samples:
            ts = s.get("ts")
            if ts is None:
                continue
            data = {k: v for k, v in s.items() if k != "ts"}
            self.conn.execute(
                "INSERT INTO samples(session_id, ts, data) VALUES (?, ?, ?)",
                (sid, float(ts), json.dumps(data, ensure_ascii=False)),
            )
        for e in dtc_events:
            self.conn.execute(
                "INSERT INTO dtc_events(session_id, ts, action, codes) VALUES (?, ?, ?, ?)",
                (sid, e.get("ts") or _now(), e.get("action", "read"),
                 json.dumps(e.get("codes", []))),
            )
        for r in raw_tables:
            self.conn.execute(
                "INSERT INTO raw_tables(session_id, ts, table_id, payload) VALUES (?, ?, ?, ?)",
                (sid, r.get("ts") or _now(), int(r.get("table_id", 0)), r.get("payload", "")),
            )
        self.conn.commit()
        return {
            "session_id": sid,
            "samples": len(samples),
            "dtc": len(dtc_events),
            "tables": len(raw_tables),
        }


    # -- single-file export / import (.hvfr = zip container) -----------------
    def export_session_file(self, session_id: int, out_path: str | Path) -> dict:
        """Export one session to a SINGLE .hvfr file (zip) that can be
        imported back on any machine (Historia -> Importuj sesjÄ™) and replayed.
        Returns {"path", "samples", "dtc", "tables"}."""
        import zipfile

        from .. import __version__

        samples = self.get_samples(session_id)
        meta_row = self.conn.execute(
            "SELECT started, ended, label, ecm_id FROM sessions WHERE id = ?", (session_id,)
        ).fetchone()
        dtc_rows = self.conn.execute(
            "SELECT ts, action, codes FROM dtc_events WHERE session_id = ? ORDER BY id",
            (session_id,),
        ).fetchall()
        raw_rows = self.conn.execute(
            "SELECT ts, table_id, payload FROM raw_tables WHERE session_id = ? ORDER BY id",
            (session_id,),
        ).fetchall()
        meta = {
            "format": "hvfr-session",
            "format_version": 1,
            "app_version": __version__,
            "source_session_id": session_id,
            "started": meta_row[0] if meta_row else None,
            "ended": meta_row[1] if meta_row else None,
            "label": meta_row[2] if meta_row else None,
            "ecm_id_hex": meta_row[3] if meta_row else None,
            "samples": len(samples),
            "dtc_events": len(dtc_rows),
            "raw_tables": len(raw_rows),
            "exported": _now(),
        }
        out_path = Path(out_path)
        with zipfile.ZipFile(out_path, "w", zipfile.ZIP_DEFLATED) as z:
            z.writestr("meta.json", json.dumps(meta, indent=1, ensure_ascii=False))
            z.writestr("samples.json", json.dumps(samples, ensure_ascii=False))
            z.writestr(
                "dtc_events.json",
                json.dumps(
                    [{"ts": ts, "action": a, "codes": json.loads(c)} for ts, a, c in dtc_rows],
                    ensure_ascii=False,
                ),
            )
            z.writestr(
                "raw_tables.json",
                json.dumps(
                    [{"ts": ts, "table_id": tid, "payload": p} for ts, tid, p in raw_rows],
                    ensure_ascii=False,
                ),
            )
        return {
            "path": str(out_path),
            "samples": len(samples),
            "dtc": len(dtc_rows),
            "tables": len(raw_rows),
        }

    def import_session_file(self, path: str | Path) -> dict:
        """Import a .hvfr file as a NEW session (label prefixed 'IMPORT'),
        so it shows up in Historia and can be replayed like any other.
        Returns {"session_id", "samples", "dtc", "tables"}."""
        import zipfile

        path = Path(path)
        with zipfile.ZipFile(path) as z:
            meta = json.loads(z.read("meta.json"))
            samples = json.loads(z.read("samples.json"))
            dtc_events = json.loads(z.read("dtc_events.json"))
            raw_tables = json.loads(z.read("raw_tables.json"))
        if meta.get("format") != "hvfr-session":
            raise ValueError("to nie jest plik sesji .hvfr / not a .hvfr session file")
        label = f"IMPORT {meta.get('label') or path.stem}"
        sid = self.start_session(label=label, ecm_id=meta.get("ecm_id_hex") or "")
        self.conn.execute(
            "UPDATE sessions SET started = ?, ended = ? WHERE id = ?",
            (meta.get("started") or _now(), meta.get("ended"), sid),
        )
        for s in samples:
            ts = s.get("ts")
            if ts is None:
                continue
            data = {k: v for k, v in s.items() if k != "ts"}
            self.conn.execute(
                "INSERT INTO samples(session_id, ts, data) VALUES (?, ?, ?)",
                (sid, float(ts), json.dumps(data, ensure_ascii=False)),
            )
        for e in dtc_events:
            self.conn.execute(
                "INSERT INTO dtc_events(session_id, ts, action, codes) VALUES (?, ?, ?, ?)",
                (sid, e.get("ts") or _now(), e.get("action", "read"),
                 json.dumps(e.get("codes", []))),
            )
        for r in raw_tables:
            self.conn.execute(
                "INSERT INTO raw_tables(session_id, ts, table_id, payload) VALUES (?, ?, ?, ?)",
                (sid, r.get("ts") or _now(), int(r.get("table_id", 0)), r.get("payload", "")),
            )
        self.conn.commit()
        return {
            "session_id": sid,
            "samples": len(samples),
            "dtc": len(dtc_events),
            "tables": len(raw_tables),
        }


    # -- single-file export / import (.hvfr = zip container) -----------------
    def export_session_file(self, session_id: int, out_path: str | Path) -> dict:
        """Export one session to a SINGLE .hvfr file (zip) that can be
        imported back on any machine (Historia -> Importuj sesjÄ™) and replayed.
        Returns {"path", "samples", "dtc", "tables"}."""
        import zipfile

        from .. import __version__

        samples = self.get_samples(session_id)
        meta_row = self.conn.execute(
            "SELECT started, ended, label, ecm_id FROM sessions WHERE id = ?", (session_id,)
        ).fetchone()
        dtc_rows = self.conn.execute(
            "SELECT ts, action, codes FROM dtc_events WHERE session_id = ? ORDER BY id",
            (session_id,),
        ).fetchall()
        raw_rows = self.conn.execute(
            "SELECT ts, table_id, payload FROM raw_tables WHERE session_id = ? ORDER BY id",
            (session_id,),
        ).fetchall()
        meta = {
            "format": "hvfr-session",
            "format_version": 1,
            "app_version": __version__,
            "source_session_id": session_id,
            "started": meta_row[0] if meta_row else None,
            "ended": meta_row[1] if meta_row else None,
            "label": meta_row[2] if meta_row else None,
            "ecm_id_hex": meta_row[3] if meta_row else None,
            "samples": len(samples),
            "dtc_events": len(dtc_rows),
            "raw_tables": len(raw_rows),
            "exported": _now(),
        }
        out_path = Path(out_path)
        with zipfile.ZipFile(out_path, "w", zipfile.ZIP_DEFLATED) as z:
            z.writestr("meta.json", json.dumps(meta, indent=1, ensure_ascii=False))
            z.writestr("samples.json", json.dumps(samples, ensure_ascii=False))
            z.writestr(
                "dtc_events.json",
                json.dumps(
                    [{"ts": ts, "action": a, "codes": json.loads(c)} for ts, a, c in dtc_rows],
                    ensure_ascii=False,
                ),
            )
            z.writestr(
                "raw_tables.json",
                json.dumps(
                    [{"ts": ts, "table_id": tid, "payload": p} for ts, tid, p in raw_rows],
                    ensure_ascii=False,
                ),
            )
        return {
            "path": str(out_path),
            "samples": len(samples),
            "dtc": len(dtc_rows),
            "tables": len(raw_rows),
        }

    def import_session_file(self, path: str | Path) -> dict:
        """Import a .hvfr file as a NEW session (label prefixed 'IMPORT'),
        so it shows up in Historia and can be replayed like any other.
        Returns {"session_id", "samples", "dtc", "tables"}."""
        import zipfile

        path = Path(path)
        with zipfile.ZipFile(path) as z:
            meta = json.loads(z.read("meta.json"))
            samples = json.loads(z.read("samples.json"))
            dtc_events = json.loads(z.read("dtc_events.json"))
            raw_tables = json.loads(z.read("raw_tables.json"))
        if meta.get("format") != "hvfr-session":
            raise ValueError("to nie jest plik sesji .hvfr / not a .hvfr session file")
        label = f"IMPORT {meta.get('label') or path.stem}"
        sid = self.start_session(label=label, ecm_id=meta.get("ecm_id_hex") or "")
        self.conn.execute(
            "UPDATE sessions SET started = ?, ended = ? WHERE id = ?",
            (meta.get("started") or _now(), meta.get("ended"), sid),
        )
        for s in samples:
            ts = s.get("ts")
            if ts is None:
                continue
            data = {k: v for k, v in s.items() if k != "ts"}
            self.conn.execute(
                "INSERT INTO samples(session_id, ts, data) VALUES (?, ?, ?)",
                (sid, float(ts), json.dumps(data, ensure_ascii=False)),
            )
        for e in dtc_events:
            self.conn.execute(
                "INSERT INTO dtc_events(session_id, ts, action, codes) VALUES (?, ?, ?, ?)",
                (sid, e.get("ts") or _now(), e.get("action", "read"),
                 json.dumps(e.get("codes", []))),
            )
        for r in raw_tables:
            self.conn.execute(
                "INSERT INTO raw_tables(session_id, ts, table_id, payload) VALUES (?, ?, ?, ?)",
                (sid, r.get("ts") or _now(), int(r.get("table_id", 0)), r.get("payload", "")),
            )
        self.conn.commit()
        return {
            "session_id": sid,
            "samples": len(samples),
            "dtc": len(dtc_events),
            "tables": len(raw_tables),
        }


    # -- single-file export / import (.hvfr = zip container) -----------------
    def export_session_file(self, session_id: int, out_path: str | Path) -> dict:
        """Export one session to a SINGLE .hvfr file (zip) that can be
        imported back on any machine (Historia -> Importuj sesjÄ™) and replayed.
        Returns {"path", "samples", "dtc", "tables"}."""
        import zipfile

        from .. import __version__

        samples = self.get_samples(session_id)
        meta_row = self.conn.execute(
            "SELECT started, ended, label, ecm_id FROM sessions WHERE id = ?", (session_id,)
        ).fetchone()
        dtc_rows = self.conn.execute(
            "SELECT ts, action, codes FROM dtc_events WHERE session_id = ? ORDER BY id",
            (session_id,),
        ).fetchall()
        raw_rows = self.conn.execute(
            "SELECT ts, table_id, payload FROM raw_tables WHERE session_id = ? ORDER BY id",
            (session_id,),
        ).fetchall()
        meta = {
            "format": "hvfr-session",
            "format_version": 1,
            "app_version": __version__,
            "source_session_id": session_id,
            "started": meta_row[0] if meta_row else None,
            "ended": meta_row[1] if meta_row else None,
            "label": meta_row[2] if meta_row else None,
            "ecm_id_hex": meta_row[3] if meta_row else None,
            "samples": len(samples),
            "dtc_events": len(dtc_rows),
            "raw_tables": len(raw_rows),
            "exported": _now(),
        }
        out_path = Path(out_path)
        with zipfile.ZipFile(out_path, "w", zipfile.ZIP_DEFLATED) as z:
            z.writestr("meta.json", json.dumps(meta, indent=1, ensure_ascii=False))
            z.writestr("samples.json", json.dumps(samples, ensure_ascii=False))
            z.writestr(
                "dtc_events.json",
                json.dumps(
                    [{"ts": ts, "action": a, "codes": json.loads(c)} for ts, a, c in dtc_rows],
                    ensure_ascii=False,
                ),
            )
            z.writestr(
                "raw_tables.json",
                json.dumps(
                    [{"ts": ts, "table_id": tid, "payload": p} for ts, tid, p in raw_rows],
                    ensure_ascii=False,
                ),
            )
        return {
            "path": str(out_path),
            "samples": len(samples),
            "dtc": len(dtc_rows),
            "tables": len(raw_rows),
        }

    def import_session_file(self, path: str | Path) -> dict:
        """Import a .hvfr file as a NEW session (label prefixed 'IMPORT'),
        so it shows up in Historia and can be replayed like any other.
        Returns {"session_id", "samples", "dtc", "tables"}."""
        import zipfile

        path = Path(path)
        with zipfile.ZipFile(path) as z:
            meta = json.loads(z.read("meta.json"))
            samples = json.loads(z.read("samples.json"))
            dtc_events = json.loads(z.read("dtc_events.json"))
            raw_tables = json.loads(z.read("raw_tables.json"))
        if meta.get("format") != "hvfr-session":
            raise ValueError("to nie jest plik sesji .hvfr / not a .hvfr session file")
        label = f"IMPORT {meta.get('label') or path.stem}"
        sid = self.start_session(label=label, ecm_id=meta.get("ecm_id_hex") or "")
        self.conn.execute(
            "UPDATE sessions SET started = ?, ended = ? WHERE id = ?",
            (meta.get("started") or _now(), meta.get("ended"), sid),
        )
        for s in samples:
            ts = s.get("ts")
            if ts is None:
                continue
            data = {k: v for k, v in s.items() if k != "ts"}
            self.conn.execute(
                "INSERT INTO samples(session_id, ts, data) VALUES (?, ?, ?)",
                (sid, float(ts), json.dumps(data, ensure_ascii=False)),
            )
        for e in dtc_events:
            self.conn.execute(
                "INSERT INTO dtc_events(session_id, ts, action, codes) VALUES (?, ?, ?, ?)",
                (sid, e.get("ts") or _now(), e.get("action", "read"),
                 json.dumps(e.get("codes", []))),
            )
        for r in raw_tables:
            self.conn.execute(
                "INSERT INTO raw_tables(session_id, ts, table_id, payload) VALUES (?, ?, ?, ?)",
                (sid, r.get("ts") or _now(), int(r.get("table_id", 0)), r.get("payload", "")),
            )
        self.conn.commit()
        return {
            "session_id": sid,
            "samples": len(samples),
            "dtc": len(dtc_events),
            "tables": len(raw_tables),
        }
