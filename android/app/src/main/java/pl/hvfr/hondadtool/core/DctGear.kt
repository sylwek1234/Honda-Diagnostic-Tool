package pl.hvfr.hondadtool.core

/**
 * DCT (dual clutch transmission) gear estimation from RPM and speed.
 *
 * The 38770-MGH (VFR1200X Crosstourer) does NOT report the engaged gear on
 * the K-Line: table 0xD1 byte[2] stays 0x00 in every mode (D/S/MT — verified
 * with three riding logs, 2026-12-26). Like the aftermarket GIpro DS, the
 * gear is derived from the rpm/speed ratio: each gear is a fixed
 * rpm-per-km/h constant, measured from 3460 riding samples (decel/steady
 * only, clutch fully engaged):
 *
 *   1st ~91.0, 2nd ~68.7, 3rd ~52.5, 4th ~44.2, 5th ~38.7, 6th ~35.2
 *
 * Samples falling between clusters (shift transitions, clutch slip) return
 * null, so the caller keeps the previous gear instead of flickering.
 *
 * Pure logic — unit-tested in DctGearTest.
 */
object DctGear {
    /** rpm per km/h per gear, 1st..6th (VFR1200X Crosstourer, measured). */
    val RATIOS = doubleArrayOf(91.0, 68.7, 52.5, 44.2, 38.7, 35.2)

    /** Below this speed the ratio is unreliable (clutch creep / standing). */
    const val MIN_SPEED_KMH = 8

    /** Below this rpm the engine is stopped / cranking. */
    const val MIN_RPM = 900

    /** Max distance from a cluster centre before the sample is discarded. */
    const val MAX_CLUSTER_DISTANCE = 4.5

    /**
     * 1st gear engages through a slipping clutch at low speed, so the ratio
     * inflates well above the cluster centre (measured 87-118 rpm/km/h while
     * moving, up to ~200 during creep). No other gear reaches that high, so
     * everything above the 2nd-gear slip ceiling (~76) is 1st.
     */
    const val FIRST_SLIP_MIN_RATIO = 80.0

    /**
     * Gear 1..6 for an rpm/speed sample, or null when undeterminable.
     * null means "between gears / clutch slip" — the caller should KEEP the
     * previously shown gear instead of flashing neutral.
     */
    fun gearFor(rpm: Int, speedKmh: Int): Int? {
        if (speedKmh < MIN_SPEED_KMH || rpm < MIN_RPM) return null
        val ratio = rpm.toDouble() / speedKmh
        if (ratio >= FIRST_SLIP_MIN_RATIO) return 1
        var best = -1
        var bestDist = Double.MAX_VALUE
        for (i in RATIOS.indices) {
            val d = Math.abs(RATIOS[i] - ratio)
            if (d < bestDist) {
                bestDist = d
                best = i
            }
        }
        if (best < 0 || bestDist > MAX_CLUSTER_DISTANCE) return null
        return best + 1
    }
}
