package pl.hvfr.hondadtool.ui

import pl.hvfr.hondadtool.session.SavedSession

/**
 * Pure state transitions for saved-session replay (no Android/Compose dependencies,
 * covered by JVM unit tests in ReplayTest).
 *
 * Keeping every transition here makes the replay deterministic: seeking ALWAYS
 * pauses, pausing only flips [ReplayState.playing], and the playback loop advances
 * a sample only while the very same session is still playing ([advance] returns
 * null otherwise — a paused/stopped replay can never keep moving).
 */
object ReplayEngine {
    /** Fresh replay state right after opening a saved session (playback starts at sample 1). */
    fun open(session: SavedSession, samples: List<LiveSample>, dtMs: Long): ReplayState =
        ReplayState(session, samples, index = 1, playing = samples.size > 1, dtMs = dtMs)

    /**
     * Pause/resume toggle.
     * Playing -> paused at the current sample. Paused -> playing; when the replay is
     * parked at the last sample it restarts from sample 1.
     */
    fun toggle(cur: ReplayState): ReplayState {
        if (cur.playing) return cur.copy(playing = false)
        val n = cur.samples.size
        val from = if (cur.index >= n) 1 else cur.index.coerceAtLeast(1)
        return cur.copy(index = from, playing = from < n)
    }

    /** Jump to [pos] (1-based absolute sample index); seeking always pauses playback. */
    fun seek(cur: ReplayState, pos: Int): ReplayState {
        val idx = pos.coerceIn(1, maxOf(1, cur.samples.size))
        return cur.copy(index = idx, playing = false)
    }

    /**
     * Frame-by-frame stepping while paused: moves by [delta] samples (+1 next,
     * -1 previous), clamps to the session range and stays paused.
     */
    fun step(cur: ReplayState, delta: Int): ReplayState {
        val idx = (cur.index + delta).coerceIn(1, maxOf(1, cur.samples.size))
        return cur.copy(index = idx, playing = false)
    }

    /**
     * One playback tick: move the view to [nextIndex] only when [cur] is still playing
     * the same session ([sessionId]). Returns null when playback must stop (paused,
     * stopped, another session loaded, or index out of range).
     */
    fun advance(cur: ReplayState?, sessionId: Long, nextIndex: Int): ReplayState? {
        if (cur == null || !cur.playing || cur.session.meta.id != sessionId) return null
        val n = cur.samples.size
        if (nextIndex < 1 || nextIndex > n) return null
        return cur.copy(index = nextIndex, playing = nextIndex < n)
    }
}
