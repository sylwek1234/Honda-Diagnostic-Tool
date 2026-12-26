package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pl.hvfr.hondadtool.core.DctGear
import pl.hvfr.hondadtool.core.GearPos

/**
 * DCT gear estimation from rpm/speed for the 38770-MGH (VFR1200X).
 * Sample points are REAL frames from the 2026-12-26 riding logs
 * (D/S/MT modes); cluster centres 91/68.7/52.5/44.2/38.7/35.2 rpm per km/h.
 */
class DctGearTest {
    @Test
    fun `real riding samples map to the six gears`() {
        // rpm, speed, expected gear — from the D/S/MT logs
        val samples = listOf(
            triple(1387, 16, 1),   // cold DCT creep, 1st
            triple(1917, 27, 2),
            triple(1687, 32, 3),
            triple(2536, 57, 4),
            triple(2096, 40, 3),   // decel in 3rd
            triple(2191, 62, 6),
            triple(2264, 64, 6),   // cruise 64 km/h
            triple(2098, 59, 6),
            triple(1996, 36, 3),
        )
        for ((rpm, speed, expected) in samples) {
            assertEquals("rpm=$rpm speed=$speed", expected, DctGear.gearFor(rpm, speed))
        }
    }

    @Test
    fun `standing and shift transitions return null`() {
        assertNull(DctGear.gearFor(1400, 0))    // standing
        assertNull(DctGear.gearFor(1200, 3))    // creeping too slow
        assertNull(DctGear.gearFor(500, 20))    // engine off, coasting
        assertNull(DctGear.gearFor(1800, 30))   // ratio 60.0 — between clusters
        assertNull(DctGear.gearFor(1426, 24))   // ratio 59.4 — real engine-braking sample
        assertNull(DctGear.gearFor(2200, 78))   // ratio 28.2 — beyond 6th
    }

    @Test
    fun `first gear clutch slip keeps gear one instead of neutral`() {
        // real samples from the 14:17 ride: slipping 1st inflates the ratio
        assertEquals(1, DctGear.gearFor(1606, 8))    // ratio 200.8 — creep slip
        assertEquals(1, DctGear.gearFor(1209, 10))   // ratio 120.9
        assertEquals(1, DctGear.gearFor(2000, 21))   // ratio 95.2
        assertEquals(1, DctGear.gearFor(1700, 19))   // ratio 89.5
        // heavy 2nd-gear slip (ratio ~79) stays out of the 1st band: hold last
        assertNull(DctGear.gearFor(1500, 19))        // ratio 78.9
        assertEquals(2, DctGear.gearFor(1374, 20))   // ratio 68.7 — 2nd
        assertEquals(3, DctGear.gearFor(1400, 25))   // ratio 56.0 — 3rd
    }

    @Test
    fun `gear number converts to the display byte code`() {
        assertEquals(0x01, GearPos.byteForGear(1))
        assertEquals(0x03, GearPos.byteForGear(2))
        assertEquals(0x06, GearPos.byteForGear(3))
        assertEquals(0x05, GearPos.byteForGear(4))
        assertEquals(0x02, GearPos.byteForGear(5))
        assertEquals(0x04, GearPos.byteForGear(6))
        assertEquals(0x07, GearPos.byteForGear(0))
    }

    private fun triple(rpm: Int, speed: Int, gear: Int): Triple<Int, Int, Int> = Triple(rpm, speed, gear)
}