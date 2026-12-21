package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pl.hvfr.hondadtool.session.RideSummaryCalc
import pl.hvfr.hondadtool.session.SampleRecord
import pl.hvfr.hondadtool.session.formatMetricValue
import pl.hvfr.hondadtool.session.formatRideDuration

/** Ride summary statistics computed from saved session samples (pure JVM). */
class RideSummaryTest {
    private fun rec(
        ts: Double, speed: Int, fuel: Double, tps: Double, rpm: Int = 3000,
    ) = SampleRecord(
        ts = ts, rpm = rpm, ect = 80.0, tps = tps, map = 400, bat = 13.8,
        speed = speed, inj = 2.5, ign = 20.0, iat = 25.0, fuel = fuel,
    )

    @Test
    fun `summary integrates speed fuel and acceleration over the ride`() {
        val s = RideSummaryCalc.compute(
            listOf(
                rec(0.0, 0, 0.0, 0.0),
                rec(1.0, 36, 2.0, 50.0),
                rec(2.0, 72, 4.0, 100.0),
            )
        )
        assertEquals(3, s.sampleCount)
        assertEquals(2.0, s.durationSec, 1e-9)
        assertEquals(0.02, s.distanceKm, 1e-9)
        assertEquals(36.0, s.avgSpeedKmh, 1e-6)
        assertEquals(72, s.maxSpeedKmh)
        assertEquals(2.0, s.avgFuelLh, 1e-6)
        assertEquals(4.0, s.maxFuelLh, 1e-9)
        assertEquals(5.5555556, s.avgFuelL100!!, 1e-5)
        assertEquals(5.5555556, s.maxFuelL100!!, 1e-5)
        assertEquals(50.0, s.avgTps, 1e-9)
        assertEquals(100.0, s.maxTps, 1e-9)
        assertEquals(10.0, s.maxAccelMs2, 1e-6)
    }

    @Test
    fun `short crawl falls back to L per h and deceleration is not max acceleration`() {
        val s = RideSummaryCalc.compute(
            listOf(
                rec(100.0, 10, 3.0, 20.0),
                rec(101.0, 10, 3.0, 20.0),
                rec(102.0, 0, 3.0, 20.0),
            )
        )
        assertEquals(2.0, s.durationSec, 1e-9)
        assertEquals(15.0 / 3600.0, s.distanceKm, 1e-9)
        assertEquals(7.5, s.avgSpeedKmh, 1e-6)
        assertEquals(3.0, s.avgFuelLh, 1e-6)
        assertNull(s.avgFuelL100)
        assertEquals(30.0, s.maxFuelL100!!, 1e-9)
        assertEquals(0.0, s.maxAccelMs2, 1e-9)
    }

    @Test
    fun `empty session and duration formatting`() {
        val s = RideSummaryCalc.compute(emptyList())
        assertEquals(0, s.sampleCount)
        assertEquals(0.0, s.distanceKm, 0.0)
        assertEquals(0.0, s.avgRpm, 0.0)
        assertEquals(0, s.maxRpm)
        assertNull(s.avgFuelL100)
        assertNull(s.maxFuelL100)
        assertEquals("0:00", formatRideDuration(0.0))
        assertEquals("1:05", formatRideDuration(65.9))
        assertEquals("1:01:01", formatRideDuration(3661.0))
    }

