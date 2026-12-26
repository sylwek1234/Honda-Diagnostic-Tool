package pl.hvfr.hondadtool

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.session.DtcEvent
import pl.hvfr.hondadtool.session.DtcReport
import pl.hvfr.hondadtool.session.FullLog
import pl.hvfr.hondadtool.session.SampleRecord
import pl.hvfr.hondadtool.session.SavedSession
import pl.hvfr.hondadtool.session.SessionCodec
import pl.hvfr.hondadtool.session.SessionMeta
import pl.hvfr.hondadtool.session.SessionStore
import pl.hvfr.hondadtool.session.replayIntervalMs
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.util.zip.ZipInputStream

/** Session history (.hvfr), full log and DTC report (pure JVM). */
class SessionTest {
    private val meta = SessionMeta(
        id = 123L,
        started = "2026-12-18 10:00:00",
        ended = "2026-12-18 10:05:00",
        label = "SYMULATOR",
        ecmId = "01 01 7A 01 03",
        sampleCount = 3,
        dtcCount = 1,
    )
    private val samples = listOf(
        SampleRecord(1000.0, 1200, 82.0, 0.0, 280, 13.8, 10, 2.3, 12.5, iat = 3.0, fuel = 1.4),
        SampleRecord(1000.15, 2100, 82.5, 18.0, 380, 13.9, 36, 4.1, 15.0, iat = 3.5, fuel = 8.2),
        SampleRecord(1000.3, 3000, 83.0, 30.0, 480, 14.0, 55, 5.0, 17.5, iat = 4.0, fuel = 12.0, gear = 3),
    )
    private val events = listOf(DtcEvent("2026-12-18 10:01:00", "read", listOf(21, 7)))
    private val session = SavedSession(meta, samples, events)

    @Test
    fun `hvfr codec round-trips samples and dtc events`() {
        val bytes = SessionCodec.encode(session, "0.9.43", "2026-12-18 10:06:00")
        val back = SessionCodec.decode(bytes)
        assertEquals(meta, back.meta)
        assertEquals(samples, back.samples)
        assertEquals(events, back.dtcEvents)
    }

    @Test
    fun `hvfr container matches Windows import layout`() {
        val bytes = SessionCodec.encode(session, "0.9.43", "2026-12-18 10:06:00")
        val names = SessionCodec.entryNames(bytes)
        assertTrue(names.containsAll(listOf("meta.json", "samples.json", "dtc_events.json", "raw_tables.json")))

        val metaObj = JSONObject(entry(bytes, "meta.json"))
        assertEquals("hvfr-session", metaObj.getString("format"))
        assertEquals(1, metaObj.getInt("format_version"))
        assertEquals("0.9.43", metaObj.getString("app_version"))
        assertEquals("SYMULATOR", metaObj.getString("label"))
        assertEquals("01 01 7A 01 03", metaObj.getString("ecm_id_hex"))
        assertEquals(3, metaObj.getInt("samples"))
        assertEquals(1, metaObj.getInt("dtc_events"))

        val sampleArr = JSONArray(entry(bytes, "samples.json"))
        val s0 = sampleArr.getJSONObject(0)
        assertEquals(1000.0, s0.getDouble("ts"), 1e-9)
        assertEquals(1200, s0.getInt("rpm"))
        assertEquals(82.0, s0.getDouble("ect_c"), 1e-9)
        assertEquals(0.0, s0.getDouble("throttle_pct"), 1e-9)
        assertEquals(280, s0.getInt("map_mbar"))
        assertEquals(13.8, s0.getDouble("battery_v"), 1e-9)
        assertEquals(10, s0.getInt("speed_kmh"))
        assertEquals(2.3, s0.getDouble("injector_ms"), 1e-9)
        assertEquals(12.5, s0.getDouble("ignition_deg"), 1e-9)
        assertEquals(3.0, s0.getDouble("iat_c"), 1e-9)
        assertEquals(1.4, s0.getDouble("fuel_lh"), 1e-9)
        // gear is optional: old samples have no key, new ones carry the 0xD1 byte
        assertTrue(!s0.has("gear"))
        assertEquals(3, sampleArr.getJSONObject(2).getInt("gear"))

        val dtcArr = JSONArray(entry(bytes, "dtc_events.json"))
        val e0 = dtcArr.getJSONObject(0)
        assertEquals("read", e0.getString("action"))
        assertEquals(2, e0.getJSONArray("codes").length())
        assertEquals(21, e0.getJSONArray("codes").getInt(0))
        assertEquals("[]", entry(bytes, "raw_tables.json").trim())
        assertEquals(meta, SessionCodec.decodeMeta(bytes))
    }

