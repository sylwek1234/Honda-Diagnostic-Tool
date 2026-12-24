package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pl.hvfr.hondadtool.session.SampleRecord
import pl.hvfr.hondadtool.session.TripStats

/** Trip statistics (distance / average speed / L/100) for the "Cyfrowy" cockpit. */
class TripStatsTest {

    private fun rec(ts: Double, speed: Int, fuel: Double = 0.0) =
        SampleRecord(ts, rpm = 4000, ect = 80.0, tps = 0.0, map = 0, bat = 12.0,
                     speed = speed, inj = 0.0, ign = 0.0, iat = 0.0, fuel = fuel)

    @Test
    fun `needs at least two samples with time advancing`() {
        assertNull(TripStats.compute(emptyList()))
        assertNull(TripStats.compute(listOf(rec(1.0, 50))))
        assertNull(TripStats.compute(listOf(rec(5.0, 36), rec(5.0, 36))))
        assertNull(TripStats.compute(listOf(rec(5.0, 36), rec(4.0, 36))))
    }

    @Test
    fun `constant speed gives distance and average`() {
        val s = (0..10).map { rec(100.0 + it, 36) }
        val r = TripStats.compute(s)!!
        assertEquals(0.1, r.distanceKm, 1e-9)   // 36 km/h × 10 s
        assertEquals(36.0, r.avgSpeedKmh, 1e-9)
        assertEquals(0.0, r.avgFuelLh, 1e-9)
        assertNull(r.fuelL100)                  // < 1 km: L/100 not meaningful
    }

    @Test
    fun `average includes standstill and fuel needs distance`() {
        // 60 s at 72 km/h + 60 s stopped → 1.2 km + 0.01 km braking second = 1.21 km
        // in 120 s → avg 36.3 km/h
        val s = (0..60).map { rec(it.toDouble(), 72, 6.0) } +
            (61..120).map { rec(it.toDouble(), 0, 1.0) }
        val r = TripStats.compute(s)!!
        assertEquals(1.21, r.distanceKm, 1e-9)
        assertEquals(36.3, r.avgSpeedKmh, 1e-9)
        // fuel: 60 s × 6 L/h + transition (6+1)/2 L/h + 59 s × 1 L/h
        val litres = 0.1 + 3.5 / 3600.0 + 59 / 3600.0
        assertEquals(100.0 * litres / 1.21, r.fuelL100!!, 1e-9)
        assertEquals(litres / (120.0 / 3600.0), r.avgFuelLh, 1e-9)
    }

    @Test
    fun `gaps are clamped to ten seconds`() {
        val r = TripStats.compute(listOf(rec(0.0, 36), rec(100.0, 36)))!!
        assertEquals(0.1, r.distanceKm, 1e-9)   // gap clamped to 10 s
        assertEquals(36.0, r.avgSpeedKmh, 1e-9)
    }

    @Test
    fun `speed ramp uses the trapezoid rule`() {
        // 0 → 36 km/h over 10 s: mean 18 km/h × 10 s = 0.05 km
        val r = TripStats.compute(listOf(rec(0.0, 0), rec(10.0, 36)))!!
        assertEquals(0.05, r.distanceKm, 1e-9)
        assertEquals(18.0, r.avgSpeedKmh, 1e-9)
    }
}
