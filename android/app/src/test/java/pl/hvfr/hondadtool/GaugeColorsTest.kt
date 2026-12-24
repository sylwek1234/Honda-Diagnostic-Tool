package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.ui.GaugeColors

/** Smooth dashboard colour scales: coolant blue→yellow→red at 100 °C, RPM yellow ~5000 / red ~10000. */
class GaugeColorsTest {

    @Test
    fun `coolant uses the rpm palette, cyan cold, yellow at 70, red at 100, dark red at 110`() {
        assertEquals(GaugeColors.ARGB_CYAN, GaugeColors.tempArgb(10.0))
        assertEquals(GaugeColors.ARGB_CYAN, GaugeColors.tempArgb(5.0))
        assertEquals(GaugeColors.ARGB_YELLOW, GaugeColors.tempArgb(70.0))
        assertEquals(GaugeColors.ARGB_RED, GaugeColors.tempArgb(100.0))
        assertEquals(GaugeColors.ARGB_DARK_RED, GaugeColors.tempArgb(110.0))
        assertEquals(GaugeColors.ARGB_DARK_RED, GaugeColors.tempArgb(115.0))
    }

    @Test
    fun `coolant colour changes smoothly through green hues between the anchors`() {
        val ramp = (40..100 step 5).map { GaugeColors.tempArgb(it.toDouble()) }
        assertEquals(ramp.size, ramp.distinct().size)
        assertTrue(ramp.all { (it ushr 24) == 0xFF })
        // cyan -> yellow is interpolated in hue, so the 55 °C midpoint is green, not grey
        val mid = GaugeColors.tempArgb(55.0)
        val r = (mid shr 16) and 0xFF
        val g = (mid shr 8) and 0xFF
        val b = mid and 0xFF
        assertTrue("mid cold→warm should be green-dominant", g > r && g > b)
    }

    @Test
    fun `rpm is cyan at idle, yellow at 5000 and red at 10000`() {
        assertEquals(GaugeColors.ARGB_CYAN, GaugeColors.rpmArgb(0f))
        assertEquals(GaugeColors.ARGB_CYAN, GaugeColors.rpmArgb(-100f))
        assertEquals(GaugeColors.ARGB_YELLOW, GaugeColors.rpmArgb(5000f))
        assertEquals(GaugeColors.ARGB_RED, GaugeColors.rpmArgb(10000f))
        assertEquals(GaugeColors.ARGB_DARK_RED, GaugeColors.rpmArgb(12000f))
        assertEquals(GaugeColors.ARGB_DARK_RED, GaugeColors.rpmArgb(15000f))
    }

    @Test
    fun `rpm colour changes smoothly around 5000 and 10000`() {
        val nearYellow = (4500..5500 step 100).map { GaugeColors.rpmArgb(it.toFloat()) }
        assertEquals(nearYellow.size, nearYellow.distinct().size)
        val nearRed = (9500..10500 step 100).map { GaugeColors.rpmArgb(it.toFloat()) }
        assertEquals(nearRed.size, nearRed.distinct().size)
        // cyan -> yellow midpoint passes through green rather than grey
        val mid = GaugeColors.rpmArgb(2500f)
        val r = (mid shr 16) and 0xFF
        val g = (mid shr 8) and 0xFF
        val b = mid and 0xFF
        assertTrue("mid cyan→yellow should be green-dominant", g > r && g > b)
    }
}