    @Test
    fun `session store saves lists and reloads newest`() {
        val dir = Files.createTempDirectory("hvfr-sessions").toFile()
        try {
            val store = SessionStore(dir, "0.9.43")
            val s1 = SavedSession(
                SessionMeta(1001L, "2026-12-18 09:00:00", "2026-12-18 09:01:00", "USB", "", 1, 0),
                listOf(samples[0]), emptyList(),
            )
            val s2 = SavedSession(
                SessionMeta(1002L, "2026-12-18 10:00:00", null, "SYMULATOR", "01 01 7A 01 03", 3, 1),
                samples, events,
            )
            store.save(s1, "fixed")
            store.save(s2, "fixed")

            val list = store.list()
            assertEquals(listOf(1002L, 1001L), list.map { it.id })
            assertEquals(3, list[0].sampleCount)
            assertEquals(1, list[0].dtcCount)
            assertNull(list[0].ended)
            assertEquals("USB", list[1].label)

            val loaded = store.load(1002L)!!
            assertEquals(samples, loaded.samples)
            assertEquals(events, loaded.dtcEvents)
            assertEquals(1002L, store.latest()!!.meta.id)
            assertNull(store.load(9999L))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `rename updates the session label in the file`() {
        val dir = Files.createTempDirectory("hvfr-rename").toFile()
        try {
            val store = SessionStore(dir, "0.9.176")
            val s = SavedSession(
                SessionMeta(1001L, "2026-12-18 09:00:00", null, "USB", "", 1, 0),
                listOf(samples[0]), emptyList(),
            )
            store.save(s, "fixed")
            assertTrue(store.rename(1001L, "WYCIECZKA DO LUBINA"))
            assertEquals("WYCIECZKA DO LUBINA", store.load(1001L)!!.meta.label)
            assertEquals("WYCIECZKA DO LUBINA", store.list().first { it.id == 1001L }.label)
            // unknown id -> false; empty label clears the custom name
            assertFalse(store.rename(9999L, "x"))
            assertTrue(store.rename(1001L, ""))
            assertEquals("", store.load(1001L)!!.meta.label)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `full log contains metadata samples and dtc description`() {
        val log = FullLog.build(session, "0.9.43", "2026-12-18 12:00:00")
        assertTrue(log.contains("Honda Diagnostic Tool v0.9.43 - pełny log sesji"))
        assertTrue(log.contains("Sesja: #123"))
        assertTrue(log.contains("Etykieta: SYMULATOR"))
        assertTrue(log.contains("ECM ID: 01 01 7A 01 03"))
        assertTrue(log.contains("Zakończono: 2026-12-18 10:05:00"))
        assertTrue(log.contains("Sonda lambda #1 (O2)"))
        assertTrue(log.contains("Czujnik temperatury płynu (ECT)"))
        assertTrue(log.contains("PRÓBKI (3):"))
        assertTrue(log.contains("\t1200\t"))
        assertTrue(log.contains("\t2100\t"))
        assertTrue(log.contains("iat_c\tfuel_lh"))
        assertTrue(log.contains("\t3.0\t"))
    }

    @Test
    fun `dtc report lists codes with descriptions`() {
        val rep = DtcReport.build(listOf(21, 7), "0.9.43", "2026-12-18 12:00:00")
        assertTrue(rep.contains("Honda Diagnostic Tool v0.9.43 - odczyt błędów DTC"))
        assertTrue(rep.contains("kody błędów (2)"))
        assertTrue(rep.contains("0x15 (21)"))
        assertTrue(rep.contains("Sonda lambda #1 (O2)"))
        assertTrue(rep.contains("Czujnik temperatury płynu (ECT)"))
    }

    @Test
    fun `dtc report handles empty read`() {
        val rep = DtcReport.build(emptyList(), "0.9.43", "2026-12-18 12:00:00")
        assertTrue(rep.contains("brak zapisanych błędów"))
    }

    @Test
    fun `session store delete removes session and log file`() {
        val dir = Files.createTempDirectory("hvfr-sessions-del").toFile()
        try {
            val store = SessionStore(dir, "0.9.78")
            val s = SavedSession(
                SessionMeta(2001L, "2026-12-19 10:00:00", null, "USB", "01 01 7A 01 03", 2, 1),
                samples, events,
            )
            store.save(s, "fixed")
            val logDir = java.io.File(dir.parentFile, "logs")
            logDir.mkdirs()
            val logFile = java.io.File(logDir, "session_2001.log")
            logFile.writeText("test log")

            assertTrue(store.fileFor(2001L).isFile)
            assertTrue(store.delete(2001L))
            assertFalse(java.io.File(dir, "session_2001.hvfr").exists())
            assertFalse(logFile.exists())
            assertNull(store.load(2001L))
            assertTrue(store.list().isEmpty())
            // deleting again is a no-op (reports false)
            assertFalse(store.delete(2001L))
        } finally {
            dir.parentFile?.deleteRecursively()
        }
    }

    @Test
    fun `session store import keeps a free id and assigns a fresh one on conflict`() {
        val dir = Files.createTempDirectory("hvfr-import").toFile()
        try {
            val store = SessionStore(dir, "0.9.96")
            val bytes = SessionCodec.encode(session, "0.9.93", "fixed")
            // original id kept when free
            val kept = store.importSession(bytes)
            assertEquals(123L, kept.meta.id)
            assertEquals(samples, store.load(123L)!!.samples)
            assertEquals(events, store.load(123L)!!.dtcEvents)
            // re-import does not overwrite the existing session: fresh id, both entries kept
            val copy = store.importSession(bytes)
            assertTrue(copy.meta.id != 123L)
            assertEquals(samples, store.load(copy.meta.id)!!.samples)
            assertEquals(2, store.list().size)
            // a file that is not a .hvfr session is rejected
            assertTrue(runCatching { store.importSession("not-a-session".toByteArray()) }.isFailure)
        } finally {
            dir.parentFile?.deleteRecursively()
        }
    }

    @Test
    fun `replay interval uses clamped median sample spacing`() {
        fun sample(ts: Double) = SampleRecord(ts, 1000, 80.0, 0.0, 300, 13.8, 0, 2.0, 10.0)
        assertEquals(200L, replayIntervalMs(emptyList()))
        assertEquals(150L, replayIntervalMs(listOf(sample(0.0), sample(0.15), sample(0.30), sample(0.45))))
        assertEquals(50L, replayIntervalMs(listOf(sample(0.0), sample(0.01), sample(0.02))))
        assertEquals(1000L, replayIntervalMs(listOf(sample(0.0), sample(5.0), sample(5.1))))
    }

    private fun entry(bytes: ByteArray, name: String): String {
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.name == name) return zip.readBytes().toString(Charsets.UTF_8)
                zip.closeEntry()
            }
        }
        throw AssertionError("missing zip entry $name")
    }
}
