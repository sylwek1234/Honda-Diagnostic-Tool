"""Ride statistics, summary chart axis/curve helpers (port of Android
``session/RideSummary.kt`` + ``ChartAxis.kt`` + ``ChartCurve.kt``).

Pure Python (no Qt) so the math is unit-testable. All values in metric units.

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

import math
from dataclasses import dataclass, field

MIN_DISTANCE_KM = 0.01
MIN_CONSUMPTION_SPEED_KMH = 1.0
MAX_POINTS = 320


def clamp_tps(value) -> float:
    try:
        v = float(value)
    except (TypeError, ValueError):
        return 0.0
    return min(100.0, max(0.0, v)) if math.isfinite(v) else 0.0


def _num(value, default: float = 0.0) -> float:
    try:
        v = float(value)
    except (TypeError, ValueError):
        return default
    return v if math.isfinite(v) else default


@dataclass
class MetricSpread:
    min: float = 0.0
    q1: float = 0.0
    median: float = 0.0
    q3: float = 0.0
    max: float = 0.0
    avg: float = 0.0


@dataclass
class RideCharts:
    speed_kmh: MetricSpread = field(default_factory=MetricSpread)
    rpm: MetricSpread = field(default_factory=MetricSpread)
    fuel: MetricSpread = field(default_factory=MetricSpread)
    tps: MetricSpread = field(default_factory=MetricSpread)
    accel_ms2: MetricSpread = field(default_factory=MetricSpread)


@dataclass
class RideSummary:
    sample_count: int = 0
    duration_sec: float = 0.0
    distance_km: float = 0.0
    avg_speed_kmh: float = 0.0
    max_speed_kmh: int = 0
    avg_fuel_lh: float = 0.0
    max_fuel_lh: float = 0.0
    avg_fuel_l100: float | None = None
    max_fuel_l100: float | None = None
    avg_tps: float = 0.0
    max_tps: float = 0.0
    max_accel_ms2: float = 0.0
    avg_rpm: float = 0.0
    max_rpm: int = 0
    median_speed_kmh: float = 0.0
    median_rpm: float = 0.0
    median_fuel_lh: float = 0.0
    median_fuel_l100: float | None = None
    median_tps: float = 0.0
    median_accel_ms2: float = 0.0
    charts: RideCharts = field(default_factory=RideCharts)


def median(values) -> float:
    s = sorted(v for v in (float(x) for x in values) if math.isfinite(v))
    if not s:
        return 0.0
    mid = len(s) // 2
    if len(s) % 2 == 1:
        return s[mid]
    return (s[mid - 1] + s[mid]) / 2.0


def spread(values) -> MetricSpread:
    s = sorted(v for v in (float(x) for x in values) if math.isfinite(v))
    if not s:
        return MetricSpread()

    def pct(p: float) -> float:
        pos = (len(s) - 1) * p
        lo = math.floor(pos)
        hi = math.ceil(pos)
        return s[lo] + (s[hi] - s[lo]) * (pos - lo)

    return MetricSpread(
        min=s[0], q1=pct(0.25), median=median(s), q3=pct(0.75),
        max=s[-1], avg=sum(s) / len(s),
    )


def compute(samples: list[dict]) -> RideSummary:
    """Ride statistics from recorded samples (dict keys like ``speed_kmh``)."""
    n = len(samples)
    if n == 0:
        return RideSummary()

    duration = 0.0
    distance = 0.0
    fuel_liters = 0.0
    max_accel = 0.0
    max_speed = 0
    max_rpm = 0
    max_fuel_lh = 0.0
    max_tps = 0.0
    max_fuel_l100: float | None = None
    sum_speed = sum_rpm = sum_fuel_lh = sum_tps = 0.0

    speeds: list[float] = []
    rpms: list[float] = []
    fuels: list[float] = []
    tps_list: list[float] = []
    fuel100: list[float] = []
    accels: list[float] = []

    rows = []
    for sample in samples:
        speed = _num(sample.get("speed_kmh"))
        rpm = _num(sample.get("rpm"))
        fuel = _num(sample.get("fuel_lh"))
        tps = clamp_tps(sample.get("throttle_pct"))
        ts = _num(sample.get("ts"))
        rows.append((ts, speed, fuel))
        max_speed = max(max_speed, int(round(speed)))
        max_rpm = max(max_rpm, int(round(rpm)))
        max_fuel_lh = max(max_fuel_lh, fuel)
        max_tps = max(max_tps, tps)
        sum_speed += speed
        sum_rpm += rpm
        sum_fuel_lh += fuel
        sum_tps += tps
        speeds.append(float(speed))
        rpms.append(float(rpm))
        fuels.append(fuel)
        tps_list.append(tps)
        if speed > MIN_CONSUMPTION_SPEED_KMH:
            l100 = fuel * 100.0 / speed
            fuel100.append(l100)
            max_fuel_l100 = l100 if max_fuel_l100 is None else max(max_fuel_l100, l100)

    for i in range(1, n):
        ta, a_speed, a_fuel = rows[i - 1]
        tb, b_speed, b_fuel = rows[i]
        dt = tb - ta
        if not math.isfinite(dt) or dt <= 0.0:
            continue
        duration += dt
        distance += (a_speed + b_speed) / 2.0 * dt / 3600.0
        fuel_liters += (a_fuel + b_fuel) / 2.0 * dt / 3600.0
        accel = (b_speed - a_speed) / 3.6 / dt
        accels.append(accel)
        if accel > max_accel:
            max_accel = accel

    avg_speed = distance / (duration / 3600.0) if duration > 0.0 else sum_speed / n
    avg_fuel_lh = fuel_liters / (duration / 3600.0) if duration > 0.0 else sum_fuel_lh / n
    avg_fuel_l100 = fuel_liters / distance * 100.0 if distance >= MIN_DISTANCE_KM else None
    fuel_spread = spread(fuel100) if fuel100 else spread(fuels)

    return RideSummary(
        sample_count=n,
        duration_sec=duration,
        distance_km=distance,
        avg_speed_kmh=avg_speed,
        max_speed_kmh=max_speed,
        avg_fuel_lh=avg_fuel_lh,
        max_fuel_lh=max_fuel_lh,
        avg_fuel_l100=avg_fuel_l100,
        max_fuel_l100=max_fuel_l100,
        avg_tps=sum_tps / n,
        max_tps=max_tps,
        max_accel_ms2=max_accel,
        avg_rpm=sum_rpm / n,
        max_rpm=max_rpm,
        median_speed_kmh=median(speeds),
        median_rpm=median(rpms),
        median_fuel_lh=median(fuels),
        median_fuel_l100=fuel_spread.median if fuel100 else None,
        median_tps=median(tps_list),
        median_accel_ms2=median(accels),
        charts=RideCharts(
            speed_kmh=spread(speeds),
            rpm=spread(rpms),
            fuel=fuel_spread,
            tps=spread(tps_list),
            accel_ms2=spread(accels),
        ),
    )


def format_metric_value(value: float, decimals: int, unit: str = "") -> str:
    if value is None:
        return "—"
    try:
        v = float(value)
    except (TypeError, ValueError):
        return "—"
    if not math.isfinite(v):
        return "—"
    num = f"{v:.{decimals}f}"
    return num if not unit else f"{num} {unit}"


def format_ride_duration(seconds: float) -> str:
    total = max(0, int(_num(seconds)))
    h = total // 3600
    m = (total % 3600) // 60
    s = total % 60
    return f"{h}:{m:02d}:{s:02d}" if h > 0 else f"{m}:{s:02d}"


# -- summary chart axis -----------------------------------------------------
@dataclass
class AxisScale:
    min: float
    max: float
    step: float
    ticks: list[float]
    decimals: int


def nice_axis(lo: float, hi: float, target_ticks: int = 5) -> AxisScale:
    lo = float(lo) if math.isfinite(lo) else 0.0
    hi = float(hi) if math.isfinite(hi) else 1.0
    if hi < lo:
        lo, hi = hi, lo
    if hi - lo < 1e-9:
        pad = max(1.0, abs(lo) * 0.05)
        lo -= pad
        hi += pad
    target = max(1, target_ticks)
    raw_step = (hi - lo) / target
    magnitude = 10.0 ** math.floor(math.log10(raw_step))
    norm = raw_step / magnitude
    if norm <= 1.0:
        nice_norm = 1.0
    elif norm <= 2.0:
        nice_norm = 2.0
    elif norm <= 2.5:
        nice_norm = 2.5
    elif norm <= 5.0:
        nice_norm = 5.0
    else:
        nice_norm = 10.0
    step = nice_norm * magnitude
    axis_min = math.floor(lo / step + 1e-9) * step
    axis_max = math.ceil(hi / step - 1e-9) * step
    count = max(1, int(round((axis_max - axis_min) / step)))
    ticks = [axis_min + i * step for i in range(count + 1)]
    decimals = max(0, int(math.ceil(-math.log10(step) - 1e-9)))
    scaled = step * (10.0 ** decimals)
    if abs(scaled - round(scaled)) > 1e-6:
        decimals += 1
    return AxisScale(axis_min, axis_max, step, ticks, decimals)


def format_tick(value: float, decimals: int) -> str:
    return f"{value:.{decimals}f}"


_TIME_STEPS = (
    1.0, 2.0, 5.0, 10.0, 15.0, 30.0, 60.0, 120.0, 300.0, 600.0, 900.0,
    1800.0, 3600.0, 7200.0, 14400.0,
)


def time_ticks(duration_sec: float, target_ticks: int = 4) -> list[float]:
    if not math.isfinite(duration_sec) or duration_sec <= 0.0:
        return [0.0]
    target = max(1, target_ticks)
    step = _TIME_STEPS[-1]
    for candidate in _TIME_STEPS:
        if duration_sec / candidate <= target + 1e-9:
            step = candidate
            break
    out: list[float] = []
    t = 0.0
    while t <= duration_sec + 1e-9 and len(out) < 64:
        out.append(t)
        t += step
    return out


# -- summary curves ---------------------------------------------------------
@dataclass
class CurvePoint:
    index: int
    value: float
    break_before: bool = False


def decimate(values: list, max_points: int = MAX_POINTS) -> list[CurvePoint]:
    """Down-sample a series to <= max_points while keeping bucket min/max and
    gaps (None / non-finite -> ``break_before`` on the next valid point)."""
    n = len(values)
    if n == 0:
        return []

    def valid(i: int) -> bool:
        v = values[i]
        return v is not None and isinstance(v, (int, float)) and math.isfinite(v)

    valid_count = sum(1 for i in range(n) if valid(i))
    if valid_count == 0:
        return []
    if n <= max_points:
        out: list[CurvePoint] = []
        prev_valid = -1
        for i in range(n):
            if not valid(i):
                continue
            out.append(CurvePoint(i, float(values[i]),
                                  prev_valid >= 0 and i > prev_valid + 1))
            prev_valid = i
        return out
    prefix = [0] * (n + 1)
    for i in range(n):
        prefix[i + 1] = prefix[i] + (1 if valid(i) else 0)

    def gap_between(prev_idx: int, cur_idx: int) -> bool:
        if prev_idx < 0 or cur_idx <= prev_idx + 1:
            return False
        return prefix[cur_idx] - prefix[prev_idx + 1] < cur_idx - prev_idx - 1

    buckets = max(1, max_points // 2)
    out = []
    last_idx = -1
    for b in range(buckets):
        start = (b * n) // buckets
        end = min(n, ((b + 1) * n) // buckets)
        if start >= end:
            continue
        lo = hi = -1
        for i in range(start, end):
            if not valid(i):
                continue
            v = values[i]
            if lo < 0 or v < values[lo]:
                lo = i
            if hi < 0 or v > values[hi]:
                hi = i
        if lo < 0:
            continue
        first, second = min(lo, hi), max(lo, hi)
        picks = (first,) if first == second else (first, second)
        for idx in picks:
            out.append(CurvePoint(idx, float(values[idx]), gap_between(last_idx, idx)))
            last_idx = idx
    return out


def curve_speed(samples: list[dict]) -> list:
    return [_num(s.get("speed_kmh")) for s in samples]


def curve_rpm(samples: list[dict]) -> list:
    return [_num(s.get("rpm")) for s in samples]


def curve_tps(samples: list[dict]) -> list:
    return [clamp_tps(s.get("throttle_pct")) for s in samples]


def curve_fuel(samples: list[dict], use_l100: bool) -> list:
    out: list = []
    for s in samples:
        raw = s.get("fuel_lh", 0.0)
        if raw is None:
            fuel = 0.0
        else:
            try:
                fuel = float(raw)
            except (TypeError, ValueError):
                fuel = 0.0
        if not math.isfinite(fuel):
            out.append(None)
        elif use_l100:
            speed = _num(s.get("speed_kmh"))
            out.append(fuel * 100.0 / speed if speed > MIN_CONSUMPTION_SPEED_KMH else None)
        else:
            out.append(fuel)
    return out


def curve_accel(samples: list[dict]) -> list:
    out: list = []
    for i, s in enumerate(samples):
        if i == 0:
            out.append(None)
            continue
        a, b = samples[i - 1], s
        dt = _num(b.get("ts")) - _num(a.get("ts"))
        if dt > 0.0:
            out.append((_num(b.get("speed_kmh")) - _num(a.get("speed_kmh"))) / 3.6 / dt)
        else:
            out.append(None)
    return out
