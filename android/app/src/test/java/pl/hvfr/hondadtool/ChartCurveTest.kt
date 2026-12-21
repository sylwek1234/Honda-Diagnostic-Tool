package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.session.ChartCurve
import pl.hvfr.hondadtool.session.RideCurves
import pl.hvfr.hondadtool.session.SampleRecord

/** Time-curve data for the ride summary charts (pure JVM). */
class ChartCurveTest {
    private fun rec(ts: Double, rpm: Int, speed: Int, tps: Double, fuel: Double) = SampleRecord(
        ts = ts, rpm = rpm, ect = 80.0, tps = tps, map = 400, bat = 13.8,
        speed = speed, inj = 2.5, ign = 20.0, iat = 25.0, fuel = fuel,
    )

    @Test
    fun `decimate keeps short series and marks null gaps`() {
        val pts = ChartCurve.decimate(listOf(1.0, 2.0, null, 4.0, Double.NaN, 6.0))
        assertEquals(4, pts.size)
        assertEquals(listOf(0, 1, 3, 5), pts.map { it.index })
        assertEquals(listOf(1.0, 2.0, 4.0, 6.0), pts.map { it.value })
        assertEquals(listOf(false, false, true, true), pts.map { it.breakBefore })
    }

    @Test
    fun `decimate downsamples long series but preserves peaks and budget`() {
        val values = ArrayList<Double?>(2000)
        for (i in 0 until 2000) values.add(50.0 + (i % 50) * 0.5)
        values[777] = -5.0
        values[1234] = 999.0
        val pts = ChartCurve.decimate(values, maxPoints = 100)
        assertTrue(pts.size in 2..100)
        assertTrue(pts.any { it.value == 999.0 && it.index == 1234 })
        assertTrue(pts.any { it.value == -5.0 && it.index == 777 })
        assertEquals(pts.map { it.index }.sorted(), pts.map { it.index })
        assertEquals(pts.map { it.index }.distinct().size, pts.size)
    }

    @Test
    fun `decimate turns a null block into a single break on the next valid point`() {
        val values = ArrayList<Double?>(1000)
        for (i in 0 until 1000) values.add(if (i in 400..450) null else 10.0)
        val pts = ChartCurve.decimate(values, maxPoints = 100)
        val breaks = pts.filter { it.breakBefore }
        assertEquals(1, breaks.size)
        assertTrue(breaks[0].index > 450)
        assertTrue(pts.filter { it.index < 400 }.none { it.breakBefore })
    }

    @Test
    fun `decimate handles empty all-null and single valid sample`() {
        assertTrue(ChartCurve.decimate(emptyList()).isEmpty())
        assertTrue(ChartCurve.decimate(listOf(null, Double.NaN, null)).isEmpty())
        val one = ChartCurve.decimate(listOf(null, null, 7.0, null))
        assertEquals(1, one.size)
        assertEquals(2, one[0].index)
        assertEquals(7.0, one[0].value, 0.0)
        assertTrue(!one[0].breakBefore)
    }

    @Test
    fun `ride curves build per-metric series with stop gaps and acceleration`() {
        val samples = listOf(
            rec(0.0, 1000, 0, 50.0, 1.0),
            rec(1.0, 2000, 36, 150.0, 2.0),
            rec(2.0, 3000, 72, -5.0, 4.0),
        )
        assertEquals(listOf(0.0, 36.0, 72.0), RideCurves.speed(samples))
        assertEquals(listOf(1000.0, 2000.0, 3000.0), RideCurves.rpm(samples))
        assertEquals(listOf(50.0, 100.0, 0.0), RideCurves.tps(samples))

        val l100 = RideCurves.fuel(samples, useL100 = true)
        assertNull(l100[0]) // stopped -> gap
        assertEquals(2.0 * 100.0 / 36.0, l100[1]!!, 1e-9)
        assertEquals(4.0 * 100.0 / 72.0, l100[2]!!, 1e-9)
        assertEquals(listOf(1.0, 2.0, 4.0), RideCurves.fuel(samples, useL100 = false))

        val accel = RideCurves.accel(samples)
        assertNull(accel[0])
        assertEquals(10.0, accel[1]!!, 1e-9)
        assertEquals(10.0, accel[2]!!, 1e-9)

        val badDt = listOf(rec(5.0, 1000, 0, 10.0, 1.0), rec(5.0, 1000, 10, 10.0, 1.0))
        assertNull(RideCurves.accel(badDt)[1])
    }
}
