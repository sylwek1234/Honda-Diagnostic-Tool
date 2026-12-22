package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.ui.DashboardStyle
import pl.hvfr.hondadtool.ui.GaugeMath

/** Live-tab layout / graphic styles (pure logic: prefs parsing + gauge math). */
class DashboardStyleTest {

    @Test
    fun `fromKey maps known keys and falls back to CLASSIC`() {
        assertEquals(DashboardStyle.CLASSIC, DashboardStyle.fromKey("classic"))
        assertEquals(DashboardStyle.BIG_NUMBERS, DashboardStyle.fromKey("big_numbers"))
        assertEquals(DashboardStyle.BARS, DashboardStyle.fromKey("bars"))
        assertEquals(DashboardStyle.ARCS, DashboardStyle.fromKey("arcs"))
        assertEquals(DashboardStyle.CLASSIC, DashboardStyle.fromKey(null))
        assertEquals(DashboardStyle.CLASSIC, DashboardStyle.fromKey("bogus"))
    }

    @Test
    fun `style keys and labels are unique and non-empty`() {
        val keys = DashboardStyle.entries.map { it.key }
        val labels = DashboardStyle.entries.map { it.label }
        assertEquals(keys.size, keys.toSet().size)
        assertEquals(labels.size, labels.toSet().size)
        assertTrue(keys.all { it.isNotBlank() })
        assertTrue(labels.all { it.isNotBlank() })
    }

    @Test
    fun `only the three gauge styles are gauge styles`() {
        assertFalse(DashboardStyle.CLASSIC.isGauge)
        assertTrue(DashboardStyle.BIG_NUMBERS.isGauge)
        assertTrue(DashboardStyle.BARS.isGauge)
        assertTrue(DashboardStyle.ARCS.isGauge)
    }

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
    }
}
