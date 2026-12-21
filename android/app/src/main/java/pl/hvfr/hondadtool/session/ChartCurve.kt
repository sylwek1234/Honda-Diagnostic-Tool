package pl.hvfr.hondadtool.session

/** One point of a chart curve: sample index, value and whether a gap starts here. */
data class CurvePoint(
    val index: Int,
    val value: Double,
    val breakBefore: Boolean = false,
)

object ChartCurve {
    /** Default point budget for the curve drawn in the summary dialog. */
    const val MAX_POINTS = 320

    /**
     * Down-samples [values] (null or non-finite = gap, e.g. fuel while stopped)
     * to at most [maxPoints] points. Every bucket keeps its min and max sample
     * (so spikes such as peak RPM survive), null gaps become
     * [CurvePoint.breakBefore] on the next valid point and indices stay sorted.
     */
    fun decimate(values: List<Double?>, maxPoints: Int = MAX_POINTS): List<CurvePoint> {
        val n = values.size
        if (n == 0) return emptyList()
        fun valid(i: Int): Boolean = values[i]?.isFinite() == true
        val validCount = (0 until n).count { valid(it) }
        if (validCount == 0) return emptyList()
        if (n <= maxPoints) {
            val out = ArrayList<CurvePoint>(validCount)
            var prevValid = -1
            for (i in 0 until n) {
                val v = values[i]
                if (v == null || !v.isFinite()) continue
                out.add(CurvePoint(i, v, breakBefore = prevValid >= 0 && i > prevValid + 1))
                prevValid = i
            }
            return out
        }
        val prefix = IntArray(n + 1)
        for (i in 0 until n) prefix[i + 1] = prefix[i] + if (valid(i)) 1 else 0
        fun gapBetween(prevIdx: Int, curIdx: Int): Boolean {
            if (prevIdx < 0 || curIdx <= prevIdx + 1) return false
            val validInside = prefix[curIdx] - prefix[prevIdx + 1]
            return validInside < curIdx - prevIdx - 1
        }
        val buckets = maxOf(1, maxPoints / 2)
        val out = ArrayList<CurvePoint>(maxPoints + 2)
        var lastIdx = -1
        for (b in 0 until buckets) {
            val start = (b.toLong() * n / buckets).toInt()
            val end = (((b + 1).toLong() * n) / buckets).toInt().coerceAtMost(n)
            if (start >= end) continue
            var lo = -1
            var hi = -1
            for (i in start until end) {
                if (!valid(i)) continue
                val v = values[i]!!
                if (lo < 0 || v < values[lo]!!) lo = i
                if (hi < 0 || v > values[hi]!!) hi = i
            }
            if (lo < 0) continue
            val first = minOf(lo, hi)
            val second = maxOf(lo, hi)
            val picks = if (first == second) listOf(first) else listOf(first, second)
            for (idx in picks) {
                out.add(CurvePoint(idx, values[idx]!!, breakBefore = gapBetween(lastIdx, idx)))
                lastIdx = idx
            }
        }
        return out
    }
}

/** Builds per-metric time series from saved session samples (null = gap). */
object RideCurves {
    fun speed(samples: List<SampleRecord>): List<Double?> = samples.map { it.speed.toDouble() }

    fun rpm(samples: List<SampleRecord>): List<Double?> = samples.map { it.rpm.toDouble() }

    fun tps(samples: List<SampleRecord>): List<Double?> = samples.map { clampTps(it.tps) }

    /**
     * Instantaneous L/100 km while moving (> 1 km/h); stopped samples are gaps.
     * When [useL100] is false (session did not move) it returns fuel flow L/h.
     */
    fun fuel(samples: List<SampleRecord>, useL100: Boolean): List<Double?> = samples.map { s ->
        if (!s.fuel.isFinite()) null
        else if (useL100) {
            if (s.speed > RideSummaryCalc.MIN_CONSUMPTION_SPEED_KMH) s.fuel * 100.0 / s.speed else null
        } else {
            s.fuel
        }
    }

    /** Acceleration m/s² between consecutive samples; the first sample is a gap. */
    fun accel(samples: List<SampleRecord>): List<Double?> = samples.indices.map { i ->
        if (i == 0) null
        else {
            val a = samples[i - 1]
            val b = samples[i]
            val dt = b.ts - a.ts
            if (dt.isFinite() && dt > 0.0) (b.speed - a.speed) / 3.6 / dt else null
        }
    }
}
