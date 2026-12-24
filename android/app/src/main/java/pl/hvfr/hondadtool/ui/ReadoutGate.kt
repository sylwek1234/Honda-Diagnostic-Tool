package pl.hvfr.hondadtool.ui

/**
 * Throttles a dashboard readout to one change every [intervalMs] — the trip
 * computer updates calmly instead of jittering with every 150 ms sample.
 * Pure logic (JVM-testable); the caller passes the wall clock and a session
 * key so a new ride / replay / reset shows its value at once. A null value
 * never clears the last shown readout.
 *
 * Used for the **average speed** (3 s, [AverageSpeedGate]) and the **average
 * fuel** (5 s; the L/100 ↔ L/h unit switch is part of the caller's key, so a
 * moving→standstill change appears immediately).
 */
class ReadoutGate<T>(private val intervalMs: Long = 3_000L) {
    private var shown: T? = null
    private var lastUpdateMs: Long? = null
    private var lastSessionKey: Any? = null
    private var hasSession = false

    fun update(nowMs: Long, sessionKey: Any?, value: T?): T? {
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

/** The average-speed readout: refreshes at most once every 3 s. */
typealias AverageSpeedGate = ReadoutGate<Double>
