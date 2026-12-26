package pl.hvfr.hondadtool

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.session.DtcEvent
import pl.hvfr.hondadtool.session.FullLog
import pl.hvfr.hondadtool.session.RawTableRecord
import pl.hvfr.hondadtool.session.SampleRecord
import pl.hvfr.hondadtool.session.SavedSession
import pl.hvfr.hondadtool.session.SessionCodec
import pl.hvfr.hondadtool.session.SessionMeta
import pl.hvfr.hondadtool.session.SessionRebuild
import pl.hvfr.hondadtool.session.parseHexPayload
import pl.hvfr.hondadtool.session.toHexSpaced
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/**
 * Raw session recording + replay rebuild: .hvfr keeps the full raw ECU payloads
 * and replay derives its samples from them (decoding, TPS clamp, gear filter).
 */
class SessionRawTest {
    private val meta = SessionMeta(
        id = 9001L, started = "2026-12-25 12:00:00", ended = "2026-12-25 12:05:00",
        label = "USB", ecmId = "01 01 7A 01 03", sampleCount = 2, dtcCount = 0,
    )

    /** 0x10 live payload (17 B): RPM u16, 12x u8, injector u16, ignition u8. */
    private fun live10(
        rpm: Int, tpsRaw: Int, ectRaw: Int, iatRaw: Int, mapRaw: Int,
        batRaw: Int, speed: Int, injRaw: Int, ignRaw: Int,
    ): ByteArray {
        val p = ByteArray(17)
        p[0] = (rpm shr 8).toByte(); p[1] = rpm.toByte()
        val u8 = intArrayOf(0, 0, tpsRaw, 0, ectRaw, 0, iatRaw, 0, mapRaw, 0, 0, batRaw, speed)
        for (i in 1..12) p[1 + i] = u8[i].toByte()
        p[14] = (injRaw shr 8).toByte(); p[15] = injRaw.toByte()
        p[16] = ignRaw.toByte()
        return p
    }

    private fun gearPayload(rawGear: Int): ByteArray =
        byteArrayOf(0x81.toByte(), 0x00, rawGear.toByte(), 0x00, 0x00, 0x00)

    /** 38770-MGH live table 0x16 (26 B): only RPM and speed filled. */
    private fun live16(rpm: Int, speed: Int): ByteArray {
        val p = ByteArray(26)
        p[0] = (rpm shr 8).toByte(); p[1] = rpm.toByte()
        p[20] = speed.toByte()
        return p
    }

    private fun raw(ts: Double, tableId: Int, bytes: ByteArray) =
        RawTableRecord(ts, tableId, bytes.toHexSpaced())

    @Test
    fun `hvfr round-trips raw table payloads and counts them in meta`() {
        val rows = listOf(
            raw(1000.0, 0x10, live10(3000, 80, 120, 70, 50, 138, 55, 0x4000, 128)),
            raw(1000.0, 0xD1, gearPayload(0x06)),
        )
        val session = SavedSession(
            meta.copy(sampleCount = 1),
            listOf(SampleRecord(1000.0, 0, 0.0, 0.0, 0, 0.0, 0, 0.0, 0.0)),
            listOf(DtcEvent("2026-12-25 12:01:00", "read", listOf(21))),
            rows,
        )
        val bytes = SessionCodec.encode(session, "0.9.159", "2026-12-25 12:06:00")
        val back = SessionCodec.decode(bytes)
        assertEquals(rows, back.rawTables)
        assertEquals(rows.size, JSONObject(entry(bytes, "meta.json")).getInt("raw_tables"))
        val arr = JSONArray(entry(bytes, "raw_tables.json"))
        assertEquals(2, arr.length())
        val r0 = arr.getJSONObject(0)
        assertEquals(1000.0, r0.getDouble("ts"), 1e-9)
        assertEquals(0x10, r0.getInt("table_id"))
        assertEquals(live10(3000, 80, 120, 70, 50, 138, 55, 0x4000, 128).toHexSpaced(), r0.getString("payload"))
    }

