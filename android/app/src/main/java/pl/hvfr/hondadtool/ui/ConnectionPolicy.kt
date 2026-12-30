package pl.hvfr.hondadtool.ui

/** Top-bar connection indicator (green = live ECU, orange = simulator, red = no link). */
enum class LinkIndicator { LINKED, SIMULATOR, BLUETOOTH, NO_LINK }

/**
 * Top-bar state must follow the LIVE ECU link, not just the session lifetime:
 * when the ECU stops answering during the 3 min grace period the session is
 * kept for self-heal, but the top bar turns red immediately.
 */
fun linkIndicator(connected: Boolean, linkUp: Boolean, sim: Boolean, bt: Boolean = false): LinkIndicator = when {
    !connected || !linkUp -> if (bt && connected) LinkIndicator.BLUETOOTH   // BT up, ECU silent → blue
                             else LinkIndicator.NO_LINK
    sim -> LinkIndicator.SIMULATOR
    else -> LinkIndicator.LINKED
}

/** Delay between automatic USB connection attempts while the cable stays attached. */
const val AUTO_CONNECT_RETRY_MS = 10_000L

/**
 * Supervisor decision: retry the USB connection only while autoconnect is on,
 * auto-connect is armed (not manually disconnected), no session/busy operation
 * is running and the retry interval has elapsed. The supervisor loop itself is
 * independent of the connection job, so it also survives the auto-disconnect
 * after a lost ECU link.
 */
fun autoConnectDue(
    autoconnect: Boolean,
    armed: Boolean,
    connected: Boolean,
    busy: Boolean,
    nowMs: Long,
    lastAttemptMs: Long,
    retryMs: Long = AUTO_CONNECT_RETRY_MS,
): Boolean = autoconnect && armed && !connected && !busy && nowMs - lastAttemptMs >= retryMs
