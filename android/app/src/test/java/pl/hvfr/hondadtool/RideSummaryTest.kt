package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pl.hvfr.hondadtool.session.RideSummaryCalc
import pl.hvfr.hondadtool.session.SampleRecord
import pl.hvfr.hondadtool.session.formatRideDuration

/** Ride summary statistics computed from saved session samples (pure JVM). */
class RideSummaryTest {
    private fun rec(
        ts: Double, speed: Int, fuel: Double, tps: Double,
    ) = SampleRecord(
        ts = ts, rpm = 3000, ect = 80.0, tps = tps, map = 400, bat = 13.8,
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
        assertNull(s.avgFuelL100)
        assertNull(s.maxFuelL100)
        assertEquals("0:00", formatRideDuration(0.0))
        assertEquals("1:05", formatRideDuration(65.9))
        assertEquals("1:01:01", formatRideDuration(3661.0))
    }
}
