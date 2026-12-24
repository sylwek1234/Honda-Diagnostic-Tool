package pl.hvfr.hondadtool.ui

import kotlin.math.floor

/**
 * Vertical coolant-temperature bar of the "Cyfrowy" dashboard: 11 segments
 * from 10 °C up to 110 °C (each segment = 10 °C, filled from the bottom).
 * Pure logic (JVM-testable); colours reuse the smooth [GaugeColors.tempArgb]
 * scale — the same palette as the RPM bar (cyan cold → yellow 70 °C →
 * red 100 °C → dark red 110 °C).
 */
object TempBar {
    const val SEGMENTS = 11
    const val MAX_C = 110.0
    const val STEP_C = MAX_C / SEGMENTS   // 10 °C per segment

    /** Number of lit segments (0..11) for a coolant temperature in °C. */
    fun litCount(ectC: Double?): Int {
        if (ectC == null || ectC.isNaN()) return 0
        return floor(ectC / STEP_C).toInt().coerceIn(0, SEGMENTS)
    }

    /** Temperature represented by segment [index] (0 = bottom 10 °C, 10 = top 110 °C). */
    fun segmentTempC(index: Int): Double = (index + 1) * STEP_C

    /** Colour (ARGB) of the lit segment [index]. */
    fun segmentArgb(index: Int): Int = GaugeColors.tempArgb(segmentTempC(index))

    /**
     * Colour (ARGB) of the currently **topmost lit segment** for a coolant
     * temperature [ectC] — the numeric value under the bar uses it, so the
     * readout matches the bar exactly (changes in 10 °C steps, not on the
     * smooth scale). Null only when no sample is known; below 10 °C (nothing
     * lit yet) it is the cold blue of segment 0.
     */
    fun topSegmentArgb(ectC: Double?): Int? =
        if (ectC == null || ectC.isNaN()) null else segmentArgb(maxOf(litCount(ectC) - 1, 0))
}
