package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.transport.BtSppTransport

/** Bluetooth SPP bridge: wake sequence and service UUID. */
class BtSppTransportTest {
    @Test
    fun `wake zeros are 80 zero bytes at the line baudrate`() {
        val z = BtSppTransport.wakeZeros()
        assertEquals(80, z.size)
        assertTrue(z.all { it.toInt() == 0 })
        // 80 bytes x 10 bits at 10400 baud ≈ 77 ms of K-Line low
        val msLow = 80 * 10 * 1000.0 / 10400
        assertTrue(msLow in 70.0..85.0)
    }

    @Test
    fun `spp uuid is the standard serial port profile`() {
        assertEquals("00001101-0000-1000-8000-00805f9b34fb", BtSppTransport.SPP_UUID.toString())
    }
}
