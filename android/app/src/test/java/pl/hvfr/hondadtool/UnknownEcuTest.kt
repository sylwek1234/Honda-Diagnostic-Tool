package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.core.EcuProfiles
import pl.hvfr.hondadtool.core.Frames
import pl.hvfr.hondadtool.core.HondaEcu
import pl.hvfr.hondadtool.core.KLineLink
import pl.hvfr.hondadtool.core.MaxRetriesError
import pl.hvfr.hondadtool.core.TableScan
import pl.hvfr.hondadtool.sim.SimTransport
import pl.hvfr.hondadtool.transport.Transport

/**
 * Virtual VFR1200X Crosstourer ECU (38770-MGH-N12), built from the REAL table
 * scan uploaded 2026-12-26 07:27 (0.9.161, label "1200X 2016 DCT"):
 * 0x00 ECM ID 10 B, live tables 0x16/0x66 (26 B), O2 0x21/0x71 (6 B),
 * 0xD0 (20 B), 0xD1 gear (6 B). None of the VFR800F live tables
 * (0x10/0x11/0x13/0x17) exists.
 *
 * [withoutLiveTables] = true emulates an ECU where even 0x16/0x66 are absent
 * (pure diagnostic mode, like the first VFR1200X logs from 0.9.153).
 */
private class UnknownEcuTransport(private val withoutLiveTables: Boolean = false) : Transport {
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

    /** Live table 0x16 as scanned on the real 38770-MGH-N12 (engine OFF). */
    private fun live16(): ByteArray = hex(
        "00 00 18 0B 00 00 22 4F 04 04 06 B0 36 B5 34 93 64 FF FF 74 00 00 00 80 24 6B",
    )

    private fun replyTable(tid: Int): ByteArray {
        if (withoutLiveTables && (tid == 0x16 || tid == 0x66)) {
            return makeResponse(0x02, byteArrayOf(Frames.CMD_READ_TABLE.toByte(), tid.toByte()))
        }
        val payload: ByteArray = when (tid) {
            0x00 -> hex("08 01 7D 01 01 01 00 00 00 00")
            0x16, 0x66 -> live16()
            0x21, 0x71 -> hex("FF 80 00 FF 80 00")
            0xD0 -> ByteArray(20) { (0x30 + it).toByte() }
            0xD1 -> hex("01 00 00 00 00 00")
            else -> ByteArray(0) // includes VFR800F live tables 0x10/0x11/0x13/0x17
        }
        return makeResponse(0x02, byteArrayOf(Frames.CMD_READ_TABLE.toByte(), tid.toByte()) + payload)
    }

    private fun makeResponse(respType: Int, data: ByteArray): ByteArray {
        val body = byteArrayOf(respType.toByte(), (3 + data.size).toByte()) + data
        return body + byteArrayOf(Frames.checksumHonda(body).toByte())
    }

    private fun hex(s: String): ByteArray =
        s.split(" ").map { it.toInt(16).toByte() }.toByteArray()
}

/** 38770-MGH (VFR1200X Crosstourer) support: live table 0x16, scanner, diagnostic fallback. */
class UnknownEcuTest {

    @Test
    fun `VFR1200X ECU detects live table 0x16 and decodes rpm and tps`() {
        val ecu = HondaEcu(KLineLink(UnknownEcuTransport(), echo = true))
        assertTrue(ecu.wakeAndInit())
        assertEquals(0x16, ecu.detectLiveTableOrNull())
        assertEquals(0x16, ecu.liveTable)
        // scanned snapshot: engine off -> RPM 0, closed throttle 0.47 V, ~7 %,
        // battery 11.6 V, atmospheric MAP 1000 mbar, no injection, 0° ignition
        val live = ecu.readLive()
        assertEquals(0.0, live["rpm"]!!, 1e-9)
        assertEquals(0.47, live["tps_v"]!!, 0.01)
        assertEquals(6.9, live["throttle_pct"]!!, 0.05)
        assertEquals(11.6, live["battery_v"]!!, 0.01)
        assertEquals(1000.0, live["map_mbar"]!!, 1e-9)
        assertEquals(0.0, live["injector_ms"]!!, 1e-9)
        assertEquals(0.0, live["ignition_deg"]!!, 1e-9)
        assertEquals(14.0, live["ect_c"]!!, 0.05)   // byte[12]=0x36 -> 54-40
        assertEquals(0.0, live["speed_kmh"]!!, 1e-9)  // bike parked
    }

    @Test
    fun `VFR1200X running idle frame decodes battery injector ignition and fuel`() {
        // real frame from the 2026-12-26 10:23:15 log (rpm blip 2293)
        val payload = hexBytes(
            "08 F5 18 0B 00 00 21 4D 03 02 04 77 4E B2 35 5A 3B FF FF 8B 00 03 25 9A 19 2A",
        )
        val d = pl.hvfr.hondadtool.core.Decode.decodeLive(0x16, payload)
        assertEquals(2293.0, d["rpm"]!!, 1e-9)
        assertEquals(13.9, d["battery_v"]!!, 0.01)
        assertEquals(590.0, d["map_mbar"]!!, 1e-9)
        assertEquals(3.26, d["injector_ms"]!!, 0.01)
        assertEquals(13.0, d["ignition_deg"]!!, 0.05)
        assertEquals(38.0, d["ect_c"]!!, 0.05)      // byte[12]=0x4E -> 78-40
        assertEquals(0.0, d["speed_kmh"]!!, 1e-9)     // revving at a standstill
        assertTrue(d["fuel_lh"]!! in 1.9..2.3)   // rpm x inj x K
    }

