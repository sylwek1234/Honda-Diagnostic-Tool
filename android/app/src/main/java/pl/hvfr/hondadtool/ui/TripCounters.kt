package pl.hvfr.hondadtool.ui

import pl.hvfr.hondadtool.session.SampleRecord

/** Trip-computer counters on the "Cyfrowy" dashboard that can be zeroed by tapping. */
enum class TripCounter { DISTANCE, AVG_SPEED, FUEL }

/**
 * Per-counter zeroing marks: the timestamp (sample ts, seconds) from which a
 * counter is counted anew. `null` = counted from the start of the session.
 * Pure immutable state (JVM-testable); a live/replay session change clears it.
 */
data class TripResets(
    val distanceFromTs: Double? = null,
    val avgSpeedFromTs: Double? = null,
    val fuelFromTs: Double? = null,
) {
    fun fromTs(counter: TripCounter): Double? = when (counter) {
        TripCounter.DISTANCE -> distanceFromTs
        TripCounter.AVG_SPEED -> avgSpeedFromTs
        TripCounter.FUEL -> fuelFromTs
    }

    fun active(counter: TripCounter): Boolean = fromTs(counter) != null

    /** New state with [counter] zeroed at sample timestamp [atTs]. */
    fun reset(counter: TripCounter, atTs: Double): TripResets = when (counter) {
        TripCounter.DISTANCE -> copy(distanceFromTs = atTs)
        TripCounter.AVG_SPEED -> copy(avgSpeedFromTs = atTs)
        TripCounter.FUEL -> copy(fuelFromTs = atTs)
    }

    companion object {
        val NONE = TripResets()
    }
}

/** Samples at/after the zeroing timestamp (all samples when [fromTs] is null). */
fun List<SampleRecord>.since(fromTs: Double?): List<SampleRecord> =
    if (fromTs == null) this else dropWhile { it.ts < fromTs }

/**
 * Hit-test of the bottom row in the 960×440 dashboard design space (four
 * evenly spaced columns since the clock tile in 0.9.170):
 * DYSTANS (x 40..242) | ŚREDNIA PRĘDKOŚĆ (242..445) | ŚREDNIE SPALANIE
 * (445..647) | GODZINA/DATA/CZAS (647..850), all in the y 340..440 strip
 * under the divider; to the right sits the ride-summary button
 * ([summaryButtonAt]).
 */
fun tripCounterAt(x: Float, y: Float): TripCounter? {
    if (y < 340f || y > 440f) return null
    return when {
        x >= 40f && x < 242f -> TripCounter.DISTANCE
        x >= 242f && x < 445f -> TripCounter.AVG_SPEED
        x >= 445f && x <= 647f -> TripCounter.FUEL
        else -> null
    }
}

/**
 * Clock tile zone (GODZINA / DATA / CZAS PRZEJAZDU, tap cycles the mode):
 * the 4th column of the bottom row.
 */
fun cockpitClockAt(x: Float, y: Float): Boolean =
    x >= 645f && x <= 855f && y >= 340f && y <= 440f

/**
 * Ride-summary button zone: the list icon in the BOTTOM-RIGHT CORNER
 * (icon drawn at x 902..958 / y 362..418; the touch zone is a bit larger).
 */
fun summaryButtonAt(x: Float, y: Float): Boolean =
    x >= 895f && x <= 958f && y >= 345f && y <= 438f
