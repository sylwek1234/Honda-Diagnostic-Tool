package pl.hvfr.hondadtool.ui

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Smooth dashboard colour scales (pure ARGB ints — JVM-testable).
 *
 * Anchors are interpolated in HSV (hue) instead of RGB, so the transition is
 * a continuous instrument-style sweep instead of greyish RGB midpoints:
 *
 *  - coolant temperature (ECT °C): cyan when cold (≤ 10 °C) → green →
 *    yellow (70 °C) → orange → **red at 100 °C** → dark red (110 °C, the
 *    top of the temp bar) — the same palette as the RPM scale;
 *  - RPM: cyan at idle (0) → green → **yellow around 5000 rpm** → orange →
 *    **red around 10 000 rpm** → dark red at 12 000 (redline end).
 */
object GaugeColors {
    val ARGB_BLUE: Int = 0xFF2196F3.toInt()
    val ARGB_CYAN: Int = 0xFF00E5FF.toInt()
    val ARGB_YELLOW: Int = 0xFFFFD600.toInt()
    val ARGB_RED: Int = 0xFFFF3B30.toInt()
    val ARGB_DARK_RED: Int = 0xFFD50000.toInt()

    const val ECT_CYAN_C = 10.0     // cold engine — bottom of the temp bar
    const val ECT_YELLOW_C = 70.0
    const val ECT_RED_C = 100.0
    const val ECT_DARK_RED_C = 110.0 // top of the temp bar

    /** A colour at a position on a scale (`at` sorted ascending). */
    data class Stop(val at: Double, val argb: Int)

    private val TEMP_STOPS = listOf(
        Stop(ECT_CYAN_C, ARGB_CYAN),
        Stop(ECT_YELLOW_C, ARGB_YELLOW),
        Stop(ECT_RED_C, ARGB_RED),
        Stop(ECT_DARK_RED_C, ARGB_DARK_RED),
    )

    private val RPM_STOPS = listOf(
        Stop(0.0, ARGB_CYAN),
        Stop(DigitalRpm.YELLOW_RPM.toDouble(), ARGB_YELLOW),
        Stop(DigitalRpm.RED_RPM.toDouble(), ARGB_RED),
        Stop(DigitalRpm.MAX_RPM.toDouble(), ARGB_DARK_RED),
    )

    /** Coolant temperature colour: cyan → yellow 70 °C → red 100 °C → dark red 110 °C (clamped). */
    fun tempArgb(ectC: Double): Int = ramp(TEMP_STOPS, ectC)

    /** RPM colour: cyan → yellow ~5000 → red ~10000 → dark red 12000 (clamped). */
    fun rpmArgb(rpm: Float): Int = ramp(RPM_STOPS, rpm.toDouble())

    /** Piecewise smooth interpolation of [stops] at [x]; clamped outside the anchors. */
    internal fun ramp(stops: List<Stop>, x: Double): Int {
        if (x <= stops.first().at) return stops.first().argb
        if (x >= stops.last().at) return stops.last().argb
        for (i in 1 until stops.size) {
            val a = stops[i - 1]
            val b = stops[i]
            if (x <= b.at) {
                val t = ((x - a.at) / (b.at - a.at)).toFloat()
                return lerpHsv(a.argb, b.argb, t)
            }
        }
        return stops.last().argb
    }

    private fun rgbToHsv(argb: Int): FloatArray {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val d = max - min
        var h = when {
            d == 0f -> 0f
            max == r -> 60f * (((g - b) / d) % 6f)
            max == g -> 60f * (((b - r) / d) + 2f)
            else -> 60f * (((r - g) / d) + 4f)
        }
        if (h < 0f) h += 360f
        val s = if (max == 0f) 0f else d / max
        return floatArrayOf(h, s, max)
    }

    private fun hsvToArgb(h: Float, s: Float, v: Float): Int {
        val c = v * s
        val hh = (((h % 360f) + 360f) % 360f) / 60f
        val x = c * (1f - abs((hh % 2f) - 1f))
        val m = v - c
        val r1: Float
        val g1: Float
        val b1: Float
        when {
            hh < 1f -> { r1 = c; g1 = x; b1 = 0f }
            hh < 2f -> { r1 = x; g1 = c; b1 = 0f }
            hh < 3f -> { r1 = 0f; g1 = c; b1 = x }
            hh < 4f -> { r1 = 0f; g1 = x; b1 = c }
            hh < 5f -> { r1 = x; g1 = 0f; b1 = c }
            else -> { r1 = c; g1 = 0f; b1 = x }
        }
        fun ch(f: Float) = ((f + m) * 255f).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(r1) shl 16) or (ch(g1) shl 8) or ch(b1)
    }

    private fun lerpHsv(a: Int, b: Int, t: Float): Int {
        val ha = rgbToHsv(a)
        val hb = rgbToHsv(b)
        var dh = hb[0] - ha[0]
        if (dh > 180f) dh -= 360f
        if (dh < -180f) dh += 360f
        val h = ha[0] + dh * t
        val s = ha[1] + (hb[1] - ha[1]) * t
        val v = ha[2] + (hb[2] - ha[2]) * t
        return hsvToArgb(h, s, v)
    }
}
