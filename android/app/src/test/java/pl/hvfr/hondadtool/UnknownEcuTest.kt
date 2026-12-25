package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.core.Frames
import pl.hvfr.hondadtool.core.HondaEcu
import pl.hvfr.hondadtool.core.KLineLink
import pl.hvfr.hondadtool.core.MaxRetriesError
import pl.hvfr.hondadtool.core.TableScan
import pl.hvfr.hondadtool.sim.SimTransport
import pl.hvfr.hondadtool.transport.Transport

/**
 * Virtual VFR1200X-like ECU: answers wake/init, but none of the VFR800F live
 * tables (0x10/0x11/0x13/0x17 return empty payloads); it owns the
 * VFR1200-family tables 0x00/0x16/0x21/0xD0/0xD1 instead.
 */
private class UnknownEcuTransport : Transport {
    private var openState = false
    private var echo = ByteArray(0)
    private var reply = ByteArray(0)

    override val isOpen get() = openState
    override fun open() { openState = true }
    override fun close() { openState = false }
    override fun clearRx() {
        echo = ByteArray(0)
        reply = ByteArray(0)
    }
    override fun wakePulse() {}
    override fun write(data: ByteArray) {
        echo = data.copyOf()
        reply = respond(data)
    }
    override fun read(n: Int, timeoutMs: Int): ByteArray {
        if (echo.isNotEmpty()) {
            val out = echo.copyOfRange(0, minOf(n, echo.size))
            echo = echo.copyOfRange(out.size, echo.size)
            return out
        }
        if (reply.isNotEmpty()) {
            val out = reply.copyOfRange(0, minOf(n, reply.size))
            reply = reply.copyOfRange(out.size, reply.size)
            return out
        }
        return ByteArray(0)
    }

    private fun respond(frame: ByteArray): ByteArray {
        if (frame.size < 4 || !Frames.validateFrame(frame)) return ByteArray(0)
        val type = frame[0].toInt() and 0xFF
        if ((frame[1].toInt() and 0xFF) != frame.size) return ByteArray(0)
        val data = frame.copyOfRange(2, frame.size - 1)
        return when {
            type == Frames.WAKE_TYPE && data.contentEquals(byteArrayOf(Frames.TYPE_DIAG.toByte())) ->
                makeResponse(0x0E, byteArrayOf(Frames.TYPE_DIAG.toByte()))
            type == Frames.TYPE_DIAG && data.isNotEmpty() && data[0].toInt() == Frames.CMD_ENTER_DIAG ->
                makeResponse(0x02, byteArrayOf(data[0]))
            type == Frames.TYPE_DIAG && data.size >= 2 && data[0].toInt() == Frames.CMD_READ_TABLE ->
                replyTable(data[1].toInt() and 0xFF)
            else -> ByteArray(0)
        }
    }

    private fun replyTable(tid: Int): ByteArray {
        val payload: ByteArray = when (tid) {
            0x00 -> byteArrayOf(0x01, 0x01, 0x19, 0x01, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00)
            0x16 -> ByteArray(26) { (0x10 + it).toByte() }
            0x21 -> ByteArray(6) { (0x20 + it).toByte() }
            0xD0 -> ByteArray(20) { (0x30 + it).toByte() }
            0xD1 -> byteArrayOf(0x00, 0x00, 0x07, 0x00, 0x01, 0x00)
            else -> ByteArray(0) // includes VFR800F live tables 0x10/0x11/0x13/0x17
        }
        return makeResponse(0x02, byteArrayOf(Frames.CMD_READ_TABLE.toByte(), tid.toByte()) + payload)
    }

    private fun makeResponse(respType: Int, data: ByteArray): ByteArray {
        val body = byteArrayOf(respType.toByte(), (3 + data.size).toByte()) + data
        return body + byteArrayOf(Frames.checksumHonda(body).toByte())
    }
}

/** Unknown-ECU fallback: diagnostic session without a known live table (VFR1200X). */
class UnknownEcuTest {

    @Test
    fun `unknown ECU keeps diagnostic session with no live table`() {
        val ecu = HondaEcu(KLineLink(UnknownEcuTransport(), echo = true))
        assertTrue(ecu.wakeAndInit())
        assertNull(ecu.detectLiveTableOrNull())
        assertNull(ecu.liveTable)
        assertEquals(10, ecu.ecmId().size)
        assertEquals(26, ecu.readTable(0x16).size)
        assertEquals(6, ecu.readTable(0x21).size)
        assertEquals(20, ecu.readTable(0xD0).size)
        assertEquals(6, ecu.readTable(0xD1).size)
        // the strict detector still throws for the normal live path
        val strict = HondaEcu(KLineLink(UnknownEcuTransport(), echo = true))
        assertTrue(strict.wakeAndInit())
        var threw = false
        try {
            strict.detectLiveTable()
        } catch (_: MaxRetriesError) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun `unknown ECU full table scan finds only VFR1200 family tables`() {
        val ecu = HondaEcu(KLineLink(UnknownEcuTransport(), echo = true))
        assertTrue(ecu.wakeAndInit())
        assertNull(ecu.detectLiveTableOrNull())
        val results = LinkedHashMap<Int, String>()
        for (tid in TableScan.FIRST_TID..TableScan.LAST_TID) {
            val payload = runCatching { ecu.readTable(tid) }.getOrElse { ByteArray(0) }
            results[tid] = TableScan.hex(payload)
        }
        assertEquals(5, TableScan.responding(results))
        assertEquals("01 01 19 01 01 00 00 00 00 00", results[0x00])
        assertTrue(results[0x16]!!.startsWith("10 11 12"))
        assertEquals("", results[0x10])
        assertEquals("", results[0x11])
        val txt = TableScan.txt(results)
        assertTrue(txt.contains("0x16 <-- : 10 11 12"))
        assertTrue(txt.contains("0x10: (empty)"))
        assertTrue(txt.contains("0x17: (empty)"))
    }

    @Test
    fun `known simulator still detects its live table through nullable detector`() {
        val t = SimTransport()
        t.open()
        val ecu = HondaEcu(KLineLink(t))
        assertTrue(ecu.wakeAndInit())
        assertEquals(0x11, ecu.detectLiveTableOrNull())
        assertEquals(0x11, ecu.liveTable)
    }
}
