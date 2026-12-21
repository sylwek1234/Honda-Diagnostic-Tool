package pl.hvfr.hondadtool.session

/**
 * Session-scoped communication log helpers.
 *
 * Each live session keeps its own copy of the app communication log in
 * `filesDir/logs/session_<id>.comm.log` (separate from the full text log
 * `session_<id>.log`, which contains samples/DTC). Older sessions that have no
 * dedicated file can be reconstructed by filtering the app log timestamps.
 */
object SessionLog {
    private const val TS_LEN = 19   // yyyy-MM-dd HH:mm:ss

    /** File name of the per-session communication log (distinct from the full log). */
    fun fileName(id: Long): String = "session_$id.comm.log"

    private fun normalizeStamp(stamp: String?): String? {
        if (stamp == null || stamp.length < TS_LEN) return null
        val s = stamp.substring(0, TS_LEN)
        // basic shape check: YYYY-MM-DD HH:MM:SS
        if (s.length != TS_LEN) return null
        if (s[4] != '-' || s[7] != '-' || s[10] != ' ' || s[13] != ':' || s[16] != ':') return null
        return s
    }

    /**
     * Keeps only log lines whose `[yyyy-MM-dd HH:mm:ss.SSS]` timestamp lies
     * within [started]..[ended] (both inclusive, second resolution; null
     * [ended] means "still ongoing"). Lines without a valid timestamp prefix
     * are dropped.
     */
    fun filterByRange(logText: String, started: String, ended: String?): String {
        val lo = normalizeStamp(started) ?: return ""
        val hi = normalizeStamp(ended)
        if (ended != null && hi == null) return ""
        return logText.lineSequence().filter { line ->
            if (line.length < TS_LEN + 2 || line[0] != '[') return@filter false
            val ts = line.substring(1, 1 + TS_LEN)
            if (normalizeStamp(ts) == null) return@filter false
            ts >= lo && (hi == null || ts <= hi)
        }.joinToString("\n")
    }
}
