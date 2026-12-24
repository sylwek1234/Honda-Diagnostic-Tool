package pl.hvfr.hondadtool.core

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
}
