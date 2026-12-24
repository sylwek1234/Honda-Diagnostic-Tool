package pl.hvfr.hondadtool.ui

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * Smoothed speed readout for the cockpit dashboards.
 *
 * The ECU speed value is an integer and the live loop samples it several
 * times per second, so the raw readout flickers (61, 62, 61, 62...).
 *
 *  - An exponential moving average (time constant [tauSec]) filters the
 *    sample jitter — fast: ~90 % of a real step is reached within ~0.8 s.
 *  - The shown integer only changes when the filtered value is at least
 *    [hysteresisKmh] away from it, so rounding no longer flaps around x.5.
 *  - The first sample, a gap longer than [snapGapSec] (pause, replay seek,
 *    reconnect) or a backward timestamp snap straight to the raw value.
 */
class SpeedSmoother(
    private val tauSec: Double = 0.35,
    private val hysteresisKmh: Double = 0.75,
    private val snapGapSec: Double = 1.0,
) {
    /** Filtered speed (km/h, fractional); null before the first sample. */
    var smoothed: Double? = null
        private set

    /** Speed currently shown on the gauge (km/h). */
    var shown: Int? = null
        private set

    private var lastTs: Double? = null

    fun reset() {
        smoothed = null
        shown = null
        lastTs = null
    }

    /** Feed one raw sample; returns the speed to display after this sample. */
    fun push(rawKmh: Int, tsSec: Double): Int {
        val raw = rawKmh.coerceAtLeast(0).toDouble()
        val last = lastTs
        val prev = smoothed
        val prevShown = shown
        lastTs = tsSec
        if (raw <= 0.0) {
            // Standstill is a hard fact: 0 km/h shows immediately — the EMA +
            // hysteresis tail would otherwise leave 1 km/h on the gauge after
            // stopping (seen at the end of a replayed session).
            smoothed = 0.0
            shown = 0
            return 0
        }
        if (prev == null || prevShown == null || last == null) {
            smoothed = raw
            shown = raw.roundToInt()
            return shown!!
        }
        val dt = tsSec - last
        if (dt.isNaN() || dt < 0.0 || dt > snapGapSec) {
            smoothed = raw
            shown = raw.roundToInt()
            return shown!!
        }
        if (dt > 0.0) {
            val alpha = 1.0 - exp(-dt / tauSec)
            smoothed = prev + (raw - prev) * alpha
        }
        val value = smoothed!!
        val cand = value.roundToInt()
        if (cand != prevShown && abs(value - prevShown) >= hysteresisKmh) {
            shown = cand
        }
        return shown!!
    }
}
