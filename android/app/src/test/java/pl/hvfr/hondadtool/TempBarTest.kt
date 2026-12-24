package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Test
import pl.hvfr.hondadtool.ui.GaugeColors
import pl.hvfr.hondadtool.ui.TempBar

/** Vertical coolant-temperature bar: 11 segments, 10 °C each, up to 110 °C. */
class TempBarTest {

    @Test
    fun `eleven segments of ten degrees reach 110 C`() {
        assertEquals(11, TempBar.SEGMENTS)
        assertEquals(110.0, TempBar.MAX_C, 0.0)
        assertEquals(10.0, TempBar.STEP_C, 0.0)
        assertEquals(10.0, TempBar.segmentTempC(0), 0.0)
        assertEquals(110.0, TempBar.segmentTempC(10), 0.0)
    }

    @Test
    fun `segments fill from the bottom as the temperature rises`() {
        assertEquals(0, TempBar.litCount(null))
        assertEquals(0, TempBar.litCount(Double.NaN))
        assertEquals(0, TempBar.litCount(-20.0))
        assertEquals(0, TempBar.litCount(0.0))
        assertEquals(0, TempBar.litCount(9.9))
        assertEquals(1, TempBar.litCount(10.0))
        assertEquals(1, TempBar.litCount(19.9))
        assertEquals(2, TempBar.litCount(20.0))
        assertEquals(8, TempBar.litCount(82.0))   // 80 °C reached, 90 °C not yet
        assertEquals(10, TempBar.litCount(100.0)) // red at 100 °C
        assertEquals(11, TempBar.litCount(110.0))
    }

    @Test
    fun `temperature above 110 C clamps to all eleven segments`() {
        assertEquals(11, TempBar.litCount(110.1))
        assertEquals(11, TempBar.litCount(150.0))
    }

    @Test
    fun `segment colours follow the smooth scale blue to red`() {
        assertEquals(GaugeColors.ARGB_BLUE, TempBar.segmentArgb(0))   // 10 °C cold
        assertEquals(GaugeColors.ARGB_YELLOW, TempBar.segmentArgb(6)) // 70 °C
        assertEquals(GaugeColors.ARGB_RED, TempBar.segmentArgb(9))    // 100 °C red
        assertEquals(GaugeColors.ARGB_RED, TempBar.segmentArgb(10))   // 110 °C red
    }
}
