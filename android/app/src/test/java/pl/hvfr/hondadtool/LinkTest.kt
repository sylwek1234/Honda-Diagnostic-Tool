package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.core.Frames
import pl.hvfr.hondadtool.core.KLineLink
import pl.hvfr.hondadtool.core.MaxRetriesError
import pl.hvfr.hondadtool.transport.Transport

/**
 * Scripted byte transport with an internal RX buffer - models the FIXED
 * UsbSerialTransport semantics: the TX echo and the ECU response can arrive
 * coalesced in one USB packet; read(n) returns exactly n bytes and keeps the
 * rest for the next call (nothing is ever discarded). clearRx() discards
 * everything buffered, exactly like the real purge before every TX.
 */
private class ScriptedTransport : Transport {
    private val buffer = java.io.ByteArrayOutputStream()
    val writes = mutableListOf<ByteArray>()

    /** ECU responses delivered right after the echo of the next TX. */
    val responses = ArrayDeque<ByteArray>()

    override val isOpen get() = true
    override fun open() {}
    override fun close() {}

    override fun write(data: ByteArray) {
        writes.add(data)
        buffer.write(data) // KKL adapters loop TX back to RX (echo)
        // the ECU answers immediately after our transmission
        while (responses.isNotEmpty()) buffer.write(responses.removeFirst())
    }

    /** Simulate stale bytes left in the RX buffer before the exchange. */
    fun injectStale(bytes: ByteArray) {
        buffer.write(bytes)
    }

    override fun read(n: Int, timeoutMs: Int): ByteArray {
        val all = buffer.toByteArray()
        buffer.reset()
        val take = minOf(n, all.size)
        buffer.write(all.copyOfRange(take, all.size)) // stash the excess
        return all.copyOf(take)
    }

    override fun clearRx() {
        buffer.reset()
    }
}

class LinkTest {
    private fun hex(s: String): ByteArray =
        s.split(" ").map { ((Character.digit(it[0], 16) shl 4) + Character.digit(it[1], 16)).toByte() }.toByteArray()

    @Test
    fun `echo and response coalesced in one packet are framed correctly`() {
        val t = ScriptedTransport()
        val link = KLineLink(t, echo = true)
        // the wake exchange: TX FE 04 72 8C, ECU answers 0E 04 72 7C
        t.responses.add(hex("0E 04 72 7C"))
        val wake = link.sendRequest(byteArrayOf(Frames.WAKE_TYPE.toByte()), byteArrayOf(Frames.TYPE_DIAG.toByte()), retriesOverride = 0)
        assertEquals("FE 04 72 8C", Frames.hexdump(t.writes[0]))
        // rdata = frame minus type/len/checksum = [0x72]
        assertEquals("72", Frames.hexdump(wake.rdata))
    }

    @Test
    fun `diagnostic exchange with everything buffered in one chunk works`() {
        val t = ScriptedTransport()
        val link = KLineLink(t, echo = true)
        // ENTER_DIAG: TX 72 05 00 F0 99, response 02 04 00 FA
        t.responses.add(hex("02 04 00 FA"))
        val res = link.sendRequest(
            byteArrayOf(Frames.TYPE_DIAG.toByte()),
            byteArrayOf(Frames.CMD_ENTER_DIAG.toByte(), Frames.DIAG_MODE_NORMAL.toByte()),
            retriesOverride = 0,
        )
        assertEquals("72 05 00 F0 99", Frames.hexdump(t.writes[0]))
        assertTrue(res.rdata.isNotEmpty())
    }

    @Test
    fun `live table read returns 17-byte payload without request echo`() {
        val t = ScriptedTransport()
        val link = KLineLink(t, echo = true)
        // real frame captured from the VFR800F (log 12:41:12.642): table 0x10 live data
        t.responses.add(hex("02 16 71 10 00 00 18 00 C3 2E CA 2B 91 63 FF FF 7E 00 00 00 80 79"))
        val res = link.sendRequest(
            byteArrayOf(Frames.TYPE_DIAG.toByte()),
            byteArrayOf(Frames.CMD_READ_TABLE.toByte(), 0x10),
            retriesOverride = 0,
        )
        val payload = res.payloadFor(byteArrayOf(Frames.CMD_READ_TABLE.toByte(), 0x10))
        // LIVE_PAYLOAD_SIZES[0x10] = 17
        assertEquals(17, payload.size)
        // sanity: decode gives real-world values (rpm 0, ECT 6 C, IAT 3 C, 12.6 V)
        val decoded = pl.hvfr.hondadtool.core.Decode.decodeLive(0x10, payload)
        assertEquals(0.0, decoded["rpm"]!!, 0.001)
        assertEquals(6.0, decoded["ect_c"]!!, 0.001)
        assertEquals(3.0, decoded["iat_c"]!!, 0.001)
        assertEquals(12.6, decoded["battery_v"]!!, 0.001)
    }

    @Test
    fun `stale bytes are purged before every send`() {
        val t = ScriptedTransport()
        val link = KLineLink(t, echo = true)
        // garbage a late previous response would leave in the RX buffer
        t.injectStale(hex("AA BB CC"))
        t.responses.add(hex("02 04 00 FA"))
        val res = link.sendRequest(
            byteArrayOf(Frames.TYPE_DIAG.toByte()),
            byteArrayOf(Frames.CMD_ENTER_DIAG.toByte(), Frames.DIAG_MODE_NORMAL.toByte()),
            retriesOverride = 0,
        )
        // without the clearRx() purge this request would misframe and fail
        assertTrue(res.rdata.isNotEmpty())
    }

    @Test
    fun `max retries error carries the last reason`() {
        val t = ScriptedTransport()
        val link = KLineLink(t, echo = true, retries = 1)
        // no responses queued -> header read times out on every attempt
        try {
            link.sendRequest(byteArrayOf(Frames.WAKE_TYPE.toByte()), byteArrayOf(Frames.TYPE_DIAG.toByte()))
            throw AssertionError("expected MaxRetriesError")
        } catch (e: MaxRetriesError) {
            assertTrue(e.message!!.contains("brak odpowiedzi"))
        }
    }
}
