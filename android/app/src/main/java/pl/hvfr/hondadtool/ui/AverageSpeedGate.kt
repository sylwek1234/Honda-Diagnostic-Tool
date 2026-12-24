package pl.hvfr.hondadtool.ui

/**
 * Throttles the displayed **average speed** to one change every [intervalMs]
 * (default 3 s) — the trip-computer average updates calmly instead of jittering
 * with every 150 ms sample. Pure logic (JVM-testable); the caller passes the
 * wall clock and a session key so a new ride/replay shows its average at once.
 */
class AverageSpeedGate(private val intervalMs: Long = 3_000L) {
    private var shown: Double? = null
    private var lastUpdateMs: Long? = null
    private var lastSessionKey: Any? = null
    private var hasSession = false

    fun update(nowMs: Long, sessionKey: Any?, value: Double?): Double? {
        if (!hasSession || sessionKey != lastSessionKey) {
            hasSession = true
            lastSessionKey = sessionKey
            shown = value
            lastUpdateMs = if (value != null) nowMs else null
            return shown
        }
        if (value == null) return shown
        val last = lastUpdateMs
        if (last == null || nowMs - last >= intervalMs || nowMs < last) {
            shown = value
            lastUpdateMs = nowMs
        }
        return shown
    }
}