    @Test
    fun `decode skips Windows scan raw tables with string timestamps`() {
        val session = SavedSession(
            meta.copy(sampleCount = 1),
            listOf(SampleRecord(1000.0, 1000, 80.0, 0.0, 300, 13.8, 0, 2.0, 10.0)),
            emptyList(),
        )
        val bytes = SessionCodec.encode(session, "0.9.159", "2026-12-25 12:06:00")
        val custom = replaceEntry(bytes, "raw_tables.json", """[{"ts":"2026-12-25 12:00:00","table_id":16,"payload":"00 01 02"}]""")
        val back = SessionCodec.decode(custom)
        assertEquals(1, back.samples.size)
        assertTrue(back.rawTables.isEmpty())
    }

    @Test
    fun `replay rebuild re-decodes live payload instead of trusting cached samples`() {
        val cached = SampleRecord(1000.0, 0, 0.0, 0.0, 0, 0.0, 0, 0.0, 0.0, gear = 0x04)
        val session = SavedSession(
            meta.copy(sampleCount = 1),
            listOf(cached),
            emptyList(),
            listOf(
                raw(1000.0, 0x10, live10(3000, 80, 120, 70, 50, 138, 55, 0x4000, 128)),
                raw(1000.0, 0xD1, gearPayload(0x06)),
            ),
        )
        val rebuilt = SessionRebuild.rebuild(session)
        val s = rebuilt.samples.single()
        assertEquals(3000, s.rpm)
        assertEquals(50.0, s.tps, 1e-9)
        assertEquals(80.0, s.ect, 1e-9)
        assertEquals(30.0, s.iat, 1e-9)
        assertEquals(500, s.map)
        assertEquals(13.8, s.bat, 1e-9)
        assertEquals(55, s.speed)
        assertTrue(s.inj > 0.0)
        assertTrue(s.fuel > 0.0)
        assertEquals(0x06, s.gear)   // 3rd from raw 0xD1, not cached 6th
        assertEquals(1000.0, s.ts, 1e-9)
    }

    @Test
    fun `replay rebuild applies the gear filter to raw gear readings`() {
        // 1st held, then bogus 0x06 (3rd) for 3 polls (< 2.5 s), then real 2nd (0x03)
        val times = listOf(0.0, 0.73, 1.46, 2.19, 2.92, 3.65)
        val rawGear = listOf(0x01, 0x06, 0x06, 0x06, 0x03, 0x03)
        val cached = times.map { SampleRecord(it, 0, 0.0, 0.0, 0, 0.0, 0, 0.0, 0.0, gear = 0x06) }
        val raws = mutableListOf<RawTableRecord>()
        for (i in times.indices) {
            raws.add(raw(times[i], 0x10, live10(2000, 0, 0, 0, 0, 0, 0, 0x1000, 0)))
            raws.add(raw(times[i], 0xD1, gearPayload(rawGear[i])))
        }
        val session = SavedSession(meta.copy(sampleCount = times.size), cached, emptyList(), raws)
        val rebuilt = SessionRebuild.rebuild(session)
        assertEquals(listOf(0x01, 0x01, 0x01, 0x01, 0x03, 0x03), rebuilt.samples.map { it.gear })
    }

    @Test
    fun `raw zero gear byte never replaces a known gear`() {
        val times = listOf(0.0, 0.73, 1.46, 2.19)
        val rawGear = listOf(0x01, 0x00, 0x07, 0x03)
        val cached = times.map { SampleRecord(it, 0, 0.0, 0.0, 0, 0.0, 0, 0.0, 0.0, gear = null) }
        val raws = mutableListOf<RawTableRecord>()
        for (i in times.indices) {
            raws.add(raw(times[i], 0x10, live10(2000, 0, 0, 0, 0, 0, 0, 0x1000, 0)))
            raws.add(raw(times[i], 0xD1, gearPayload(rawGear[i])))
        }
        val session = SavedSession(meta.copy(sampleCount = times.size), cached, emptyList(), raws)
        val rebuilt = SessionRebuild.rebuild(session)
        assertEquals(listOf(0x01, 0x01, 0x07, 0x03), rebuilt.samples.map { it.gear })
    }

