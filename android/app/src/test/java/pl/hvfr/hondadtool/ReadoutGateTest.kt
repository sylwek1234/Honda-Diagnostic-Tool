package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Test
import pl.hvfr.hondadtool.session.TripStats
import pl.hvfr.hondadtool.ui.ReadoutGate

/** The average fuel readout refreshes at most once every 5 seconds. */
class ReadoutGateTest {

    private val moving = Triple("ride", null, true)
    private val stopped = Triple("ride", null, false)

    @Test
    fun `fuel readout is held for five seconds then updated`() {
        val gate = ReadoutGate<TripStats.FuelReadout>(5_000L)
        val a = TripStats.FuelReadout("5.4", "L/100")
        val b = TripStats.FuelReadout("5.6", "L/100")
        assertEquals(a, gate.update(0L, moving, a))
        // samples arrive every 150 ms but the shown readout stays put
        assertEquals(a, gate.update(1_000L, moving, b))
        assertEquals(a, gate.update(4_999L, moving, b))
        // 5 s after the last refresh the newer readout is shown
        assertEquals(b, gate.update(5_000L, moving, b))
        // and held again for another 5 s
        assertEquals(b, gate.update(9_999L, moving, TripStats.FuelReadout("6.0", "L/100")))
    }

    @Test
    fun `moving to standstill switch shows the new unit at once`() {
        val gate = ReadoutGate<TripStats.FuelReadout>(5_000L)
        val l100 = TripStats.FuelReadout("5.4", "L/100")
        val lh = TripStats.FuelReadout("0.8", "L/h")
        assertEquals(l100, gate.update(0L, moving, l100))
        assertEquals(l100, gate.update(100L, moving, TripStats.FuelReadout("5.5", "L/100")))
        // mode switch is part of the gate key → new readout immediately,
        // even within the 5 s window
        assertEquals(lh, gate.update(200L, stopped, lh))
        assertEquals(lh, gate.update(400L, stopped, TripStats.FuelReadout("0.9", "L/h")))
        assertEquals(l100, gate.update(500L, moving, l100))
    }

    @Test
    fun `zeroing the counter shows zero at once and a new session resets the gate`() {
        val gate = ReadoutGate<TripStats.FuelReadout>(5_000L)
        val held = TripStats.FuelReadout("5.4", "L/100")
        val zeroed = Triple("ride", 6.0, true)
        assertEquals(held, gate.update(0L, moving, held))
        // the reset changes the key → "0.0" appears immediately
        val zero = TripStats.FuelReadout("0.0", "L/100")
        assertEquals(zero, gate.update(100L, zeroed, zero))
        // a new ride shows its own first readout with no 5 s delay
        val fresh = TripStats.FuelReadout("7.1", "L/100")
        assertEquals(fresh, gate.update(200L, Triple("ride2", null, true), fresh))
    }
}
