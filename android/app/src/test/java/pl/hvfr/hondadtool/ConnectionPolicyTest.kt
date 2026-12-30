package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.core.HondaEcu
import pl.hvfr.hondadtool.core.KLineLink
import pl.hvfr.hondadtool.core.MaxRetriesError
import pl.hvfr.hondadtool.transport.Transport
import pl.hvfr.hondadtool.ui.AUTO_CONNECT_RETRY_MS
import pl.hvfr.hondadtool.ui.LinkIndicator
import pl.hvfr.hondadtool.ui.autoConnectDue
import pl.hvfr.hondadtool.ui.linkIndicator

/** Echo-only adapter: TX is looped back, the ECU never answers. */
private class EchoOnlyTransport : Transport {
    val writes = mutableListOf<ByteArray>()
    private var echo = ByteArray(0)

    override val isOpen get() = true
    override fun open() {}
    override fun close() {}
    override fun write(data: ByteArray) {
        writes.add(data)
        echo = data.copyOf()
    }
    override fun read(n: Int, timeoutMs: Int): ByteArray {
        val take = minOf(n, echo.size)
        val out = echo.copyOf(take)
        echo = echo.copyOfRange(take, echo.size)
        return out
    }
    override fun clearRx() { echo = ByteArray(0) }
}

/** Top-bar link state and autoconnect supervisor rules (pure JVM). */
class ConnectionPolicyTest {
    @Test
    fun `top bar turns red as soon as ECU stops answering during grace`() {
        assertEquals(LinkIndicator.LINKED, linkIndicator(connected = true, linkUp = true, sim = false))
        // grace keeps the session alive, but there is no live ECU link -> red
        assertEquals(LinkIndicator.NO_LINK, linkIndicator(connected = true, linkUp = false, sim = false))
        assertEquals(LinkIndicator.NO_LINK, linkIndicator(connected = false, linkUp = true, sim = false))
    }

    @Test
    fun `simulator indicator only while its link is up`() {
        assertEquals(LinkIndicator.SIMULATOR, linkIndicator(connected = true, linkUp = true, sim = true))
        assertEquals(LinkIndicator.NO_LINK, linkIndicator(connected = true, linkUp = false, sim = true))
        assertEquals(LinkIndicator.NO_LINK, linkIndicator(connected = false, linkUp = true, sim = true))
        // Bluetooth transport: blue while the ECU is silent, green when it answers
        assertEquals(LinkIndicator.BLUETOOTH, linkIndicator(connected = true, linkUp = false, sim = false, bt = true))
        assertEquals(LinkIndicator.LINKED, linkIndicator(connected = true, linkUp = true, sim = false, bt = true))
        assertEquals(LinkIndicator.NO_LINK, linkIndicator(connected = false, linkUp = false, sim = false, bt = true))
    }

    @Test
    fun `supervisor retries repeatedly once the link is lost`() {
        // after the grace auto-disconnect: connected=false, auto-connect stays armed
        assertTrue(autoConnectDue(true, true, false, false, 20_000, 10_000))
        assertFalse(autoConnectDue(true, true, false, false, 19_999, 10_000))
        // a running session or a busy operation blocks the next attempt
        assertFalse(autoConnectDue(true, true, true, false, 99_000, 10_000))
        assertFalse(autoConnectDue(true, true, false, true, 99_000, 10_000))
        // the interval is the documented ~10 s
        assertEquals(10_000L, AUTO_CONNECT_RETRY_MS)
    }

    @Test
    fun `manual disconnect and disabled autoconnect stop retries`() {
        assertFalse(autoConnectDue(true, false, false, false, 99_000, 0))
        assertFalse(autoConnectDue(false, true, false, false, 99_000, 0))
        // first attempt is immediate after arming (lastAttempt=0, real epoch clock)
        assertTrue(autoConnectDue(true, true, false, false, 1_700_000_000_000L, 0))
    }

    @Test
    fun `live read fails fast with one retry even when the link default is 10`() {
        val t = EchoOnlyTransport()
        val link = KLineLink(t, echo = true) // defaults: retries = 10
        val ecu = HondaEcu(link)
        ecu.initialized = true
        ecu.lastActivityMs = System.nanoTime() / 1_000_000L
        ecu.liveTable = 0x11
        try {
            ecu.readLive()
            throw AssertionError("expected MaxRetriesError")
        } catch (_: MaxRetriesError) {
        }
        assertEquals(2, t.writes.size)   // retriesOverride=1 -> two attempts only
    }
}