    @Test
    fun `legacy session raw gear bytes are filtered during replay rebuild`() {
        // recorded on 0.9.156: gear = RAW byte[2] of 0xD1; D1 was read every
        // 5th live cycle (~0.75 s) and the value was carried between reads.
        // Sequence: (no gear yet), 1st, bogus 0x06 ("3") for < 2.5 s, 2nd.
        var ts = 1000.0
        val samples = mutableListOf<SampleRecord>()
        val rawGear = listOf<Int?>(
            null, null, null, null, null,
            0x01, 0x01, 0x01, 0x01, 0x01,
            0x06, 0x06, 0x06, 0x06, 0x06,
            0x03, 0x03, 0x03, 0x03, 0x03,
        )
        for (g in rawGear) {
            samples.add(SampleRecord(ts, 2000, 80.0, 0.0, 300, 13.8, 0, 2.0, 10.0, gear = g))
            ts += 0.15
        }
        val session = SavedSession(meta.copy(sampleCount = samples.size), samples.toList(), emptyList())
        val rebuilt = SessionRebuild.rebuild(session)
        val gears = rebuilt.samples.map { it.gear }
        assertTrue(gears.none { it == 0x06 })          // the bogus "3" never shows
        assertEquals(0x01, gears[9])                    // 1st until the shift
        assertEquals(0x03, gears[15])                   // 2nd accepted directly (1<->2)
        assertNull(rebuilt.samples.first().gear)        // before the first D1 read
    }

    @Test
    fun `legacy rebuild leaves sessions without gear values untouched`() {
        val samples = listOf(
            SampleRecord(1000.0, 1200, 80.0, 0.0, 300, 13.8, 0, 2.0, 10.0),
            SampleRecord(1000.2, 1400, 81.0, 0.0, 320, 13.9, 0, 2.5, 11.0),
        )
        val session = SavedSession(meta.copy(sampleCount = 2), samples, emptyList())
        assertSame(session, SessionRebuild.rebuild(session))
    }

    @Test
    fun `MGH session keeps computed gear instead of empty 0xD1 byte`() {
        // VFR1200X (DCT): 0xD1 byte[2] is always 0x00 (no gear on K-Line);
        // the gear in the samples was computed from rpm/speed while recording.
        val ts = 2000.0
        val samples = listOf(
            SampleRecord(ts, 2264, 80.0, 0.0, 300, 14.0, 64, 3.2, 15.0, gear = 0x04),  // computed 6th
            SampleRecord(ts + 0.15, 1917, 80.0, 0.0, 300, 14.0, 27, 3.0, 15.0, gear = 0x03),  // computed 2nd
        )
        val raws = listOf(
            raw(ts, 0x16, live16(2264, 64)),
            raw(ts, 0xD1, gearPayload(0x00)),   // MGH: no gear on K-Line
            raw(ts + 0.15, 0x16, live16(1917, 27)),
            raw(ts + 0.15, 0xD1, gearPayload(0x00)),
        )
        val session = SavedSession(meta.copy(sampleCount = 2), samples, emptyList(), raws)
        val rebuilt = SessionRebuild.rebuild(session)
        // live data re-decoded from 0x16 (rpm/speed real), gear KEPT (not nulled)
        assertEquals(2264, rebuilt.samples[0].rpm)
        assertEquals(64, rebuilt.samples[0].speed)
        assertEquals(0x04, rebuilt.samples[0].gear)
        assertEquals(1917, rebuilt.samples[1].rpm)
        assertEquals(27, rebuilt.samples[1].speed)
        assertEquals(0x03, rebuilt.samples[1].gear)
    }

    @Test
    fun `session without raw payloads keeps saved samples untouched`() {
        val samples = listOf(
            SampleRecord(1000.0, 1200, 80.0, 10.0, 300, 13.8, 12, 2.0, 10.0, gear = 0x03),
            SampleRecord(1000.2, 1400, 81.0, 12.0, 320, 13.9, 18, 2.5, 11.0, gear = 0x06),
        )
        val session = SavedSession(meta.copy(sampleCount = 2), samples, emptyList())
        assertSame(session, SessionRebuild.rebuild(session))
        // gear-only raw data without a live-table payload also falls back
        val gearOnly = session.copy(rawTables = listOf(raw(1000.0, 0xD1, gearPayload(0x05))))
        assertSame(session.samples, SessionRebuild.samplesFromRaw(gearOnly))
    }

