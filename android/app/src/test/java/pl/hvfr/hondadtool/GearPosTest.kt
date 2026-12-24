package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pl.hvfr.hondadtool.core.GearPos

/**
 * Gear-position decoding for 0xD1 byte[2]. Calibration from the 2026-12-24
 * A/B table scans on a real VFR800F (RC79) — see core/GearPos.kt.
 */
class GearPosTest {

    @Test
    fun `each gear byte maps to its gear per the scan calibration`() {
        assertEquals("1", GearPos.label(1))
        assertEquals("2", GearPos.label(3))
        assertEquals("3", GearPos.label(6))
        assertEquals("4", GearPos.label(5))
        assertEquals("5", GearPos.label(2))
        assertEquals("6", GearPos.label(4))
        assertEquals(1, GearPos.number(1))
        assertEquals(2, GearPos.number(3))
        assertEquals(3, GearPos.number(6))
        assertEquals(4, GearPos.number(5))
        assertEquals(5, GearPos.number(2))
        assertEquals(6, GearPos.number(4))
    }

    @Test
    fun `neutral is byte 7`() {
        assertEquals("N", GearPos.label(7))
        assertEquals(0, GearPos.number(7))
    }

    @Test
    fun `unknown bytes and null give no label`() {
        assertNull(GearPos.label(null))
        assertNull(GearPos.label(0))
        assertNull(GearPos.label(8))
        assertNull(GearPos.label(255))
        assertNull(GearPos.number(null))
        assertNull(GearPos.number(9))
    }
}
