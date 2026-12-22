"""Human-readable full session text log (port of Android ``session/FullLog.kt``).

Written to ``<db_dir>/logs/session_<id>.log`` when a recorded session ends
(setting "Save full text log", default on). Contains metadata, DTC events and
every sample (tab-separated, dot decimals like the Android app).

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

import os
import time
from pathlib import Path

from .. import __version__
from ..i18n import tr
from .dtc_db import describe, load_descriptions

SAMPLE_COLUMNS = (
    "ts", "rpm", "ect_c", "throttle_pct", "map_mbar", "battery_v",
    "speed_kmh", "injector_ms", "ignition_deg", "iat_c", "fuel_lh",
)


def log_file_name(session_id: int) -> str:
    """File name of the readable full session log."""
    return f"session_{int(session_id)}.log"


def logs_dir(db_path) -> Path:
    """Directory holding app/session logs (next to the sessions DB).

    ``HVFR_LOG_DIR`` overrides the location (used by tests).
    """
    override = os.environ.get("HVFR_LOG_DIR", "").strip()
    if override:
        return Path(override)
    return Path(db_path).parent / "logs"


def _format_ts(epoch) -> str:
    try:
        return time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(float(epoch)))
    except (TypeError, ValueError, OSError):
        return str(epoch)


def _fmt(sample: dict, key: str, pattern: str) -> str:
    value = sample.get(key)
    if value is None:
        return ""
    try:
        return pattern % float(value)
    except (TypeError, ValueError):
        return str(value)


def _fmt_int(sample: dict, key: str) -> str:
    value = sample.get(key)
    if value is None:
        return ""
    try:
        return str(int(round(float(value))))
    except (TypeError, ValueError):
        return str(value)


def build_full_log(
    meta: dict,
    samples: list[dict],
    dtc_events: list[dict],
    app_version: str = __version__,
    generated: str | None = None,
    descriptions: dict | None = None,
) -> str:
    """Build the complete text log (metadata + DTC events + every sample)."""
    generated = generated or time.strftime("%Y-%m-%d %H:%M:%S")
    desc = descriptions if descriptions is not None else load_descriptions()
    label = (meta.get("label") or "").strip() or "-"
    ecm = (meta.get("ecm_id") or meta.get("ecm_id_hex") or "").strip() or "-"
    ended = meta.get("ended") or tr("fulllog.ongoing")
    lines: list[str] = [
        tr("fulllog.title", version=app_version),
        tr("fulllog.generated", ts=generated),
        "-" * 64,
        tr("fulllog.session", id=meta.get("id", "?")),
        tr("fulllog.label", label=label),
        tr("fulllog.ecm", ecm=ecm),
        tr("fulllog.started", ts=meta.get("started") or "-"),
        tr("fulllog.ended", ts=ended),
        tr("fulllog.samples_count", n=len(samples)),
        tr("fulllog.dtc_count", n=len(dtc_events)),
        "-" * 64,
        tr("fulllog.dtc_header"),
    ]
    if not dtc_events:
        lines.append(tr("fulllog.none"))
    for event in dtc_events:
        ts = event.get("ts", "")
        action = str(event.get("action", "read"))
        codes = [int(c) for c in (event.get("codes") or [])]
        if action == "read":
            if not codes:
                lines.append(tr("fulllog.read_none", ts=ts))
            else:
                lines.append(tr("fulllog.read_codes", ts=ts, n=len(codes)))
                for code in codes:
                    lines.append(f"    0x{code:02X} - {describe(code, desc)}")
        else:
            joined = " ".join(f"0x{c:02X}" for c in codes) or tr("fulllog.no_codes")
            lines.append(f"[{ts}] {action.upper()}: {joined}")
    lines.extend([
        "-" * 64,
        tr("fulllog.samples_header", n=len(samples)),
        "\t".join(SAMPLE_COLUMNS),
    ])
    for sample in samples:
        lines.append("\t".join((
            _format_ts(sample.get("ts")),
            _fmt_int(sample, "rpm"),
            _fmt(sample, "ect_c", "%.1f"),
            _fmt(sample, "throttle_pct", "%.1f"),
            _fmt_int(sample, "map_mbar"),
            _fmt(sample, "battery_v", "%.1f"),
            _fmt_int(sample, "speed_kmh"),
            _fmt(sample, "injector_ms", "%.2f"),
            _fmt(sample, "ignition_deg", "%.1f"),
            _fmt(sample, "iat_c", "%.1f"),
            _fmt(sample, "fuel_lh", "%.2f"),
        )))
    return "\n".join(lines) + "\n"


def build_from_store(store, session_id: int, app_version: str = __version__,
                     generated: str | None = None) -> str:
    """Build the full log straight from a ``SessionStore``."""
    meta = store.get_session(session_id)
    if meta is None:
        raise KeyError(f"session {session_id} not found")
    return build_full_log(
        meta,
        store.get_samples(session_id),
        store.get_dtc_events(session_id),
        app_version=app_version,
        generated=generated,
    )


def save_full_log(log_dir, session_id: int, meta: dict, samples: list[dict],
                  dtc_events: list[dict], app_version: str = __version__,
                  generated: str | None = None) -> Path:
    """Write ``session_<id>.log`` into ``log_dir`` (created when missing)."""
    folder = Path(log_dir)
    folder.mkdir(parents=True, exist_ok=True)
    target = folder / log_file_name(session_id)
    target.write_text(
        build_full_log(meta, samples, dtc_events, app_version=app_version,
                       generated=generated),
        encoding="utf-8",
    )
    return target


def save_full_log_from_store(store, session_id: int, log_dir, app_version: str = __version__,
                             generated: str | None = None) -> Path:
    """Convenience: build from ``store`` and save under ``log_dir``."""
    meta = store.get_session(session_id)
    if meta is None:
        raise KeyError(f"session {session_id} not found")
    return save_full_log(
        log_dir, session_id, meta,
        store.get_samples(session_id),
        store.get_dtc_events(session_id),
        app_version=app_version,
        generated=generated,
    )
