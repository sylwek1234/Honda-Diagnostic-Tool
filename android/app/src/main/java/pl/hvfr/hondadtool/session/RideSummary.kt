package pl.hvfr.hondadtool.session

/**
 * Ride statistics computed from the recorded samples of one session.
 * All values are in metric units: km/h, km, L/h, L/100 km, %, m/s².
 */
data class RideSummary(
    val sampleCount: Int,
    val durationSec: Double,
    val distanceKm: Double,
    val avgSpeedKmh: Double,
    val maxSpeedKmh: Int,
    val avgFuelLh: Double,
    val maxFuelLh: Double,
    val avgFuelL100: Double?,      // null when the bike did not cover enough distance
    val maxFuelL100: Double?,      // null when no moving sample exists
    val avgTps: Double,
    val maxTps: Double,
    val maxAccelMs2: Double,
    // -- added in 0.9.107: RPM summary + median charts ----------------------
    val avgRpm: Double = 0.0,
    val maxRpm: Int = 0,
    val medianSpeedKmh: Double = 0.0,
    val medianRpm: Double = 0.0,
    val medianFuelLh: Double = 0.0,
    val medianFuelL100: Double? = null,  // null -> chart/median shown in L/h
    val medianTps: Double = 0.0,
    val medianAccelMs2: Double = 0.0,
    val charts: RideCharts = RideCharts(),
)

/** Five-number spread (+ mean) of one sample series, used by the median charts. */
data class MetricSpread(
    val min: Double = 0.0,
    val q1: Double = 0.0,
    val median: Double = 0.0,
    val q3: Double = 0.0,
    val max: Double = 0.0,
    val avg: Double = 0.0,
)

/** Distributions shown as horizontal median charts in the session summary. */
data class RideCharts(
    val speedKmh: MetricSpread = MetricSpread(),
    val rpm: MetricSpread = MetricSpread(),
    val fuel: MetricSpread = MetricSpread(),
    val tps: MetricSpread = MetricSpread(),
    val accelMs2: MetricSpread = MetricSpread(),
)

object RideSummaryCalc {
    /** Below this distance an L/100 km average is meaningless (falls back to L/h). */
    const val MIN_DISTANCE_KM = 0.01
    /** Instantaneous L/100 km is shown only while actually moving (> 1 km/h). */
    const val MIN_CONSUMPTION_SPEED_KMH = 1

    /** Median (second quartile); ignores non-finite values, returns 0 when empty. */
    fun median(values: List<Double>): Double {
        val s = values.filter { it.isFinite() }.sorted()
        if (s.isEmpty()) return 0.0
        val mid = s.size / 2
        return if (s.size % 2 == 1) s[mid] else (s[mid - 1] + s[mid]) / 2.0
    }

    /** Min, Q1, median, Q3, max (linear interpolation) and mean of a sample series. */
    fun spread(values: List<Double>): MetricSpread {
        val s = values.filter { it.isFinite() }.sorted()
        if (s.isEmpty()) return MetricSpread()
        fun pct(p: Double): Double {
            val pos = (s.size - 1) * p
            val lo = kotlin.math.floor(pos).toInt()
            val hi = kotlin.math.ceil(pos).toInt()
            return s[lo] + (s[hi] - s[lo]) * (pos - lo)
        }
        return MetricSpread(
            min = s.first(),
            q1 = pct(0.25),
            median = median(s),
            q3 = pct(0.75),
            max = s.last(),
            avg = s.average(),
        )
    }

