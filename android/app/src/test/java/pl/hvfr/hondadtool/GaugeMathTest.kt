package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Test
import pl.hvfr.hondadtool.ui.GaugeMath

/** Gauge math for the Cockpit tab (clamping + plain integer texts). */
class GaugeMathTest {

    @Test
    fun `gauge fractions are clamped to 0-1`() {
        assertEquals(0f, GaugeMath.rpmFraction(0))
        assertEquals(1f, GaugeMath.rpmFraction(15000))
        assertEquals(0.25f, GaugeMath.rpmFraction(3000), 0.001f)
        assertEquals(0f, GaugeMath.speedFraction(-5))
        assertEquals(1f, GaugeMath.speedFraction(999))
        assertEquals(0.5f, GaugeMath.speedFraction(100), 0.001f)
    }

    @Test
    fun `gauge texts show the real value, only negatives clamp to zero`() {
        assertEquals("0", GaugeMath.rpmText(0))
        assertEquals("12500", GaugeMath.rpmText(12500))
        assertEquals("13000", GaugeMath.rpmText(13000)) // above the axis max: still shown
        assertEquals("0", GaugeMath.rpmText(-100))
        assertEquals("128", GaugeMath.speedText(128))
        assertEquals("240", GaugeMath.speedText(240))
        assertEquals("0", GaugeMath.speedText(-1))
        assertEquals("0", GaugeMath.speedText(0))
        assertEquals("0", GaugeMath.speedText(null as Int?)) // stopped / no sample → 0, never a dash
    }
}
