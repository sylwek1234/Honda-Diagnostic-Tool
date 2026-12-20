package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Test
import pl.hvfr.hondadtool.ui.fuelDisplay

/** Merged fuel readout: L/h when standing, L/100 km when moving (pure JVM). */
class FuelDisplayTest {
    // normalize the decimal separator — "%.1f" follows the default locale
    private fun norm(s: String) = s.replace(',', '.')

    @Test
    fun `standing shows flow in L per hour`() {
        assertEquals("1.4 L/h", norm(fuelDisplay(1.4, 0)))
        assertEquals("0.0 L/h", norm(fuelDisplay(0.0, 0)))
    }

    @Test
    fun `moving shows consumption in L per 100 km`() {
        assertEquals("7.0 L/100", norm(fuelDisplay(3.5, 50)))
        assertEquals("30.0 L/100", norm(fuelDisplay(15.0, 50)))
    }

    @Test
    fun `threshold is speed greater than zero`() {
        // 1 km/h still counts as moving (user rule: speed > 0)
        assertEquals("90.0 L/100", norm(fuelDisplay(0.9, 1)))
        assertEquals("0.9 L/h", norm(fuelDisplay(0.9, 0)))
    }
}
