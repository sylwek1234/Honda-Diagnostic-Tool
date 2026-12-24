package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pl.hvfr.hondadtool.session.SampleRecord
import pl.hvfr.hondadtool.ui.GaugeMath

/** Gauge math for the Cockpit tab (clamping + plain integer texts). */
class GaugeMathTest {

    private fun rec(ts: Double, speed: Int) =
        SampleRecord(ts, rpm = 4000, ect = 80.0, tps = 0.0, map = 0, bat = 12.0,
                     speed = speed, inj = 0.0, ign = 0.0, iat = 0.0, fuel = 0.0)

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

    @Test
    fun `acceleration over a two second window`() {
        // 0 → 36 km/h (10 m/s) in 2.0 s → 5.0 m/s²
        val ride = listOf(rec(0.0, 0), rec(0.5, 9), rec(1.0, 18), rec(2.0, 36))
        assertEquals(5.0f, GaugeMath.accelMs2(ride)!!, 0.01f)
        // deceleration is negative: 72 → 0 km/h over 2.0 s → −10 m/s²
        val brake = listOf(rec(0.0, 72), rec(1.0, 36), rec(2.0, 0))
        assertEquals(-10.0f, GaugeMath.accelMs2(brake)!!, 0.01f)
        // steady speed → 0.0 m/s²
        val cruise = (0..4).map { rec(it * 0.5, 90) }
        assertEquals(0.0f, GaugeMath.accelMs2(cruise)!!, 0.01f)
    }

    @Test
    fun `acceleration is null for young sessions, gaps and single samples`() {
        assertNull(GaugeMath.accelMs2(emptyList()))
        // session younger than the 2 s window
        assertNull(GaugeMath.accelMs2(listOf(rec(0.0, 0), rec(1.0, 36))))
        // pause / replay seek inside the window (span > 10 s)
        assertNull(GaugeMath.accelMs2(listOf(rec(0.0, 0), rec(1.0, 18), rec(30.0, 72))))
        // single sample
        assertNull(GaugeMath.accelMs2(listOf(rec(0.0, 50))))
    }
}
