package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Test
import pl.hvfr.hondadtool.ui.SessionFmt

/** Session-history list: duration from stored "yyyy-MM-dd HH:mm:ss" stamps. */
class SessionFmtTest {
    @Test
    fun `duration renders minutes below an hour and hours above`() {
        assertEquals(
            "15:22",
            SessionFmt.durationText("2026-12-20 12:55:04", "2026-12-20 13:10:26"),
        )
        assertEquals(
            "1:02:05",
            SessionFmt.durationText("2026-12-20 12:55:04", "2026-12-20 13:57:09"),
        )
        assertEquals(
            "00:00",
            SessionFmt.durationText("2026-12-20 12:55:04", "2026-12-20 12:55:04"),
        )
    }

    @Test
    fun `reversed or unparseable stamps render a dash`() {
        assertEquals("—", SessionFmt.durationText("2026-12-20 13:10:26", "2026-12-20 12:55:04"))
        assertEquals("—", SessionFmt.durationText("nie-data", "2026-12-20 12:55:04"))
        assertEquals("—", SessionFmt.durationText("2026-12-20 12:55:04", "junk"))
    }

    @Test
    fun `missing end measures against now`() {
        val now = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(java.util.Date())
        // a session started right now -> "00:00" (never a dash)
        assertEquals("00:00", SessionFmt.durationText(now, null))
    }
}