    @Test
    fun `combined session log contains data part and communication frames`() {
        val session = SavedSession(
            meta.copy(sampleCount = 1),
            listOf(SampleRecord(1000.0, 1200, 80.0, 0.0, 300, 13.8, 0, 2.0, 10.0, gear = 0x06)),
            emptyList(),
        )
        val comm = "[2026-12-25 17:08:52.100] [TX] 72 05 71 D1 47\n" +
            "[2026-12-25 17:08:52.200] [RX] 02 0B 71 D1 81 00 06 00 00 00 3C"
        val log = FullLog.buildCombined(session, "0.9.160", "2026-12-26 10:00:00", comm)
        assertTrue(log.contains("pełny log sesji"))
        assertTrue(log.contains("iat_c\tfuel_lh\tgear"))
        assertTrue(log.contains("\t1200\t"))
        assertTrue(log.contains("LOG KOMUNIKACJI (ramki TX/RX):"))
        assertTrue(log.contains("[TX] 72 05 71 D1 47"))
        assertTrue(log.contains("[RX] 02 0B 71 D1"))
        // data section comes before the raw frames
        assertTrue(log.indexOf("PRÓBKI") < log.indexOf("LOG KOMUNIKACJI"))
    }

    @Test
    fun `combined session log without communication log shows a placeholder`() {
        val session = SavedSession(
            meta,
            listOf(SampleRecord(1000.0, 1200, 80.0, 0.0, 300, 13.8, 0, 2.0, 10.0)),
            emptyList(),
        )
        val log = FullLog.buildCombined(session, "0.9.160", "2026-12-26 10:00:00", null)
        assertTrue(log.contains("LOG KOMUNIKACJI (ramki TX/RX):"))
        assertTrue(log.substringAfter("LOG KOMUNIKACJI").contains("(brak)"))
        assertFalse(log.contains("[TX] "))
        // blank/whitespace-only comm log is treated the same as null
        val blank = FullLog.buildCombined(session, "0.9.160", "2026-12-26 10:00:00", "   \n")
        assertTrue(blank.substringAfter("LOG KOMUNIKACJI").contains("(brak)"))
    }

    @Test
    fun `hex helpers round-trip payloads and reject malformed input`() {
        val p = byteArrayOf(0x01, 0xAB.toByte(), 0x00, 0xFF.toByte())
        assertEquals("01 AB 00 FF", p.toHexSpaced())
        assertTrue(p.contentEquals(parseHexPayload("01 ab 00 ff")))
        assertTrue(p.contentEquals(parseHexPayload("01AB00FF")))
        assertNull(parseHexPayload(""))
        assertNull(parseHexPayload("ABC"))
        assertNull(parseHexPayload("ZZ"))
    }

    @Test
    fun `full log includes a gear column`() {
        val session = SavedSession(
            meta.copy(sampleCount = 1),
            listOf(SampleRecord(1000.0, 1200, 80.0, 0.0, 300, 13.8, 0, 2.0, 10.0, gear = 0x06)),
            emptyList(),
        )
        val log = FullLog.build(session, "0.9.159", "2026-12-25 12:10:00")
        assertTrue(log.contains("iat_c\tfuel_lh\tgear"))
        val row = log.lines().last { it.contains("\t1200\t") }
        assertTrue(row, row.endsWith("\t3"))
    }

    private fun entry(bytes: ByteArray, name: String): String {
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: return ""
                if (e.name == name) return zip.readBytes().toString(Charsets.UTF_8)
            }
        }
    }

    private fun replaceEntry(bytes: ByteArray, name: String, text: String): ByteArray {
        val entries = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (!e.isDirectory) entries[e.name] = zip.readBytes()
            }
        }
        entries[name] = text.toByteArray(Charsets.UTF_8)
        val out = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(out).use { zip ->
            for ((n, b) in entries) {
                zip.putNextEntry(java.util.zip.ZipEntry(n))
                zip.write(b)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
