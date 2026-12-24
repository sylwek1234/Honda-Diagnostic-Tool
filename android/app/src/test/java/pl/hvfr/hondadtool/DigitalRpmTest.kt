package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.ui.DigitalRpm

/** "Cyfrowy" RPM bar thresholds: the fill colour starts changing from 5000 rpm. */
class DigitalRpmTest {

    @Test
    fun `colour starts changing at 5000 rpm`() {
        assertEquals(5000, DigitalRpm.COLOR_FROM_RPM)
        assertEquals(5000f / 12000f, DigitalRpm.stopFractions[1], 1e-6f)
        assertEquals(0.60f, DigitalRpm.stopFractions[2], 0f)
        assertTrue(DigitalRpm.stopFractions[1] < DigitalRpm.stopFractions[2])
        assertEquals(DigitalRpm.stopFractions[1], DigitalRpm.fraction(5000), 1e-7f)
        assertTrue(DigitalRpm.fraction(5500) > DigitalRpm.stopFractions[1])
    }

    @Test
    fun `fraction covers the whole 0-12000 range and clamps`() {
        assertEquals(0f, DigitalRpm.fraction(0), 0f)
        assertEquals(0.5f, DigitalRpm.fraction(6000), 1e-7f)
        assertEquals(1f, DigitalRpm.fraction(12000), 0f)
        assertEquals(0f, DigitalRpm.fraction(-100), 0f)
        assertEquals(1f, DigitalRpm.fraction(20000), 0f)
    }

    @Test
    fun `gradient stops are strictly increasing from 0 to 1`() {
        val s = DigitalRpm.stopFractions
        assertEquals(5, s.size)
        assertEquals(0f, s.first(), 0f)
        assertEquals(1f, s.last(), 0f)
        for (i in 1 until s.size) assertTrue("stop $i", s[i] > s[i - 1])
    }
}