    @Test
    fun `summary reports average and maximum rpm and median charts`() {
        val s = RideSummaryCalc.compute(
            listOf(
                rec(0.0, 0, 1.0, 0.0, rpm = 1200),
                rec(1.0, 30, 2.0, 25.0, rpm = 4000),
                rec(2.0, 60, 4.0, 50.0, rpm = 8000),
                rec(3.0, 90, 5.0, 100.0, rpm = 10000),
            )
        )
        assertEquals(5800.0, s.avgRpm, 1e-9)
        assertEquals(10000, s.maxRpm)
        // sorted speeds: 0, 30, 60, 90 -> median 45, Q1 22.5, Q3 67.5
        assertEquals(45.0, s.medianSpeedKmh, 1e-9)
        assertEquals(45.0, s.charts.speedKmh.median, 1e-9)
        assertEquals(0.0, s.charts.speedKmh.min, 1e-9)
        assertEquals(22.5, s.charts.speedKmh.q1, 1e-9)
        assertEquals(67.5, s.charts.speedKmh.q3, 1e-9)
        assertEquals(90.0, s.charts.speedKmh.max, 1e-9)
        assertEquals(45.0, s.charts.speedKmh.avg, 1e-9)
        // sorted rpm: 1200, 4000, 8000, 10000 -> median 6000, Q1 3300, Q3 8500
        assertEquals(6000.0, s.medianRpm, 1e-9)
        assertEquals(6000.0, s.charts.rpm.median, 1e-9)
        assertEquals(1200.0, s.charts.rpm.min, 1e-9)
        assertEquals(3300.0, s.charts.rpm.q1, 1e-9)
        assertEquals(8500.0, s.charts.rpm.q3, 1e-9)
        assertEquals(10000.0, s.charts.rpm.max, 1e-9)
        assertEquals(5800.0, s.charts.rpm.avg, 1e-9)
        // TPS clamped to 0..100 in both the table row and the median chart
        assertEquals(43.75, s.avgTps, 1e-9)
        assertEquals(100.0, s.maxTps, 1e-9)
        assertEquals(37.5, s.medianTps, 1e-9)
        assertEquals(37.5, s.charts.tps.median, 1e-9)
        assertEquals(18.75, s.charts.tps.q1, 1e-9)
        assertEquals(62.5, s.charts.tps.q3, 1e-9)
    }

    @Test
    fun `percent chart unit is appended literally and never treated as format specifier`() {
        // Regression 0.9.107: "%.1f %".format(...) crashed with
        // UnknownFormatConversionException when opening the TPS median chart.
        assertEquals("${"%.1f".format(50.0)} %", formatMetricValue(50.0, 1, "%"))
        assertEquals("${"%.1f".format(100.0)} %", formatMetricValue(100.0, 1, "%"))
        assertEquals("${"%.1f".format(0.0)} %", formatMetricValue(0.0, 1, "%"))
    }

    @Test
    fun `metric value formatting covers all summary chart units and non finite values`() {
        fun n(v: Double, d: Int) = "%.${d}f".format(v)
        assertEquals("${n(62.0, 1)} km/h", formatMetricValue(62.0, 1, "km/h"))
        assertEquals("${n(4355.0, 0)} rpm", formatMetricValue(4355.0, 0, "rpm"))
        assertEquals("${n(4355.0, 0)} obr/min", formatMetricValue(4355.0, 0, "obr/min"))
        assertEquals("${n(4.1, 1)} L/100 km", formatMetricValue(4.1, 1, "L/100 km"))
        assertEquals("${n(4.1, 2)} L/100 km", formatMetricValue(4.1, 2, "L/100 km"))
        assertEquals("${n(2.0, 1)} L/h", formatMetricValue(2.0, 1, "L/h"))
        assertEquals("${n(7.9936, 2)} m/s²", formatMetricValue(7.9936, 2, "m/s²"))
        assertEquals(n(12.0, 0), formatMetricValue(12.0, 0))
        assertEquals("—", formatMetricValue(Double.NaN, 1, "%"))
        assertEquals("—", formatMetricValue(Double.POSITIVE_INFINITY, 1, "%"))
    }

    @Test
    fun `median and spread handle odd counts and ignore non finite values`() {
        assertEquals(0.0, RideSummaryCalc.median(emptyList()), 0.0)
        assertEquals(0.0, RideSummaryCalc.median(listOf(Double.NaN)), 0.0)
        assertEquals(2000.0, RideSummaryCalc.median(listOf(1000.0, 3000.0, Double.POSITIVE_INFINITY, 2000.0)), 0.0)
        val sp = RideSummaryCalc.spread(listOf(10.0, Double.NaN, 20.0, 30.0))
        assertEquals(10.0, sp.min, 1e-9)
        assertEquals(15.0, sp.q1, 1e-9)
        assertEquals(20.0, sp.median, 1e-9)
        assertEquals(25.0, sp.q3, 1e-9)
        assertEquals(30.0, sp.max, 1e-9)
        assertEquals(20.0, sp.avg, 1e-9)
        // single sample: flat spread at that value
        val flat = RideSummaryCalc.spread(listOf(42.0))
        assertEquals(42.0, flat.min, 1e-9)
        assertEquals(42.0, flat.max, 1e-9)
        assertEquals(42.0, flat.median, 1e-9)
    }
}
