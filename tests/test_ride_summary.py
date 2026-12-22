"""Ride summary / chart axis / chart curve tests (ports of Android
RideSummary.kt + ChartAxis.kt + ChartCurve.kt).

SPDX-License-Identifier: GPL-3.0-or-later
"""

import math

import pytest

from honda_vfr800f_diagnostic.core import ride_summary as rs


SAMPLES = [
    {"ts": 0.0, "rpm": 1000, "speed_kmh": 0, "throttle_pct": 0.0, "fuel_lh": 0.5},
    {"ts": 1.0, "rpm": 3000, "speed_kmh": 36, "throttle_pct": 50.0, "fuel_lh": 3.0},
    {"ts": 2.0, "rpm": 5000, "speed_kmh": 72, "throttle_pct": 120.0, "fuel_lh": 6.0},
    {"ts": 3.0, "rpm": 2000, "speed_kmh": 36, "throttle_pct": -5.0, "fuel_lh": 2.0},
]


def test_clamp_tps_and_median_spread():
    assert rs.clamp_tps(150) == 100.0
    assert rs.clamp_tps(-2) == 0.0
    assert rs.clamp_tps(float("nan")) == 0.0
    assert rs.clamp_tps(None) == 0.0
    assert rs.median([]) == 0.0
    assert rs.median([3, 1, 2]) == 2.0
    assert rs.median([4, 1, 3, 2]) == 2.5
    assert rs.median([1, float("nan"), 5]) == 3.0
    sp = rs.spread([1, 2, 3, 4, 5])
    assert sp.min == 1.0 and sp.max == 5.0
    assert sp.median == 3.0 and sp.avg == 3.0
    assert sp.q1 == pytest.approx(2.0)
    assert sp.q3 == pytest.approx(4.0)
    empty = rs.spread([])
    assert empty.min == 0.0 and empty.median == 0.0 and empty.max == 0.0


def test_compute_ride_summary():
    s = rs.compute(SAMPLES)
    assert s.sample_count == 4
    assert s.duration_sec == pytest.approx(3.0)
    assert s.distance_km == pytest.approx(0.035)
    assert s.avg_speed_kmh == pytest.approx(42.0)
    assert s.max_speed_kmh == 72
    assert s.avg_rpm == pytest.approx(2750.0)
    assert s.max_rpm == 5000
    assert s.avg_tps == pytest.approx(37.5)
    assert s.max_tps == pytest.approx(100.0)
    assert s.max_accel_ms2 == pytest.approx(10.0)
    assert s.avg_fuel_lh == pytest.approx(10.25 / 3.0)
    assert s.max_fuel_lh == pytest.approx(6.0)
    assert s.avg_fuel_l100 == pytest.approx(10.25 * 100.0 / (3600.0 * 0.035))
    assert s.max_fuel_l100 == pytest.approx(6.0 * 100.0 / 72.0)
    assert s.median_speed_kmh == pytest.approx(36.0)
    assert s.median_rpm == pytest.approx(2500.0)
    assert s.median_fuel_lh == pytest.approx(2.5)
    assert s.median_fuel_l100 == pytest.approx(6.0 * 100.0 / 72.0)
    assert s.median_tps == pytest.approx(25.0)
    assert s.median_accel_ms2 == pytest.approx(10.0)
    # charts: fuel uses L/100 km when the bike was moving
    assert s.charts.speed_kmh.min == 0.0 and s.charts.speed_kmh.max == 72.0
    assert s.charts.rpm.median == pytest.approx(2500.0)
    assert s.charts.fuel.min == pytest.approx(2.0 * 100.0 / 36.0)
    assert s.charts.fuel.max == pytest.approx(6.0 * 100.0 / 72.0)
    assert s.charts.tps.median == pytest.approx(25.0)
    assert s.charts.accel_ms2.min == pytest.approx(-10.0)
    assert s.charts.accel_ms2.max == pytest.approx(10.0)


def test_compute_empty_and_stopped():
    empty = rs.compute([])
    assert empty.sample_count == 0 and empty.distance_km == 0.0
    assert empty.avg_fuel_l100 is None and empty.median_fuel_l100 is None

    stopped = [
        {"ts": 0.0, "rpm": 1200, "speed_kmh": 0, "throttle_pct": 0.0, "fuel_lh": 1.0},
        {"ts": 2.0, "rpm": 1200, "speed_kmh": 0, "throttle_pct": 0.0, "fuel_lh": 1.5},
    ]
    s = rs.compute(stopped)
    assert s.distance_km == 0.0
    assert s.avg_fuel_l100 is None
    assert s.max_fuel_l100 is None
    assert s.median_fuel_l100 is None
    # no moving sample -> fuel spread falls back to L/h flow
    assert s.charts.fuel.min == pytest.approx(1.0)
    assert s.charts.fuel.max == pytest.approx(1.5)
    assert s.charts.fuel.median == pytest.approx(1.25)
    assert s.avg_speed_kmh == pytest.approx(0.0)
    assert s.avg_fuel_lh == pytest.approx(1.25)


