package pl.hvfr.hondadtool.ui

import pl.hvfr.hondadtool.session.SampleRecord
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

/**
 * Formatters for the cockpit bottom clock line. The line cycles on tap:
 * current time -> date -> current ride duration -> back to time.
 *
 * The date is shown WITHOUT the weekday (owner request, 26.12: the tile is
 * too narrow for "sob, 26.12.2026" — it overlapped the neighbouring fields).
 *
 * Ride duration = last sample timestamp - first sample timestamp of the
 * shown session (live recorder or replay slice). With session recording
 * disabled the live buffer keeps only the last ~9 minutes, so the duration
 * caps there for unrecorded sessions.
 *
 * Pure formatting — unit-tested in CockpitClockTest.
 */
object CockpitClock {
    private const val TIME_PATTERN = "HH:mm:ss"
    private const val DATE_PATTERN = "d.MM.yyyy"

    /** Current wall-clock time, e.g. "14:23:07". */
    fun timeText(date: Date): String =
        SimpleDateFormat(TIME_PATTERN, Locale.US).format(date)

    /** Date without the weekday, e.g. "26.12.2026". */
    fun dateText(date: Date, locale: Locale): String =
        SimpleDateFormat(DATE_PATTERN, locale).format(date)

    /**
     * Elapsed session/ride time from [samples]: "MM:SS" below an hour,
     * "H:MM:SS" above; "-" when there are no samples yet.
     */
    fun rideText(samples: List<SampleRecord>, endTs: Double? = null): String {
        if (samples.isEmpty()) return "-"
        val seconds = max(0.0, (endTs ?: samples.last().ts) - samples.first().ts).toLong()
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }
}
