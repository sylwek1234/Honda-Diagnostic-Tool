package pl.hvfr.hondadtool.session

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Throttle position is physically 0..100 %; a wide-open ECU sensor can read
 * a few raw counts above 160 (e.g. 162-164 = 101.3-102.5 %) — clamp it.
 */
fun clampTps(value: Double): Double =
    if (value.isFinite()) value.coerceIn(0.0, 100.0) else 0.0

/** One recorded live-data sample (keys match the Windows .hvfr format). */
data class SampleRecord(
    val ts: Double,
    val rpm: Int,
    val ect: Double,
    val tps: Double,
    val map: Int,
    val bat: Double,
    val speed: Int,
    val inj: Double,
    val ign: Double,
    val iat: Double = 0.0,
    val fuel: Double = 0.0,
    val gear: Int? = null,   // raw byte[2] of table 0xD1 (null = not recorded)
)

/** One raw ECU table payload read during the session (full source data for replay). */
data class RawTableRecord(val ts: Double, val tableId: Int, val payload: String)

fun ByteArray.toHexSpaced(): String = joinToString(" ") { "%02X".format(it) }

/** Parses "AA BB 0C" / "AABB0C"; null when the hex is malformed or odd-length. */
fun parseHexPayload(hex: String): ByteArray? {
    val clean = hex.filterNot { it.isWhitespace() }
    if (clean.isEmpty() || clean.length % 2 != 0) return null
    return try {
        ByteArray(clean.length / 2) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    } catch (_: NumberFormatException) {
        null
    }
}

/** One DTC action (read/clear) recorded in a session. */
data class DtcEvent(val ts: String, val action: String, val codes: List<Int>)

data class SessionMeta(
    val id: Long,
    val started: String,
    val ended: String?,
    val label: String,
    val ecmId: String,
    val sampleCount: Int,
    val dtcCount: Int,
)

data class SavedSession(
    val meta: SessionMeta,
    val samples: List<SampleRecord>,
    val dtcEvents: List<DtcEvent>,
    /** Raw payloads (live table, 0xD1, rotating unknown tables) — source for replay processing. */
    val rawTables: List<RawTableRecord> = emptyList(),
)

/**
 * Reads/writes the same single-file .hvfr container as the Windows app:
 * ZIP with meta.json, samples.json, dtc_events.json and raw_tables.json.
 * A session saved on Android can be imported and replayed on Windows.
 */
object SessionCodec {
    const val FORMAT = "hvfr-session"
    const val FORMAT_VERSION = 1

    fun encode(session: SavedSession, appVersion: String, exported: String): ByteArray {
        val meta = JSONObject()
            .put("format", FORMAT)
            .put("format_version", FORMAT_VERSION)
            .put("app_version", appVersion)
            .put("source_session_id", session.meta.id)
            .put("started", session.meta.started)
            .put("ended", session.meta.ended ?: JSONObject.NULL)
            .put("label", session.meta.label)
            .put("ecm_id_hex", session.meta.ecmId)
            .put("samples", session.samples.size)
            .put("dtc_events", session.dtcEvents.size)
            .put("raw_tables", session.rawTables.size)
            .put("exported", exported)

        val samples = JSONArray()
        for (s in session.samples) {
            samples.put(
                JSONObject()
                    .put("ts", s.ts)
                    .put("rpm", s.rpm)
                    .put("ect_c", s.ect)
                    .put("throttle_pct", clampTps(s.tps))
                    .put("map_mbar", s.map)
                    .put("battery_v", s.bat)
                    .put("speed_kmh", s.speed)
                    .put("injector_ms", s.inj)
                    .put("ignition_deg", s.ign)
                    .put("iat_c", s.iat)
                    .put("fuel_lh", s.fuel)
                    .apply { if (s.gear != null) put("gear", s.gear) }
            )
        }
        val events = JSONArray()
        for (e in session.dtcEvents) {
            val codes = JSONArray()
            e.codes.forEach { codes.put(it) }
            events.put(
                JSONObject()
                    .put("ts", e.ts)
                    .put("action", e.action)
                    .put("codes", codes)
            )
        }

        val rawTables = JSONArray()
        for (r in session.rawTables) {
            rawTables.put(
                JSONObject()
                    .put("ts", r.ts)
                    .put("table_id", r.tableId)
                    .put("payload", r.payload)
            )
        }

        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun put(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put("meta.json", meta.toString(1))
            put("samples.json", samples.toString())
            put("dtc_events.json", events.toString())
            put("raw_tables.json", rawTables.toString())
        }
        return out.toByteArray()
    }

