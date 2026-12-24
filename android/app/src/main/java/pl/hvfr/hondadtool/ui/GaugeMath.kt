package pl.hvfr.hondadtool.ui

import pl.hvfr.hondadtool.session.SampleRecord
import pl.hvfr.hondadtool.session.TripStats

/**
 * Pure math for the gauge renderings (cockpit arcs, bars, numbers).
 * Fractions are always clamped to 0..1 so a bogus sample can never
 * over/under-shoot the drawing; texts are plain integers matching the
 * chart axis precision.
 *
 * Ranges mirror the chart axes (LiveMetric.RPM.yMax = 12 000, SPEED 200).
 */
object GaugeMath {
    const val RPM_MAX = 12000f
    const val SPEED_MAX = 200f

    fun rpmFraction(rpm: Int): Float = (rpm / RPM_MAX).coerceIn(0f, 1f)
    fun speedFraction(speed: Int): Float = (speed / SPEED_MAX).coerceIn(0f, 1f)

    fun rpmText(rpm: Int): String = rpm.coerceAtLeast(0).toString()
    fun speedText(speed: Int): String = speed.coerceAtLeast(0).toString()
    /** Dashboard speed: zero / no sample is shown as "0", never as a dash. */
    fun speedText(speed: Int?): String = speed?.let { speedText(it) } ?: "0"

    /**
     * Instantaneous acceleration (m/s²) over a sliding ~[windowSec] window:
     * the newest session sample vs the newest sample at least [windowSec]
     * older. A window (instead of consecutive samples) keeps the readout
     * calm — the ECU speed steps 1 km/h, which alone is ~1.9 m/s² at a
     * 150 ms sample rate. Null while the session is younger than the window
     * or a pause / replay seek (span > [maxGapSec], like [TripStats.MAX_DT])
     * makes the quotient meaningless.
     */
    fun accelMs2(
        samples: List<SampleRecord>,
        windowSec: Double = 2.0,
        maxGapSec: Double = 10.0,
    ): Float? {
        if (samples.size < 2) return null
        val cur = samples.last()
        var lastTs = cur.ts
        for (i in samples.size - 2 downTo 0) {
            val s = samples[i]
            if (lastTs - s.ts > maxGapSec || cur.ts - s.ts > maxGapSec) return null
            lastTs = s.ts
            if (cur.ts - s.ts >= windowSec) {
                return ((cur.speed - s.speed) / 3.6 / (cur.ts - s.ts)).toFloat()
            }
        }
        return null
    }
}
