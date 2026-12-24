package pl.hvfr.hondadtool.session

/**
 * Trip-computer statistics derived from the timestamped session samples
 * (used by the "Cyfrowy" cockpit: DYSTANS / ŚREDNIA PRĘDKOŚĆ).
 *
 *  - distance   = Σ speed·dt (trapezoidal, km/h × hours -> km)
 *  - avg speed  = distance / elapsed time (moving + stops)
 *  - avg flow   = Σ fuel·dt / elapsed time (L/h, shown while standing still)
 *  - L/100 km   = 100 · Σ fuel·dt / distance (null only when the distance is zero)
 *
 * The dashboards pick the unit with [fuelReadout]: L/100 km whenever the bike
 * is moving (speed > 0), L/h at standstill.
 *
 * Gaps between samples are clamped to [MAX_DT] seconds so a pause between
 * checkpoints or a replay seek never inflates the counters; out-of-order
 * timestamps count as 0.
 */
object TripStats {

    const val MAX_DT = 10.0

    data class Result(
        val distanceKm: Double,
        val avgSpeedKmh: Double,
        val fuelL100: Double?,
        val avgFuelLh: Double,
    )

    /** Formatted dashboard fuel readout (number + unit, e.g. "5.4" / "L/100"). */
    data class FuelReadout(val value: String, val unit: String)

    fun compute(samples: List<SampleRecord>): Result? {
        if (samples.size < 2) return null
        var dist = 0.0
        var litres = 0.0
        var durS = 0.0
        for (i in 1 until samples.size) {
            val prev = samples[i - 1]
            val cur = samples[i]
            val dt = (cur.ts - prev.ts).coerceIn(0.0, MAX_DT)
            if (dt == 0.0) continue
            val h = dt / 3600.0
            dist += (prev.speed + cur.speed) * 0.5 * h
            litres += (prev.fuel + cur.fuel) * 0.5 * h
            durS += dt
        }
        if (durS <= 0.0) return null
        val durH = durS / 3600.0
        val avg = dist / durH
        val l100 = if (dist > 0.0) 100.0 * litres / dist else null
        return Result(dist, avg, l100, litres / durH)
    }

    /**
     * Dashboard fuel readout: **L/100 km whenever the bike is moving**
     * ([speedKmh] > 0), **L/h at standstill**. The averages come from the
     * recorded samples; before the first interval exists it falls back to the
     * current flow ([instantFuelLh] at [speedKmh]). Null when nothing is known.
     */
    fun fuelReadout(stats: Result?, speedKmh: Int, instantFuelLh: Double?): FuelReadout? {
        if (speedKmh > 0) {
            val l100 = stats?.fuelL100 ?: instantFuelLh?.let { 100.0 * it / speedKmh } ?: return null
            val text = if (l100 >= 100.0) "%.0f".format(l100) else "%.1f".format(l100)
            return FuelReadout(text, "L/100")
        }
        val lh = stats?.avgFuelLh ?: instantFuelLh ?: return null
        return FuelReadout("%.1f".format(lh), "L/h")
    }
}
