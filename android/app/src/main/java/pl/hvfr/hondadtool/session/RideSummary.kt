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
)

object RideSummaryCalc {
    /** Below this distance an L/100 km average is meaningless (falls back to L/h). */
    const val MIN_DISTANCE_KM = 0.01
    /** Instantaneous L/100 km is shown only while actually moving (> 1 km/h). */
    const val MIN_CONSUMPTION_SPEED_KMH = 1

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
        var maxFuelLh = 0.0
        var maxTps = 0.0
        var maxFuelL100: Double? = null
        var sumSpeed = 0.0
        var sumFuelLh = 0.0
        var sumTps = 0.0

        for (s in samples) {
            val tps = clampTps(s.tps)
            maxSpeed = maxOf(maxSpeed, s.speed)
            maxFuelLh = maxOf(maxFuelLh, s.fuel)
            maxTps = maxOf(maxTps, tps)
            sumSpeed += s.speed
            sumFuelLh += s.fuel
            sumTps += tps
            if (s.speed > MIN_CONSUMPTION_SPEED_KMH && s.fuel.isFinite()) {
                val l100 = s.fuel * 100.0 / s.speed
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
            if (accel > maxAccel) maxAccel = accel
        }

        val avgSpeed = if (duration > 0.0) distance / (duration / 3600.0) else sumSpeed / n
        val avgFuelLh = if (duration > 0.0) fuelLiters / (duration / 3600.0) else sumFuelLh / n
        val avgFuelL100 = if (distance >= MIN_DISTANCE_KM) fuelLiters / distance * 100.0 else null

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
        )
    }
}

/** Compact duration label: `M:SS` under an hour, `H:MM:SS` otherwise. */
fun formatRideDuration(seconds: Double): String {
    val total = maxOf(0L, seconds.toLong())
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
