package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.ui.DigitalRpm

/** "Cyfrowy"/shared RPM scale: yellow around 5000 rpm, red around 10000 rpm. */
class DigitalRpmTest {

    @Test
    fun `gradient anchors are yellow at 5000 and red at 10000 rpm`() {
        assertEquals(5000, DigitalRpm.YELLOW_RPM)
        assertEquals(10000, DigitalRpm.RED_RPM)
        val s = DigitalRpm.stopFractions
        assertEquals(4, s.size)
        assertEquals(0f, s[0], 0f)
        assertEquals(5000f / 12000f, s[1], 1e-6f)
        assertEquals(10000f / 12000f, s[2], 1e-6f)
        assertEquals(1f, s[3], 0f)
        assertEquals(s[1], DigitalRpm.fraction(5000), 1e-7f)
        assertEquals(s[2], DigitalRpm.fraction(10000), 1e-7f)
        assertTrue(s[1] < s[2])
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
        assertEquals(4, s.size)
        assertEquals(0f, s.first(), 0f)
        assertEquals(1f, s.last(), 0f)
        for (i in 1 until s.size) assertTrue("stop $i", s[i] > s[i - 1])
    }
}
