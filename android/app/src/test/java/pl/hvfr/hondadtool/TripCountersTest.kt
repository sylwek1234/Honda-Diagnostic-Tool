package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.session.SampleRecord
import pl.hvfr.hondadtool.session.TripStats
import pl.hvfr.hondadtool.ui.AverageSpeedGate
import pl.hvfr.hondadtool.ui.TripCounter
import pl.hvfr.hondadtool.ui.TripResets
import pl.hvfr.hondadtool.ui.since
import pl.hvfr.hondadtool.ui.cockpitClockAt
import pl.hvfr.hondadtool.ui.summaryButtonAt
import pl.hvfr.hondadtool.ui.tripCounterAt

/** Zeroing the "Cyfrowy" trip counters (DYSTANS / ŚREDNIA PRĘDKOŚĆ / SPALANIE). */
class TripCountersTest {

    private fun rec(ts: Double, speed: Int, fuel: Double = 0.0) =
        SampleRecord(ts, rpm = 4000, ect = 80.0, tps = 0.0, map = 0, bat = 12.0,
                     speed = speed, inj = 0.0, ign = 0.0, iat = 0.0, fuel = fuel)

    @Test
    fun `reset marks are independent per counter and immutable`() {
        val r0 = TripResets.NONE
        TripCounter.entries.forEach {
            assertFalse(r0.active(it))
            assertNull(r0.fromTs(it))
        }
        val r1 = r0.reset(TripCounter.DISTANCE, 100.0)
        assertTrue(r1.active(TripCounter.DISTANCE))
        assertEquals(100.0, r1.fromTs(TripCounter.DISTANCE)!!, 0.0)
        assertFalse(r1.active(TripCounter.AVG_SPEED))
        assertFalse(r1.active(TripCounter.FUEL))
        assertFalse(r0.active(TripCounter.DISTANCE)) // original untouched

        val r2 = r1.reset(TripCounter.AVG_SPEED, 120.0)
        assertEquals(100.0, r2.fromTs(TripCounter.DISTANCE)!!, 0.0)
        assertEquals(120.0, r2.fromTs(TripCounter.AVG_SPEED)!!, 0.0)
        assertFalse(r2.active(TripCounter.FUEL))

        val r3 = r2.reset(TripCounter.FUEL, 140.0)
        assertEquals(140.0, r3.fromTs(TripCounter.FUEL)!!, 0.0)
        // zeroing a counter again moves its start to the newer moment
        val r4 = r3.reset(TripCounter.DISTANCE, 160.0)
        assertEquals(160.0, r4.fromTs(TripCounter.DISTANCE)!!, 0.0)
        assertEquals(120.0, r4.fromTs(TripCounter.AVG_SPEED)!!, 0.0)
        assertEquals(140.0, r4.fromTs(TripCounter.FUEL)!!, 0.0)
    }

    @Test
    fun `since keeps only samples at or after the zeroing timestamp`() {
        val s = (0..3).map { rec(it.toDouble(), 36) }
        assertEquals(listOf(0.0, 1.0, 2.0, 3.0), s.since(null).map { it.ts })
        assertEquals(listOf(2.0, 3.0), s.since(2.0).map { it.ts })
        assertEquals(listOf(2.0, 3.0), s.since(1.5).map { it.ts })
        assertTrue(s.since(4.0).isEmpty())
        assertTrue(emptyList<SampleRecord>().since(0.0).isEmpty())
    }

    @Test
    fun `zeroing distance counts distance from the marked sample only`() {
        val s = (0..10).map { rec(it.toDouble(), 36) }
        val full = TripStats.compute(s)!!
        assertEquals(0.1, full.distanceKm, 1e-9)
        val reset = TripStats.compute(s.since(5.0))!!
        assertEquals(0.05, reset.distanceKm, 1e-9) // 36 km/h × 5 s
        // no new interval yet → compute is null, the UI shows 0.0
        assertNull(TripStats.compute(s.since(10.0)))
    }

