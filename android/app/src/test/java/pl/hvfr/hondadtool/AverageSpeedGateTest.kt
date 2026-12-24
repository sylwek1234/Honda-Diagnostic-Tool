package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pl.hvfr.hondadtool.ui.AverageSpeedGate

/** Average speed on the dashboard refreshes at most every 3 seconds. */
class AverageSpeedGateTest {

    @Test
    fun `first average appears at once, later changes wait for three seconds`() {
        val gate = AverageSpeedGate(3_000L)
        assertEquals(42.5, gate.update(1_000L, "s1", 42.5)!!, 0.0)
        // samples arrive every 150 ms but the shown average stays put
        assertEquals(42.5, gate.update(1_150L, "s1", 43.0)!!, 0.0)
        assertEquals(42.5, gate.update(2_800L, "s1", 44.0)!!, 0.0)
        assertEquals(42.5, gate.update(3_999L, "s1", 44.0)!!, 0.0)
        // 3 s after the last refresh the newer average is shown
        assertEquals(44.0, gate.update(4_000L, "s1", 44.0)!!, 0.0)
        // and then held again for another 3 s
        assertEquals(44.0, gate.update(4_150L, "s1", 45.0)!!, 0.0)
        assertEquals(44.0, gate.update(6_999L, "s1", 45.0)!!, 0.0)
        assertEquals(45.0, gate.update(7_000L, "s1", 45.0)!!, 0.0)
    }

    @Test
    fun `null before the second sample does not delay the first real average`() {
        val gate = AverageSpeedGate()
        assertNull(gate.update(0L, "s1", null))
        assertEquals(30.0, gate.update(150L, "s1", 30.0)!!, 0.0)
        assertEquals(30.0, gate.update(1_000L, "s1", 31.0)!!, 0.0)
        assertEquals(31.0, gate.update(3_150L, "s1", 31.0)!!, 0.0)
        // a missing stats value never clears the last shown average
        assertEquals(31.0, gate.update(4_000L, "s1", null)!!, 0.0)
    }

    @Test
    fun `new ride or replay session resets the gate immediately`() {
        val gate = AverageSpeedGate(3_000L)
        assertEquals(20.0, gate.update(0L, "ride-1", 20.0)!!, 0.0)
        assertEquals(20.0, gate.update(500L, "ride-1", 80.0)!!, 0.0)
        // new session key → shows its own value with no 3 s delay
        assertEquals(80.0, gate.update(600L, "ride-2", 80.0)!!, 0.0)
        assertEquals(80.0, gate.update(1_000L, "ride-2", 81.0)!!, 0.0)
        assertEquals(81.0, gate.update(3_600L, "ride-2", 81.0)!!, 0.0)
    }

    @Test
    fun `clock jumping backwards refreshes instead of freezing`() {
        val gate = AverageSpeedGate(3_000L)
        assertEquals(10.0, gate.update(10_000L, "s", 10.0)!!, 0.0)
        assertEquals(12.0, gate.update(2_000L, "s", 12.0)!!, 0.0)
        assertEquals(12.0, gate.update(2_500L, "s", 13.0)!!, 0.0)
    }
}
