package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.session.ChartAxis

/** Value axis for the summary median charts (pure JVM). */
class ChartAxisTest {
    @Test
    fun `speed axis rounds up to nice 50 km per h ticks`() {
        val a = ChartAxis.nice(0.0, 187.0)
        assertEquals(0.0, a.min, 1e-9)
        assertEquals(200.0, a.max, 1e-9)
        assertEquals(50.0, a.step, 1e-9)
        assertEquals(listOf(0.0, 50.0, 100.0, 150.0, 200.0), a.ticks)
        assertEquals(0, a.decimals)
        assertEquals("100", ChartAxis.formatTick(100.0, a.decimals))
    }

    @Test
    fun `full scale TPS gets 0 to 100 axis with 20 percent ticks`() {
        val a = ChartAxis.nice(0.0, 100.0)
        assertEquals(0.0, a.min, 1e-9)
        assertEquals(100.0, a.max, 1e-9)
        assertEquals(20.0, a.step, 1e-9)
        assertEquals(6, a.ticks.size)
        assertEquals(100.0, a.ticks.last(), 1e-9)
    }

    @Test
    fun `negative acceleration axis spans below zero and keeps every tick inside range`() {
        val a = ChartAxis.nice(-13.888, 7.993)
        assertEquals(-15.0, a.min, 1e-9)
        assertEquals(10.0, a.max, 1e-9)
        assertEquals(5.0, a.step, 1e-9)
        assertEquals(listOf(-15.0, -10.0, -5.0, 0.0, 5.0, 10.0), a.ticks)
        assertTrue(a.min <= -13.888 && a.max >= 7.993)
    }

    @Test
    fun `fractional step picks decimal places for tick labels`() {
        val half = ChartAxis.nice(0.0, 5.0, targetTicks = 5)
        assertEquals(1.0, half.step, 1e-9)
        assertEquals(0, half.decimals)

        val quarter = ChartAxis.nice(0.0, 1.25, targetTicks = 5)
        assertEquals(0.25, quarter.step, 1e-9)
        assertEquals(2, quarter.decimals)
        assertEquals("%.2f".format(0.25), ChartAxis.formatTick(0.25, quarter.decimals))

        val twoHalf = ChartAxis.nice(0.0, 12.5, targetTicks = 5)
        assertEquals(2.5, twoHalf.step, 1e-9)
        assertEquals(1, twoHalf.decimals)
        assertEquals("%.1f".format(2.5), ChartAxis.formatTick(2.5, twoHalf.decimals))
    }

    @Test
    fun `time ticks pick readable steps for a ride duration`() {
        assertEquals(listOf(0.0, 300.0, 600.0, 900.0), ChartAxis.timeTicks(900.0))
        assertEquals(listOf(0.0, 5.0, 10.0), ChartAxis.timeTicks(10.0))
        assertEquals(listOf(0.0, 30.0, 60.0), ChartAxis.timeTicks(65.0))
        assertEquals(listOf(0.0), ChartAxis.timeTicks(0.0))
        assertEquals(listOf(0.0), ChartAxis.timeTicks(Double.NaN))
    }

    @Test
    fun `time ticks stay within a small number of labels on long rides`() {
        val hour = ChartAxis.timeTicks(3600.0)
        assertEquals(listOf(0.0, 900.0, 1800.0, 2700.0, 3600.0), hour)
        val twoHours = ChartAxis.timeTicks(7200.0)
        assertEquals(listOf(0.0, 1800.0, 3600.0, 5400.0, 7200.0), twoHours)
        assertTrue(ChartAxis.timeTicks(50000.0).size <= 64)
    }

    @Test
    fun `flat and invalid ranges expand to a readable axis`() {
        val flat = ChartAxis.nice(42.0, 42.0)
        assertTrue(flat.min < 42.0)
        assertTrue(flat.max > 42.0)
        assertTrue(flat.ticks.first() <= flat.min + 1e-9)
        assertTrue(flat.ticks.last() >= flat.max - 1e-9)

        val zero = ChartAxis.nice(0.0, 0.0)
        assertEquals(-1.0, zero.min, 1e-9)
        assertEquals(1.0, zero.max, 1e-9)
        assertEquals(0.5, zero.step, 1e-9)
        assertEquals(1, zero.decimals)
        assertEquals(listOf(-1.0, -0.5, 0.0, 0.5, 1.0), zero.ticks)

        val nan = ChartAxis.nice(Double.NaN, Double.POSITIVE_INFINITY)
        assertTrue(nan.min.isFinite() && nan.max.isFinite() && nan.max > nan.min)
        val swapped = ChartAxis.nice(10.0, -10.0)
        assertTrue(swapped.min <= -10.0 && swapped.max >= 10.0)
    }
}
