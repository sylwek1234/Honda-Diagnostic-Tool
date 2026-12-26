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
 * keep their saved decoded samples, but the saved gear bytes are still run
 * through the gear filter — sessions recorded BEFORE the filter existed
 * (0.9.157 and earlier) carry raw transient 0xD1 bytes that would otherwise
 * replay the very 1 -> 3 -> 2 jumps the live view no longer shows.
 *
 * Pure JVM — unit-tested in SessionRawTest.
 */
object SessionRebuild {
    /** Returns a copy of [session] with samples rebuilt from raw payloads when available. */
    fun rebuild(session: SavedSession): SavedSession {
        val samples = samplesFromRaw(session)
        if (samples !== session.samples) return session.copy(samples = samples)
        // Legacy fallback: filter the gear bytes already stored in the samples.
        val filtered = filterSavedGear(session.samples)
        return if (filtered === session.samples) session else session.copy(samples = filtered)
    }

    /**
     * Runs the gear bytes stored in the samples through [GearPos.GearFilter]
     * (legacy recordings saved the RAW byte[2] of 0xD1). Sequences that were
     * already filtered when recorded are stable under re-filtering, so
     * 0.9.158+ sessions come through unchanged.
     */
    private fun filterSavedGear(samples: List<SampleRecord>): List<SampleRecord> {
        if (samples.none { it.gear != null }) return samples
        val filter = GearPos.GearFilter()
        var current: Int? = null
        var changed = false
        val out = samples.map { s ->
            s.gear?.let { current = filter.offer(it, (s.ts * 1000.0).roundToLong()) }
            if (current != s.gear) {
                changed = true
                s.copy(gear = current)
            } else {
                s
            }
        }
        return if (changed) out else samples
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

        // 38770-MGH (0x16/0x66, DCT): table 0xD1 carries no gear byte — the
        // gear values saved in the samples were COMPUTED from rpm/speed at
        // record time, so the rebuild keeps them instead of filtering 0xD1.
        val isMgh = liveByTs.values.any { it.first == 0x16 || it.first == 0x66 }

        val hasRawGear = gearByTs.isNotEmpty() && !isMgh
        val gearFilter = GearPos.GearFilter()
        var filteredGear: Int? = null
        return session.samples.map { s ->
            gearByTs[s.ts]?.let { rawGear ->
                filteredGear = gearFilter.offer(rawGear, (s.ts * 1000.0).roundToLong())
            }
            val raw = liveByTs[s.ts]
            if (raw == null) {
                if (hasRawGear) s.copy(gear = filteredGear) else s
            } else if (isMgh) {
                s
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