    @Test
    fun `zeroing average speed recomputes it over the new span`() {
        // 5 s stopped, then 5 s at 36 km/h: the transition interval (4→5 s,
        // mean 18 km/h) lifts the full average to 19.8 km/h; from the moment
        // of zeroing only the moving part counts → 36 km/h
        val s = (0..4).map { rec(it.toDouble(), 0) } + (5..10).map { rec(it.toDouble(), 36) }
        assertEquals(19.8, TripStats.compute(s)!!.avgSpeedKmh, 1e-9)
        val reset = TripStats.compute(s.since(5.0))!!
        assertEquals(36.0, reset.avgSpeedKmh, 1e-9)
    }

    @Test
    fun `zeroing average fuel recomputes consumption from the marked sample`() {
        val s = (0..5).map { rec(it.toDouble(), 36, 2.0) } +
            (6..10).map { rec(it.toDouble(), 36, 8.0) }
        val full = TripStats.compute(s)!!
        assertTrue(full.fuelL100!! < 22.0)
        val reset = TripStats.compute(s.since(6.0))!!
        assertEquals(22.222222, reset.fuelL100!!, 1e-5) // 100 · 8 L/h / 36 km/h
        assertEquals(8.0, reset.avgFuelLh, 1e-9)
        // before a new interval exists the counter is 0.0 (no old average shown)
        assertNull(TripStats.compute(s.since(10.0)))
    }

    @Test
    fun `bottom row hit test picks the tapped trip counter`() {
        assertEquals(TripCounter.DISTANCE, tripCounterAt(40f, 380f))
        assertEquals(TripCounter.DISTANCE, tripCounterAt(241.9f, 440f))
        assertEquals(TripCounter.AVG_SPEED, tripCounterAt(242f, 340f))
        assertEquals(TripCounter.AVG_SPEED, tripCounterAt(444.9f, 400f))
        assertEquals(TripCounter.FUEL, tripCounterAt(445f, 400f))
        assertEquals(TripCounter.FUEL, tripCounterAt(647f, 400f))
        assertNull(tripCounterAt(39.9f, 380f))
        assertNull(tripCounterAt(660f, 380f))    // the clock tile (not a trip counter)
        assertNull(tripCounterAt(850.1f, 380f))  // right of the clock: the summary button
        assertNull(tripCounterAt(920.1f, 380f))
        assertNull(tripCounterAt(370f, 339.9f)) // divider / dashboard above
        // clock tile zone: 4th column of the bottom row
        assertTrue(cockpitClockAt(650f, 380f))
        assertTrue(cockpitClockAt(748f, 440f))
        assertTrue(cockpitClockAt(854.9f, 340f))
        assertFalse(cockpitClockAt(644.9f, 380f))
        assertFalse(cockpitClockAt(855.1f, 380f))
        assertFalse(cockpitClockAt(748f, 339.9f))
        assertFalse(cockpitClockAt(748f, 440.1f))
        assertNull(tripCounterAt(370f, 440.1f)) // below the card
    }

    @Test
    fun `summary button zone sits right of the fuel counter`() {
        assertTrue(summaryButtonAt(930f, 390f))
        assertTrue(summaryButtonAt(898f, 350f))
        assertTrue(summaryButtonAt(955f, 430f))
        // icon is drawn at x 902..958 / y 362..418 — inside the zone
        assertTrue(summaryButtonAt(902f, 362f))
        assertTrue(summaryButtonAt(958f, 418f))
        // outside the zone: fuel column, above the strip, beyond the card
        assertFalse(summaryButtonAt(890f, 390f))
        assertFalse(summaryButtonAt(300f, 390f))
        assertFalse(summaryButtonAt(900f, 344.9f))
        assertFalse(summaryButtonAt(900f, 438.1f))
        assertFalse(summaryButtonAt(958.1f, 390f))
    }

    @Test
    fun `zeroing average speed shows zero at once instead of waiting for 3 s`() {
        val gate = AverageSpeedGate(3_000L)
        val session = 7 to null
        assertEquals(25.0, gate.update(0L, session, 25.0)!!, 0.0)
        assertEquals(25.0, gate.update(100L, session, 30.0)!!, 0.0)
        // the reset changes the throttle key (same ride, new zeroing mark)
        val zeroed = 7 to 6.0
        assertEquals(0.0, gate.update(200L, zeroed, 0.0)!!, 0.0)
        assertEquals(0.0, gate.update(1_000L, zeroed, 10.0)!!, 0.0) // still within 3 s
        assertEquals(10.0, gate.update(3_200L, zeroed, 10.0)!!, 0.0)
    }
}
