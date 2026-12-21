package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.session.SampleRecord
import pl.hvfr.hondadtool.session.SavedSession
import pl.hvfr.hondadtool.session.SessionMeta
import pl.hvfr.hondadtool.ui.LiveSample
import pl.hvfr.hondadtool.ui.ReplayEngine

/** Replay playback state machine (pure JVM). */
class ReplayTest {
    private val meta = SessionMeta(7001L, "2026-12-20 10:00:00", "2026-12-20 10:01:00", "SYMULATOR", "", 4, 0)
    private val records = (0 until 4).map {
        SampleRecord(1000.0 + it * 0.14, 1000 + it * 100, 80.0, 0.0, 300, 13.8, 0, 2.0, 10.0)
    }
    private val session = SavedSession(meta, records, emptyList())
    private val samples = records.map { LiveSample(it.rpm, it.ect, it.tps, it.map, it.bat, it.speed, it.inj, it.ign) }

    private fun opened() = ReplayEngine.open(session, samples, 140L)

    @Test
    fun `open starts playing from the first sample`() {
        val r = opened()
        assertEquals(1, r.index)
        assertTrue(r.playing)
        assertEquals(140L, r.dtMs)
        assertFalse(ReplayEngine.open(session, samples.take(1), 140L).playing)
    }

    @Test
    fun `toggle pauses in place and resumes from the same sample`() {
        val playing = opened().copy(index = 2)
        val paused = ReplayEngine.toggle(playing)
        assertFalse(paused.playing)
        assertEquals(2, paused.index)
        // paused replay never advances, even if the clock fires another tick
        assertNull(ReplayEngine.advance(paused, meta.id, 3))
        val resumed = ReplayEngine.toggle(paused)
        assertTrue(resumed.playing)
        assertEquals(2, resumed.index)
    }

    @Test
    fun `toggle at the last sample restarts from the beginning`() {
        val ended = opened().copy(index = 4, playing = false)
        val resumed = ReplayEngine.toggle(ended)
        assertTrue(resumed.playing)
        assertEquals(1, resumed.index)
    }

    @Test
    fun `seek pauses and clamps the position to the session range`() {
        val playing = opened().copy(index = 2)
        val sought = ReplayEngine.seek(playing, 4)
        assertFalse(sought.playing)
        assertEquals(4, sought.index)
        assertEquals(1, ReplayEngine.seek(playing, -5).index)
        assertEquals(4, ReplayEngine.seek(playing, 99).index)
        // seeking to the end stops playback: the slider stays where the user dropped it
        assertNull(ReplayEngine.advance(sought, meta.id, 5))
    }

    @Test
    fun `step moves one frame back and forward while staying paused`() {
        val paused = opened().copy(index = 2, playing = false)
        val next = ReplayEngine.step(paused, 1)
        assertEquals(3, next.index)
        assertFalse(next.playing)
        val prev = ReplayEngine.step(next, -1)
        assertEquals(2, prev.index)
        assertFalse(prev.playing)
        // clamped at both ends, still paused
        assertEquals(1, ReplayEngine.step(paused, -99).index)
        assertEquals(4, ReplayEngine.step(paused, 99).index)
        assertFalse(ReplayEngine.step(paused, 99).playing)
        // stepping stops any running playback too
        assertFalse(ReplayEngine.step(opened(), 1).playing)
    }

    @Test
    fun `advance moves one sample and finishes at the end`() {
        val r1 = ReplayEngine.advance(opened(), meta.id, 2)!!
        assertEquals(2, r1.index)
        assertTrue(r1.playing)
        val r2 = ReplayEngine.advance(r1, meta.id, 4)!!
        assertEquals(4, r2.index)
        assertFalse(r2.playing)
        assertNull(ReplayEngine.advance(r2, meta.id, 5))
        assertNull(ReplayEngine.advance(r1, meta.id + 1, 3))   // another session / stopped replay
        assertNull(ReplayEngine.advance(null, meta.id, 2))
    }
}
