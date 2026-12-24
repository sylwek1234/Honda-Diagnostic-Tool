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
        assertEquals(0.0, r.fuelL100!!, 1e-9)   // short trip still yields L/100 (0 fuel used)
    }

    @Test
    fun `standstill trip has average flow but no L-100`() {
        val s = (0..10).map { rec(it.toDouble(), 0, 1.5) }
        val r = TripStats.compute(s)!!
        assertEquals(0.0, r.distanceKm, 1e-9)
        assertNull(r.fuelL100)
        assertEquals(1.5, r.avgFuelLh, 1e-9)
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
    fun `speed ramp uses the trapezoid rule and L-100 works on short trips`() {
        // 0 → 36 km/h over 10 s: mean 18 km/h × 10 s = 0.05 km; fuel 0 → 6 L/h
        val r = TripStats.compute(listOf(rec(0.0, 0), rec(10.0, 36, 6.0)))!!
        assertEquals(0.05, r.distanceKm, 1e-9)
        assertEquals(18.0, r.avgSpeedKmh, 1e-9)
        val litres = 3.0 * 10.0 / 3600.0
        assertEquals(100.0 * litres / 0.05, r.fuelL100!!, 1e-9)
        assertEquals(litres / (10.0 / 3600.0), r.avgFuelLh, 1e-9)
    }

    @Test
    fun `fuel readout is L-100 while moving and L-h at standstill`() {
        val s = (0..60).map { rec(it.toDouble(), 72, 6.0) } +
            (61..120).map { rec(it.toDouble(), 0, 1.0) }
        val r = TripStats.compute(s)!!
        val moving = TripStats.fuelReadout(r, speedKmh = 72, instantFuelLh = 99.0)!!
        assertEquals("L/100", moving.unit)
        assertEquals("%.1f".format(r.fuelL100!!), moving.value)
        val stopped = TripStats.fuelReadout(r, speedKmh = 0, instantFuelLh = 99.0)!!
        assertEquals("L/h", stopped.unit)
        assertEquals("%.1f".format(r.avgFuelLh), stopped.value)
        // no samples yet → current flow: 6 L/h at 72 km/h = 8.3 L/100 km; 0.7 L/h idle
        val instantMoving = TripStats.fuelReadout(null, 72, 6.0)!!
        assertEquals("%.1f".format(100.0 * 6.0 / 72.0), instantMoving.value)
        assertEquals("L/100", instantMoving.unit)
        val instantIdle = TripStats.fuelReadout(null, 0, 0.7)!!
        assertEquals("%.1f".format(0.7), instantIdle.value)
        assertEquals("L/h", instantIdle.unit)
        assertNull(TripStats.fuelReadout(null, 0, null))
        assertNull(TripStats.fuelReadout(null, 50, null))
    }

    @Test
    fun `fuel readout drops decimals for very rich readings`() {
        // moving 10 km/h at 20 L/h = 200 L/100 km
        val r = TripStats.fuelReadout(null, 10, 20.0)!!
        assertEquals("200", r.value)
        assertEquals("L/100", r.unit)
    }
}
