package pl.hvfr.hondadtool.ui

import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.max

/**
 * Formatters for the session-history list.
 *
 * [durationText] computes the session duration from the stored
 * "yyyy-MM-dd HH:mm:ss" timestamps (started/ended from meta.json) and
 * renders "MM:SS" below an hour, "H:MM:SS" above. A missing [ended]
 * ("w toku") measures against now; unparseable input renders "—".
 *
 * Pure formatting — unit-tested in SessionFmtTest.
 */
object SessionFmt {
    private val PARSE = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    fun durationText(started: String, ended: String?): String {
        val s = runCatching { PARSE.parse(started)?.time }.getOrNull() ?: return "—"
        val e = if (ended == null) System.currentTimeMillis()
        else runCatching { PARSE.parse(ended)?.time }.getOrNull() ?: return "—"
        val ms = e - s
        if (ms < 0) return "—"        // reversed stamps = corrupt data
        val sec = ms / 1000L
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s2 = sec % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s2)
        else String.format(Locale.US, "%02d:%02d", m, s2)
    }
}
