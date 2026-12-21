package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.session.SessionLog
import pl.hvfr.hondadtool.session.logFileName

/** Session-scoped communication log: per-session file name and range fallback. */
class SessionLogTest {
    private val log = listOf(
        "[2026-12-21 09:59:59.999] [CONN] before session",
        "[2026-12-21 10:00:00.000] [CONN] session start",
        "[2026-12-21 10:05:00.500] [TX] frame during ride",
        "[2026-12-21 10:10:00.000] [CONN] session end boundary",
        "[2026-12-21 10:10:01.000] [CONN] next session",
        "plain line without timestamp",
        "[bad stamp] [TX] ignored",
    ).joinToString("\n")

    @Test
    fun `range filter keeps only lines inside the session inclusively`() {
        val out = SessionLog.filterByRange(log, "2026-12-21 10:00:00", "2026-12-21 10:10:00")
        assertEquals(
            listOf(
                "[2026-12-21 10:00:00.000] [CONN] session start",
                "[2026-12-21 10:05:00.500] [TX] frame during ride",
                "[2026-12-21 10:10:00.000] [CONN] session end boundary",
            ).joinToString("\n"),
            out,
        )
    }

    @Test
    fun `open-ended session keeps everything after start and drops malformed lines`() {
        val out = SessionLog.filterByRange(log, "2026-12-21 10:05:00", null)
        assertTrue(out.startsWith("[2026-12-21 10:05:00.500]"))
        assertTrue(out.contains("next session"))
        assertTrue(!out.contains("plain line"))
        assertTrue(!out.contains("bad stamp"))
        // malformed range cannot match anything
        assertEquals("", SessionLog.filterByRange(log, "not-a-date", null))
    }

    @Test
    fun `communication log file is separate from the full session text log`() {
        assertEquals("session_1700000000000.comm.log", SessionLog.fileName(1_700_000_000_000L))
        assertNotEquals(logFileName(42), SessionLog.fileName(42))
    }
}
