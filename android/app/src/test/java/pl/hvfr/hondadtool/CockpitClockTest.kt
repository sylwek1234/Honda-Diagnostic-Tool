package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.session.SampleRecord
import pl.hvfr.hondadtool.ui.CockpitClock
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** Cockpit bottom clock line: time / date / ride duration formatting. */
class CockpitClockTest {
    private fun noon(year: Int, month: Int, day: Int): java.util.Date {
        val cal = Calendar.getInstance()
        cal.clear()
        cal.set(year, month - 1, day, 12, 0, 0)
        return cal.time
    }

    private fun sample(ts: Double) = SampleRecord(ts, 0, 0.0, 0.0, 0, 0.0, 0, 0.0, 0.0)

    @Test
    fun `time text renders hour minute second`() {
        val t = CockpitClock.timeText(noon(2026, 12, 26))
        assertTrue(t, t.matches(Regex("\\d{2}:\\d{2}:\\d{2}")))
        val parsed = SimpleDateFormat("HH:mm:ss").parse(t)!!
        val cal = Calendar.getInstance()
        cal.time = parsed
        // whatever the machine timezone, the format must round-trip h/m/s
        assertEquals(12, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, cal.get(Calendar.MINUTE))
        assertEquals(0, cal.get(Calendar.SECOND))
    }

    @Test
    fun `date text renders day month year with weekday prefix`() {
        val pl = CockpitClock.dateText(noon(2026, 12, 26), Locale("pl"))
        val en = CockpitClock.dateText(noon(2026, 12, 26), Locale.US)
        assertTrue(pl, pl.contains("26.12.2026"))
        // CLDR may append a period to the Polish short weekday ("sob.")
        assertEquals("sob", pl.substringBefore(',').trimEnd('.'))
        assertTrue(en, en.contains("26.12.2026"))
        assertTrue(en, en.startsWith("Sat"))
    }

    @Test
    fun `ride text formats minutes below an hour and hours above`() {
        val samples = listOf(sample(1000.0), sample(1450.0), sample(1730.5))
        assertEquals("12:10", CockpitClock.rideText(samples))              // 730.5 s -> 730 s
        assertEquals("12:10", CockpitClock.rideText(samples, endTs = 1730.4))
        val hour = listOf(sample(1000.0), sample(4725.0))                  // 3725 s
        assertEquals("1:02:05", CockpitClock.rideText(hour))
        assertEquals("00:00", CockpitClock.rideText(listOf(sample(500.0))))
    }

    @Test
    fun `ride text without samples is a dash and clamps negatives`() {
        assertEquals("-", CockpitClock.rideText(emptyList()))
        val samples = listOf(sample(2000.0), sample(1000.0))               // reversed (bad data)
        assertEquals("00:00", CockpitClock.rideText(samples))
    }
}