    @Test
    fun `VFR1200X warm idle frame decodes ect battery and map`() {
        // real frame from the 2026-12-26 10:34:40 log (warm idle, parked)
        val payload = hexBytes(
            "04 B1 18 0B 00 00 20 4D 02 02 03 35 6E A1 3C 5C 3D FF FF 91 00 02 40 90 18 2B",
        )
        val d = pl.hvfr.hondadtool.core.Decode.decodeLive(0x16, payload)
        assertEquals(1201.0, d["rpm"]!!, 1e-9)
        assertEquals(0.0, d["speed_kmh"]!!, 1e-9)   // byte[20]=0x00, bike parked
        assertEquals(70.0, d["ect_c"]!!, 0.05)      // byte[12]=0x6E -> 110-40
        assertEquals(14.5, d["battery_v"]!!, 0.01)
        assertEquals(610.0, d["map_mbar"]!!, 1e-9)
    }

    private fun hexBytes(s: String): ByteArray =
        s.split(" ").map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun `VFR1200X full table scan finds the seven MGH tables`() {
        val ecu = HondaEcu(KLineLink(UnknownEcuTransport(), echo = true))
        assertTrue(ecu.wakeAndInit())
        assertEquals(0x16, ecu.detectLiveTableOrNull())
        val results = LinkedHashMap<Int, String>()
        for (tid in TableScan.FIRST_TID..TableScan.LAST_TID) {
            val payload = runCatching { ecu.readTable(tid) }.getOrElse { ByteArray(0) }
            results[tid] = TableScan.hex(payload)
        }
        assertEquals(7, TableScan.responding(results))
        assertEquals("08 01 7D 01 01 01 00 00 00 00", results[0x00])
        assertTrue(results[0x16]!!.startsWith("00 00 18 0B"))
        assertTrue(results[0x66]!!.startsWith("00 00 18 0B"))
        assertEquals("FF 80 00 FF 80 00", results[0x21])
        assertEquals("FF 80 00 FF 80 00", results[0x71])
        assertEquals(20, results[0xD0]!!.split(" ").size)
        assertEquals("01 00 00 00 00 00", results[0xD1])
        // none of the VFR800F live tables exists on this ECU
        assertEquals("", results[0x10])
        assertEquals("", results[0x11])
        assertEquals("", results[0x13])
        assertEquals("", results[0x17])
        val txt = TableScan.txt(results)
        assertTrue(txt.contains("0x16 <-- : 00 00 18 0B"))
        assertTrue(txt.contains("0x10: (empty)"))
        assertTrue(txt.contains("0x17: (empty)"))
    }

    @Test
    fun `ECU with no responding live table keeps diagnostic session`() {
        val ecu = HondaEcu(KLineLink(UnknownEcuTransport(withoutLiveTables = true), echo = true))
        assertTrue(ecu.wakeAndInit())
        assertNull(ecu.detectLiveTableOrNull())
        assertNull(ecu.liveTable)
        assertEquals(10, ecu.ecmId().size)
        // the table scanner still works in diagnostic mode
        assertEquals(20, ecu.readTable(0xD0).size)
        assertEquals(6, ecu.readTable(0xD1).size)
        // the strict detector still throws for the normal live path
        val strict = HondaEcu(KLineLink(UnknownEcuTransport(withoutLiveTables = true), echo = true))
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
    fun `VFR1200X dual-sensor O2 table serves both sides from 0x21`() {
        val ecu = HondaEcu(KLineLink(UnknownEcuTransport(), echo = true))
        assertTrue(ecu.wakeAndInit())
        assertEquals(0x16, ecu.detectLiveTableOrNull())
        // cold sensors: FF 80 00 per side -> 5.00 V, trim ~0 %
        val s1 = ecu.readO2(1)
        assertEquals(5.0, s1["o2_v"]!!, 0.01)
        val s2 = ecu.readO2(2)
        assertEquals(5.0, s2["o2_v"]!!, 0.01)
        assertEquals(0.4, s1["stft"]!!, 0.1)
    }

    @Test
    fun `forced VFR800F profile makes VFR1200X fall back to diagnostic mode`() {
        val ecu = HondaEcu(KLineLink(UnknownEcuTransport(), echo = true))
        assertTrue(ecu.wakeAndInit())
        // user forced "VFR800F" in the menu: only its tables are probed, none
        // exists on this ECU -> diagnostic session (the user's explicit choice)
        assertNull(ecu.detectLiveTableOrNull(EcuProfiles.VFR800F.liveCandidates))
        // the VFR1200X profile finds 0x16 immediately (no probing of empty tables)
        assertEquals(0x16, ecu.detectLiveTableOrNull(EcuProfiles.VFR1200X.liveCandidates))
        assertEquals(0x16, ecu.liveTable)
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
