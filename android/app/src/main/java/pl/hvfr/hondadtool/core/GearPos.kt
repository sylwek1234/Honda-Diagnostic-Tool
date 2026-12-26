package pl.hvfr.hondadtool.core

import kotlin.math.abs

/**
 * Gear-position decoding for table 0xD1 (6 bytes), byte[2].
 *
 * Discovered 2026-12-24 by A/B table scans on a real VFR800F (RC79):
 * the byte takes a distinct value per shift-drum position —
 * 01 = 1st, 03 = 2nd, 06 = 3rd, 05 = 4th, 02 = 5th, 04 = 6th, 07 = neutral.
 * (Values are a permuted 7-wire gear-sensor encoding, not sequential.)
 *
 * Pure data/logic — no Android or Compose imports, unit-testable.
 */
object GearPos {
    const val NEUTRAL_BYTE = 7

    /** gear byte (byte[2] of 0xD1) -> gear number 1..6 (null = unknown byte). */
    private val BYTE_TO_GEAR = mapOf(1 to 1, 3 to 2, 6 to 3, 5 to 4, 2 to 5, 4 to 6)

    /**
     * Display label for a gear byte: "N" for neutral, "1".."6" for gears,
     * null for unknown/no data (caller shows a dash).
     */
    fun label(gearByte: Int?): String? = when (gearByte) {
        null -> null
        NEUTRAL_BYTE -> "N"
        else -> BYTE_TO_GEAR[gearByte]?.toString()
    }

    /** Gear number 1..6, 0 = neutral, null for unknown bytes. */
    fun number(gearByte: Int?): Int? = when (gearByte) {
        null -> null
        NEUTRAL_BYTE -> 0
        else -> BYTE_TO_GEAR[gearByte]
    }

    /** Inverse of [number]: gear 1..6 -> raw byte code, 0 -> neutral byte. */
    fun byteForGear(gear: Int): Int? = when (gear) {
        0 -> NEUTRAL_BYTE
        in 1..6 -> BYTE_TO_GEAR.entries.firstOrNull { it.value == gear }?.key
        else -> null
    }

    /** How long a non-adjacent reading must persist before it is accepted (ms). */
    const val JUMP_HOLD_MS = 2500L

    /**
     * Display filter for the noisy gear-sensor byte (table 0xD1, byte[2]).
     *
     * While the shift drum sits between detents (engine off, gear not fully
     * engaged — 2026-12-25 logs) the sensor contacts report transient codes
     * that look like a DIFFERENT gear (e.g. 0x06 = "3" while actually shifting
     * 1 -> 2, giving a 1 -> 3 -> 2 jump on screen) and 0x00 (all contacts
     * open, shown as "—"). Physically the drum order is
     * 1 - N - 2 - 3 - 4 - 5 - 6, so a real shift moves by at most one step;
     * a direct 1 <-> 2 change is also allowed (neutral passes too fast to be
     * sampled on a real shift).
     *
     *  - invalid byte (0x00 / unknown) -> ignored, the last gear stays;
     *  - adjacent position -> accepted immediately;
     *  - jump of 2+ positions -> held while transient; only a reading that
     *    stays unchanged for [holdMs] is accepted, and the display then walks
     *    toward it one gear per sample, so it never skips a gear.
     *
     * Pure logic — unit-tested (GearFilterTest); caller passes a monotonic ms clock.
     */
    class GearFilter(private val holdMs: Long = JUMP_HOLD_MS) {
        private var current: Int? = null
        private var candidate: Int? = null
        private var candidateSince = 0L
        private var target: Int? = null

        /** Feed one raw byte[2] reading; returns the gear byte to display (null = none yet). */
        fun offer(raw: Int, nowMs: Long): Int? {
            val idx = ORDER.indexOf(raw)
            if (idx < 0) return current
            val cur = current ?: run {
                current = raw
                return raw
            }
            val curIdx = ORDER.indexOf(cur)
            if (idx == curIdx) {
                candidate = null
                target = null
                return cur
            }
            if (abs(idx - curIdx) == 1 || directFirstSecond(cur, raw)) {
                current = raw
                candidate = null
                target = null
                return raw
            }
            if (target == raw) {
                stepToward(raw)
                return current
            }
            if (candidate == raw) {
                if (nowMs - candidateSince >= holdMs) {
                    candidate = null
                    target = raw
                    stepToward(raw)
                }
            } else {
                candidate = raw
                candidateSince = nowMs
            }
            return current
        }

        private fun stepToward(raw: Int) {
            val cur = current ?: return
            val ci = ORDER.indexOf(cur)
            val ti = ORDER.indexOf(raw)
            if (ci == ti) {
                target = null
                return
            }
            current = ORDER[ci + if (ti > ci) 1 else -1]
            if (current == raw) target = null
        }

        private fun directFirstSecond(a: Int, b: Int): Boolean =
            (a == 0x01 && b == 0x03) || (a == 0x03 && b == 0x01)

        private companion object {
            // Physical shift-drum order: 1st, neutral, 2nd, 3rd, 4th, 5th, 6th.
            val ORDER = intArrayOf(0x01, 0x07, 0x03, 0x06, 0x05, 0x02, 0x04)
        }
    }
}
