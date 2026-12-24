package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.ui.SpeedSmoother

/** Cockpit speed smoothing: calm around integer jitter, still quick on real changes. */
class SpeedSmootherTest {

    @Test
    fun `first sample snaps to the raw speed`() {
        val s = SpeedSmoother()
        assertEquals(61, s.push(61, 0.0))
        assertEquals(61, s.shown)
    }

    @Test
    fun `alternating 61 62 jitter never flips the display`() {
        val s = SpeedSmoother()
        val seen = mutableSetOf<Int>()
        for (i in 0 until 100) {
            seen += s.push(if (i % 2 == 0) 61 else 62, i * 0.15)
        }
        assertEquals(setOf(61), seen)
    }

    @Test
    fun `jitter around 61 62 starting at 62 stays 62`() {
        val s = SpeedSmoother()
        val seen = mutableSetOf<Int>()
        for (i in 0 until 100) {
            seen += s.push(if (i % 2 == 0) 62 else 61, i * 0.15)
        }
        assertEquals(setOf(62), seen)
    }

    @Test
    fun `accelerating step is followed quickly`() {
        val s = SpeedSmoother()
        s.push(50, 0.0)
        var v = 50
        for (i in 1..4) v = s.push(70, i * 0.15)      // 0.6 s later
        assertTrue("after 0.6 s shown=$v", v in 64..68)
        for (i in 5..12) v = s.push(70, i * 0.15)     // 1.8 s later
        assertEquals(70, v)
    }

    @Test
    fun `braking from 100 to 0 settles within two seconds`() {
        val s = SpeedSmoother()
        s.push(100, 0.0)
        var v = 100
        var monotonic = true
        for (i in 1..12) {
            val n = s.push(0, i * 0.15)
            if (n > v) monotonic = false
            v = n
        }
        assertTrue("monotonic drop", monotonic)
        assertTrue("after 1.8 s shown=$v", v <= 2)
    }

    @Test
    fun `gap or backward timestamp snaps to raw`() {
        val s = SpeedSmoother()
        assertEquals(30, s.push(30, 0.0))
        assertEquals(80, s.push(80, 2.0))      // pause/seek gap > 1 s → snap
        assertEquals(10, s.push(10, 1.9))      // backwards → snap
    }

    @Test
    fun `duplicate timestamp does not move the value`() {
        val s = SpeedSmoother()
        assertEquals(40, s.push(40, 5.0))
        assertEquals(40, s.push(90, 5.0))      // dt = 0
        val next = s.push(90, 5.15)            // normal filter resumes
        assertTrue("moved toward 90: $next", next > 40)
    }

    @Test
    fun `reset forgets the history`() {
        val s = SpeedSmoother()
        s.push(50, 0.0)
        s.reset()
        assertEquals(80, s.push(80, 0.1))
    }

    @Test
    fun `raw zero snaps the gauge to zero at once`() {
        val s = SpeedSmoother()
        s.push(45, 0.0)
        s.push(45, 0.15)
        // stop (end of a replay / standstill): no EMA + hysteresis tail → 0 now
        assertEquals(0, s.push(0, 0.30))
        assertEquals(0, s.shown)
        assertEquals(0.0, s.smoothed!!, 0.0)
        // riding resumes and the filter climbs from 0 again
        val resume = s.push(50, 0.45)
        assertTrue("climbing from zero: $resume", resume in 10..35)
    }
}