    fun decode(bytes: ByteArray): SavedSession {
        val files = readEntries(bytes)
        val metaObj = JSONObject(files["meta.json"] ?: throw IllegalArgumentException("brak meta.json"))
        if (metaObj.optString("format") != FORMAT) {
            throw IllegalArgumentException("to nie jest plik sesji .hvfr")
        }
        val samplesArr = JSONArray(files["samples.json"] ?: "[]")
        val samples = (0 until samplesArr.length()).map { i ->
            val o = samplesArr.getJSONObject(i)
            SampleRecord(
                ts = o.optDouble("ts", 0.0),
                rpm = o.optInt("rpm", 0),
                ect = o.optDouble("ect_c", 0.0),
                tps = clampTps(o.optDouble("throttle_pct", 0.0)),
                map = o.optInt("map_mbar", 0),
                bat = o.optDouble("battery_v", 0.0),
                speed = o.optInt("speed_kmh", 0),
                inj = o.optDouble("injector_ms", 0.0),
                ign = o.optDouble("ignition_deg", 0.0),
                iat = o.optDouble("iat_c", 0.0),
                fuel = o.optDouble("fuel_lh", 0.0),
                gear = if (o.has("gear") && !o.isNull("gear")) o.optInt("gear") else null,
            )
        }
        val eventsArr = JSONArray(files["dtc_events.json"] ?: "[]")
        val events = (0 until eventsArr.length()).map { i ->
            val o = eventsArr.getJSONObject(i)
            val arr = o.optJSONArray("codes") ?: JSONArray()
            DtcEvent(
                ts = o.optString("ts", ""),
                action = o.optString("action", "read"),
                codes = (0 until arr.length()).map { arr.optInt(it) },
            )
        }
        val rawArr = JSONArray(files["raw_tables.json"] ?: "[]")
        val rawTables = mutableListOf<RawTableRecord>()
        for (i in 0 until rawArr.length()) {
            val o = rawArr.optJSONObject(i) ?: continue
            // Windows scan raw_tables carry string timestamps — skip them for replay rebuilding
            val ts = o.optDouble("ts", Double.NaN)
            val tableId = o.optInt("table_id", -1)
            val payload = o.optString("payload", "")
            if (!ts.isFinite() || tableId < 0 || payload.isBlank()) continue
            rawTables.add(RawTableRecord(ts, tableId, payload))
        }
        return SavedSession(
            metaFromJson(metaObj, samples.size, events.size),
            samples, events, rawTables,
        )
    }

    /** Fast metadata-only read (used by the history list). */
    fun decodeMeta(bytes: ByteArray): SessionMeta {
        val files = readEntries(bytes)
        val metaObj = JSONObject(files["meta.json"] ?: throw IllegalArgumentException("brak meta.json"))
        if (metaObj.optString("format") != FORMAT) {
            throw IllegalArgumentException("to nie jest plik sesji .hvfr")
        }
        val nSamples = files["samples.json"]?.let { JSONArray(it).length() } ?: 0
        val nEvents = files["dtc_events.json"]?.let { JSONArray(it).length() } ?: 0
        return metaFromJson(metaObj, nSamples, nEvents)
    }

    /** Names of entries in the container (for diagnostics/tests). */
    fun entryNames(bytes: ByteArray): List<String> = readEntries(bytes).keys.toList()

    private fun metaFromJson(meta: JSONObject, nSamples: Int, nEvents: Int): SessionMeta {
        val ended = if (meta.isNull("ended")) null else meta.optString("ended")
        return SessionMeta(
            id = meta.optLong("source_session_id", 0L),
            started = meta.optString("started", ""),
            ended = ended,
            label = meta.optString("label", ""),
            ecmId = meta.optString("ecm_id_hex", ""),
            sampleCount = meta.optInt("samples", nSamples),
            dtcCount = meta.optInt("dtc_events", nEvents),
        )
    }

    private fun readEntries(bytes: ByteArray): Map<String, String> {
        val out = linkedMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (!e.isDirectory) {
                    out[e.name] = zip.readBytes().toString(Charsets.UTF_8)
                }
                zip.closeEntry()
            }
        }
        return out
    }
}

