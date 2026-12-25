package pl.hvfr.hondadtool.session

import pl.hvfr.hondadtool.core.Decode
import pl.hvfr.hondadtool.core.GearPos
import pl.hvfr.hondadtool.core.HondaEcu
import kotlin.math.roundToLong

/**
 * Rebuilds replay samples from the raw ECU payloads stored in a session.
 *
 * Recording keeps every raw table payload (live table, 0xD1 gear, rotating
 * unknown tables) next to the decoded sample cache. During replay the display
 * data is derived again from those raw payloads: decoding, TPS clamp and the
 * gear filter all run here, so replay matches the current processing rules
 * (and old sessions are re-processed too).
 *
 * Sessions without raw payloads (old Android recordings, Windows .hvfr files)
 * keep their saved decoded samples unchanged.
 *
 * Pure JVM — unit-tested in SessionRawTest.
 */
object SessionRebuild {
    /** Returns a copy of [session] with samples rebuilt from raw payloads when available. */
    fun rebuild(session: SavedSession): SavedSession {
        val samples = samplesFromRaw(session)
        return if (samples === session.samples) session else session.copy(samples = samples)
    }

    fun samplesFromRaw(session: SavedSession): List<SampleRecord> {
        if (session.rawTables.isEmpty() || session.samples.isEmpty()) return session.samples

        val liveByTs = HashMap<Double, Pair<Int, ByteArray>>()
        val gearByTs = HashMap<Double, Int>()
        for (r in session.rawTables) {
            if (!r.ts.isFinite()) continue
            val bytes = parseHexPayload(r.payload) ?: continue
            val expected = Decode.LIVE_PAYLOAD_SIZES[r.tableId]
            if (expected != null && bytes.size == expected) {
                liveByTs.putIfAbsent(r.ts, r.tableId to bytes)
            } else if (r.tableId == HondaEcu.GEAR_TABLE && bytes.size == 6) {
                gearByTs[r.ts] = bytes[2].toInt() and 0xFF
            }
        }
        // No live-table raw data -> nothing to re-decode, keep legacy samples.
        if (liveByTs.isEmpty()) return session.samples

        val hasRawGear = gearByTs.isNotEmpty()
        val gearFilter = GearPos.GearFilter()
        var filteredGear: Int? = null
        return session.samples.map { s ->
            gearByTs[s.ts]?.let { rawGear ->
                filteredGear = gearFilter.offer(rawGear, (s.ts * 1000.0).roundToLong())
            }
            val raw = liveByTs[s.ts]
            if (raw == null) {
                if (hasRawGear) s.copy(gear = filteredGear) else s
            } else {
                val d = Decode.decodeLive(raw.first, raw.second)
                SampleRecord(
                    ts = s.ts,
                    rpm = (d["rpm"] ?: 0.0).toInt(),
                    ect = d["ect_c"] ?: 0.0,
                    tps = clampTps(d["throttle_pct"] ?: 0.0),
                    map = (d["map_mbar"] ?: 0.0).toInt(),
                    bat = d["battery_v"] ?: 0.0,
                    speed = (d["speed_kmh"] ?: 0.0).toInt(),
                    inj = d["injector_ms"] ?: 0.0,
                    ign = d["ignition_deg"] ?: 0.0,
                    iat = d["iat_c"] ?: 0.0,
                    fuel = d["fuel_lh"] ?: 0.0,
                    gear = if (hasRawGear) filteredGear else s.gear,
                )
            }
        }
    }
}
