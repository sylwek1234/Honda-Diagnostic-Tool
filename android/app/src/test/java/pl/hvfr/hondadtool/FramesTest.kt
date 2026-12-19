package pl.hvfr.hondadtool

import org.junit.Test
import pl.hvfr.hondadtool.core.Frames
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FramesTest {
    @Test
    fun `wake frame matches Honda spec FE 04 72 8C`() {
        val f = Frames.buildRequest(byteArrayOf(Frames.WAKE_TYPE.toByte()), byteArrayOf(Frames.TYPE_DIAG.toByte()))
        assertEquals("FE 04 72 8C", Frames.hexdump(f))
    }

    @Test
    fun `wake answer validates 0E 04 72 7C`() {
        assertTrue(Frames.validateFrame(hex("0E 04 72 7C")))
    }

    @Test
    fun `enter diag frame matches 72 05 00 F0 99`() {
        val f = Frames.buildRequest(
            byteArrayOf(Frames.TYPE_DIAG.toByte()),
            byteArrayOf(Frames.CMD_ENTER_DIAG.toByte(), Frames.DIAG_MODE_NORMAL.toByte()),
        )
        assertEquals("72 05 00 F0 99", Frames.hexdump(f))
    }

    @Test
    fun `diag answer validates 02 04 00 FA`() {
        assertTrue(Frames.validateFrame(hex("02 04 00 FA")))
    }

    @Test
    fun `response type per byte amp 0x0F`() {
        assertEquals("02", Frames.hexdump(Frames.responseTypeFor(byteArrayOf(0x72.toByte()))))
        assertEquals("0E", Frames.hexdump(Frames.responseTypeFor(byteArrayOf(0xFE.toByte()))))
    }

    @Test
    fun `checksum carry extremes`() {
        assertEquals(0xFF, Frames.checksumCarry(byteArrayOf(0x01)))
        // carry appears from sum >= 257 (formula validated on real ECU flash writes)
        assertEquals(0xFE, Frames.checksumCarry(byteArrayOf(0x02, 0xFF.toByte())))
    }

    @Test
    fun `full session over sim - init, live, empty dtc`() {
        val t = pl.hvfr.hondadtool.sim.SimTransport()
        t.open()
        val ecu = pl.hvfr.hondadtool.core.HondaEcu(pl.hvfr.hondadtool.core.KLineLink(t))
        kotlin.test.assertTrue(ecu.wakeAndInit())
        assertEquals(0x11, ecu.detectLiveTable())  // sim answers the richest table first
        val live = ecu.readLive()
        val rpm = live["rpm"] ?: 0.0
        kotlin.test.assertTrue(rpm in 1000.0..9000.0, "rpm=$rpm")
        kotlin.test.assertEquals(82.0, live["ect_c"])
        kotlin.test.assertTrue(emptyList<Int>() == ecu.readDtcs())
    }

    @Test
    fun `wake works on both pulse methods including zero-byte pulse`() {
        val t = pl.hvfr.hondadtool.sim.SimTransport()
        t.open()
        val link = pl.hvfr.hondadtool.core.KLineLink(t)
        val ecu = pl.hvfr.hondadtool.core.HondaEcu(link)
        // default wakeAndInit alternates break / zero-byte pulse; both must work
        kotlin.test.assertTrue(ecu.wakeAndInit(attempts = 4))
        // explicit zero-byte pulse path: write zeros, clear echo, wake frame
        t.zeroPulse()
        t.clearRx()
        val wake = link.sendRequest(
            byteArrayOf(pl.hvfr.hondadtool.core.Frames.WAKE_TYPE.toByte()),
            byteArrayOf(pl.hvfr.hondadtool.core.Frames.TYPE_DIAG.toByte()),
            retriesOverride = 0,
        )
        kotlin.test.assertTrue(pl.hvfr.hondadtool.core.Frames.validateFrame(wake.raw))
    }

    @Test
    fun `clear dtc over sim is acknowledged and codes stay empty`() {
        val t = pl.hvfr.hondadtool.sim.SimTransport()
        t.open()
        val ecu = pl.hvfr.hondadtool.core.HondaEcu(pl.hvfr.hondadtool.core.KLineLink(t))
        kotlin.test.assertTrue(ecu.wakeAndInit())
        ecu.clearDtcs() // must not throw
        kotlin.test.assertTrue(emptyList<Int>() == ecu.readDtcs())
    }

    private fun hex(s: String): ByteArray =
        s.split(" ").map { ((Character.digit(it[0], 16) shl 4) + Character.digit(it[1], 16)).toByte() }.toByteArray()
}