def test_format_metric_value_and_duration():
    assert rs.format_metric_value(1.234, 2, "%") == "1.23 %"
    assert rs.format_metric_value(42.0, 0) == "42"
    assert rs.format_metric_value(float("nan"), 1, "km") == "—"
    assert rs.format_metric_value(None, 1, "km") == "—"
    assert rs.format_ride_duration(0) == "0:00"
    assert rs.format_ride_duration(65) == "1:05"
    assert rs.format_ride_duration(3661) == "1:01:01"
    assert rs.format_ride_duration(-5) == "0:00"


def test_nice_axis_and_ticks():
    ax = rs.nice_axis(0, 100)
    assert (ax.min, ax.max, ax.step) == (0.0, 100.0, 20.0)
    assert ax.ticks == [0.0, 20.0, 40.0, 60.0, 80.0, 100.0]
    assert ax.decimals == 0
    assert rs.format_tick(20.0, 0) == "20"

    ax2 = rs.nice_axis(0.1, 0.9)
    assert ax2.min == pytest.approx(0.0)
    assert ax2.max == pytest.approx(1.0)
    assert ax2.step == pytest.approx(0.2)
    assert ax2.decimals == 1
    assert rs.format_tick(0.6, 1) == "0.6"

    # reversed bounds + degenerate range (padded around the value)
    ax3 = rs.nice_axis(10, 0)
    assert (ax3.min, ax3.max) == (0.0, 10.0)
    ax4 = rs.nice_axis(5, 5)
    assert ax4.min < 5 < ax4.max
    assert ax4.min <= 5 <= ax4.max


def test_time_ticks():
    assert rs.time_ticks(0) == [0.0]
    assert rs.time_ticks(-3) == [0.0]
    assert rs.time_ticks(10) == [0.0, 5.0, 10.0]
    assert rs.time_ticks(3600) == [0.0, 900.0, 1800.0, 2700.0, 3600.0]


def test_decimate_small_series_and_gaps():
    assert rs.decimate([]) == []
    assert rs.decimate([None, float("nan")]) == []
    pts = rs.decimate([1.0, None, 3.0, 4.0])
    assert [(p.index, p.value, p.break_before) for p in pts] == [
        (0, 1.0, False), (2, 3.0, True), (3, 4.0, False),
    ]
    pts2 = rs.decimate([1.0, float("inf"), 2.0])
    assert [(p.index, p.break_before) for p in pts2] == [(0, False), (2, True)]


def test_decimate_large_series_keeps_spikes():
    values = [float(i % 2) for i in range(1000)]
    values[512] = 999.0
    values[700] = -999.0
    pts = rs.decimate(values, max_points=20)
    assert 0 < len(pts) <= 20
    assert [p.index for p in pts] == sorted(p.index for p in pts)
    by_val = {p.value: p.index for p in pts}
    assert by_val[999.0] == 512
    assert by_val[-999.0] == 700
    # max_points < 4 still returns something sane (buckets = max(1, n // 2))
    assert len(rs.decimate(values[:5], max_points=1)) >= 1


def test_ride_curves():
    assert rs.curve_speed(SAMPLES) == [0.0, 36.0, 72.0, 36.0]
    assert rs.curve_rpm(SAMPLES) == [1000.0, 3000.0, 5000.0, 2000.0]
    assert rs.curve_tps(SAMPLES) == [0.0, 50.0, 100.0, 0.0]
    fuel_l100 = rs.curve_fuel(SAMPLES, use_l100=True)
    assert fuel_l100[0] is None
    assert fuel_l100[1] == pytest.approx(3.0 * 100.0 / 36.0)
    assert fuel_l100[2] == pytest.approx(6.0 * 100.0 / 72.0)
    assert fuel_l100[3] == pytest.approx(2.0 * 100.0 / 36.0)
    glow = [s.get("fuel_lh") for s in SAMPLES]
    assert rs.curve_fuel(SAMPLES, use_l100=False) == glow
    # missing fuel key behaves like 0.0 L/h (Android optDouble default)
    assert rs.curve_fuel([{"speed_kmh": 0}], use_l100=False) == [0.0]
    # non-finite fuel is a gap
    assert rs.curve_fuel([{"speed_kmh": 50, "fuel_lh": math.inf}], use_l100=False) == [None]
    acc = rs.curve_accel(SAMPLES)
    assert acc[0] is None
    assert acc[1] == pytest.approx(10.0)
    assert acc[2] == pytest.approx(10.0)
    assert acc[3] == pytest.approx(-10.0)
    # zero dt -> gap
    assert rs.curve_accel([{"ts": 1.0, "speed_kmh": 0}, {"ts": 1.0, "speed_kmh": 10}]) == [None, None]