    fun compute(samples: List<SampleRecord>): RideSummary {
        val n = samples.size
        if (n == 0) {
            return RideSummary(0, 0.0, 0.0, 0.0, 0, 0.0, 0.0, null, null, 0.0, 0.0, 0.0)
        }

        var duration = 0.0
        var distance = 0.0
        var fuelLiters = 0.0
        var maxAccel = 0.0
        var maxSpeed = 0
        var maxRpm = 0
        var maxFuelLh = 0.0
        var maxTps = 0.0
        var maxFuelL100: Double? = null
        var sumSpeed = 0.0
        var sumRpm = 0.0
        var sumFuelLh = 0.0
        var sumTps = 0.0

        val speeds = ArrayList<Double>(n)
        val rpms = ArrayList<Double>(n)
        val fuels = ArrayList<Double>(n)
        val tpsList = ArrayList<Double>(n)
        val fuel100 = ArrayList<Double>(n)
        val accels = ArrayList<Double>(n)

        for (s in samples) {
            val tps = clampTps(s.tps)
            maxSpeed = maxOf(maxSpeed, s.speed)
            maxRpm = maxOf(maxRpm, s.rpm)
            maxFuelLh = maxOf(maxFuelLh, s.fuel)
            maxTps = maxOf(maxTps, tps)
            sumSpeed += s.speed
            sumRpm += s.rpm
            sumFuelLh += s.fuel
            sumTps += tps
            speeds.add(s.speed.toDouble())
            rpms.add(s.rpm.toDouble())
            fuels.add(s.fuel)
            tpsList.add(tps)
            if (s.speed > MIN_CONSUMPTION_SPEED_KMH && s.fuel.isFinite()) {
                val l100 = s.fuel * 100.0 / s.speed
                fuel100.add(l100)
                maxFuelL100 = if (maxFuelL100 == null) l100 else maxOf(maxFuelL100, l100)
            }
        }

        for (i in 1 until n) {
            val a = samples[i - 1]
            val b = samples[i]
            val dt = b.ts - a.ts
            if (!dt.isFinite() || dt <= 0.0) continue
            duration += dt
            // trapezoidal integration of speed (km/h -> km) and fuel flow (L/h -> L)
            distance += (a.speed + b.speed) / 2.0 * dt / 3600.0
            fuelLiters += (a.fuel + b.fuel) / 2.0 * dt / 3600.0
            val accel = (b.speed - a.speed) / 3.6 / dt
            accels.add(accel)
            if (accel > maxAccel) maxAccel = accel
        }

        val avgSpeed = if (duration > 0.0) distance / (duration / 3600.0) else sumSpeed / n
        val avgFuelLh = if (duration > 0.0) fuelLiters / (duration / 3600.0) else sumFuelLh / n
        val avgFuelL100 = if (distance >= MIN_DISTANCE_KM) fuelLiters / distance * 100.0 else null
        // fuel chart: L/100 km while moving, otherwise L/h flow
        val fuelSpread = if (fuel100.isNotEmpty()) spread(fuel100) else spread(fuels)

        return RideSummary(
            sampleCount = n,
            durationSec = duration,
            distanceKm = distance,
            avgSpeedKmh = avgSpeed,
            maxSpeedKmh = maxSpeed,
            avgFuelLh = avgFuelLh,
            maxFuelLh = maxFuelLh,
            avgFuelL100 = avgFuelL100,
            maxFuelL100 = maxFuelL100,
            avgTps = sumTps / n,
            maxTps = maxTps,
            maxAccelMs2 = maxAccel,
            avgRpm = sumRpm / n,
            maxRpm = maxRpm,
            medianSpeedKmh = median(speeds),
            medianRpm = median(rpms),
            medianFuelLh = median(fuels),
            medianFuelL100 = if (fuel100.isNotEmpty()) fuelSpread.median else null,
            medianTps = median(tpsList),
            medianAccelMs2 = median(accels),
            charts = RideCharts(
                speedKmh = spread(speeds),
                rpm = spread(rpms),
                fuel = fuelSpread,
                tps = spread(tpsList),
                accelMs2 = spread(accels),
            ),
        )
    }
}

/**
 * Formats a summary/chart metric with fixed decimals and an optional unit.
 * The unit is appended as plain text, so units such as "%" can never be
 * interpreted as a format specifier.
 */
fun formatMetricValue(value: Double, decimals: Int, unit: String = ""): String {
    if (!value.isFinite()) return "—"
    val num = "%.${decimals}f".format(value)
    return if (unit.isEmpty()) num else "$num $unit"
}

/** Compact duration label: `M:SS` under an hour, `H:MM:SS` otherwise. */
fun formatRideDuration(seconds: Double): String {
    val total = maxOf(0L, seconds.toLong())
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