/** Accumulates a live session in memory; [toSession] snapshots it safely. */
class SessionRecorder(
    val id: Long,
    val label: String,
    val ecmId: String,
    val started: String,
) {
    val samples = mutableListOf<SampleRecord>()
    val dtcEvents = mutableListOf<DtcEvent>()
    val rawTables = mutableListOf<RawTableRecord>()

    fun toSession(ended: String? = null): SavedSession = SavedSession(
        SessionMeta(id, started, ended, label, ecmId, samples.size, dtcEvents.size),
        samples.toList(),
        dtcEvents.toList(),
        rawTables.toList(),
    )
}

/** File-backed history: one .hvfr per session inside [dir]. */
class SessionStore(val dir: File, val appVersion: String) {
    init {
        dir.mkdirs()
    }

    fun newRecorder(label: String, ecmId: String = ""): SessionRecorder {
        dir.mkdirs()
        return SessionRecorder(System.currentTimeMillis(), label, ecmId, nowStamp())
    }

    fun fileFor(id: Long): File = File(dir, "session_$id.hvfr")

    @Synchronized
    fun save(session: SavedSession, exported: String = nowStamp()): File {
        dir.mkdirs()
        val target = fileFor(session.meta.id)
        val tmp = File(dir, target.name + ".tmp")
        tmp.writeBytes(SessionCodec.encode(session, appVersion, exported))
        if (!tmp.renameTo(target)) {
            target.delete()
            if (!tmp.renameTo(target)) {
                target.writeBytes(tmp.readBytes())
                tmp.delete()
            }
        }
        return target
    }

    fun list(): List<SessionMeta> {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".hvfr") } ?: return emptyList()
        return files.mapNotNull { f ->
            runCatching { SessionCodec.decodeMeta(f.readBytes()) }.getOrNull()
        }.sortedByDescending { it.id }
    }

    fun load(id: Long): SavedSession? {
        val f = fileFor(id)
        if (!f.isFile) return null
        return runCatching { SessionCodec.decode(f.readBytes()) }.getOrNull()
    }

    fun latest(): SavedSession? = list().firstOrNull()?.let { load(it.id) }

    /** Renames a saved session (rewrites the .hvfr meta label). */
    @Synchronized
    fun rename(id: Long, label: String): Boolean {
        val f = fileFor(id)
        if (!f.isFile) return false
        val s = load(id) ?: return false
        save(s.copy(meta = s.meta.copy(label = label.trim())))
        return true
    }

    /**
     * Delete the session .hvfr and its companion text log (filesDir/logs/session_<id>.log).
     * Returns true only when the session file existed and was removed.
     */
    @Synchronized
    fun delete(id: Long): Boolean {
        val f = fileFor(id)
        val existed = f.isFile
        if (existed && !f.delete()) return false
        runCatching { File(dir.parentFile, "logs/session_$id.log").delete() }
        runCatching { File(dir.parentFile, "logs/${SessionLog.fileName(id)}").delete() }
        return existed
    }

    /**
     * Decode a shared .hvfr file and store it in the history as a NEW entry.
     * The original session id is kept when still free; otherwise a fresh id is
     * assigned so importing never overwrites an existing session.
     */
    @Synchronized
    fun importSession(bytes: ByteArray): SavedSession {
        val src = SessionCodec.decode(bytes)
        var id = src.meta.id
        if (fileFor(id).isFile) {
            id = System.currentTimeMillis()
            while (fileFor(id).isFile) id += 1
        }
        val imported = if (id == src.meta.id) src else src.copy(meta = src.meta.copy(id = id))
        save(imported)
        return imported
    }
}

fun nowStamp(): String = formatTimestamp(System.currentTimeMillis() / 1000.0)

/** Replay speed: median sample spacing, clamped to 50..1000 ms. */
fun replayIntervalMs(samples: List<SampleRecord>): Long {
    val diffs = samples.zipWithNext { a, b -> (b.ts - a.ts) * 1000.0 }
        .filter { it > 0.0 }
        .sorted()
    val median = if (diffs.isEmpty()) 200.0 else diffs[diffs.size / 2]
    return median.coerceIn(50.0, 1000.0).toLong()
}

fun formatTimestamp(epochSeconds: Double): String {
    val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    return fmt.format(Date((epochSeconds * 1000.0).toLong()))
}
