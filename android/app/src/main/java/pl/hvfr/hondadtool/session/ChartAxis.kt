package pl.hvfr.hondadtool.session

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/** Value-axis geometry for the summary median charts (pure JVM). */
data class AxisScale(
    val min: Double,
    val max: Double,
    val step: Double,
    val ticks: List<Double>,
    val decimals: Int,
)

object ChartAxis {
    /** Nice rounded axis spanning [min]..[max] with about [targetTicks] intervals. */
    fun nice(min: Double, max: Double, targetTicks: Int = 5): AxisScale {
        var lo = if (min.isFinite()) min else 0.0
        var hi = if (max.isFinite()) max else 1.0
        if (hi < lo) {
            val t = lo
            lo = hi
            hi = t
        }
        if (hi - lo < 1e-9) {
            val pad = max(1.0, abs(lo) * 0.05)
            lo -= pad
            hi += pad
        }
        val target = max(1, targetTicks)
        val rawStep = (hi - lo) / target
        val magnitude = 10.0.pow(floor(log10(rawStep)))
        val norm = rawStep / magnitude
        val niceNorm = when {
            norm <= 1.0 -> 1.0
            norm <= 2.0 -> 2.0
            norm <= 2.5 -> 2.5
            norm <= 5.0 -> 5.0
            else -> 10.0
        }
        val step = niceNorm * magnitude
        val axisMin = floor(lo / step + 1e-9) * step
        val axisMax = ceil(hi / step - 1e-9) * step
        val count = max(1, ((axisMax - axisMin) / step).roundToInt())
        val ticks = (0..count).map { axisMin + it * step }
        var decimals = max(0, ceil(-log10(step) - 1e-9).toInt())
        val scaled = step * 10.0.pow(decimals)
        if (abs(scaled - scaled.roundToInt()) > 1e-6) decimals += 1
        return AxisScale(axisMin, axisMax, step, ticks, decimals)
    }

    /** Tick label rounded to the axis precision (e.g. `0`, `2.5`, `200`). */
    fun formatTick(value: Double, decimals: Int): String = "%.${decimals}f".format(value)

    private val TIME_STEPS = doubleArrayOf(
        1.0, 2.0, 5.0, 10.0, 15.0, 30.0, 60.0, 120.0, 300.0, 600.0, 900.0, 1800.0, 3600.0, 7200.0, 14400.0,
    )

    /** Evenly spaced time-axis ticks (seconds from the ride start) for [durationSec]. */
    fun timeTicks(durationSec: Double, targetTicks: Int = 4): List<Double> {
        if (!durationSec.isFinite() || durationSec <= 0.0) return listOf(0.0)
        val target = max(1, targetTicks)
        var step = TIME_STEPS.last()
        for (c in TIME_STEPS) {
            if (durationSec / c <= target + 1e-9) {
                step = c
                break
            }
        }
        val out = ArrayList<Double>()
        var t = 0.0
        while (t <= durationSec + 1e-9 && out.size < 64) {
            out.add(t)
            t += step
        }
        return out
    }
}
