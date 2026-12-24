package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.ui.CockpitStyle

/** Cockpit tab dashboard selection (pure logic). */
class CockpitStyleTest {

    @Test
    fun `fromKey maps known keys and returns null for missing or unknown`() {
        assertEquals(CockpitStyle.SPORT, CockpitStyle.fromKey("sport"))
        assertEquals(CockpitStyle.RACE, CockpitStyle.fromKey("race"))
        assertEquals(CockpitStyle.DIGITAL, CockpitStyle.fromKey("digital"))
        assertEquals(CockpitStyle.BARS, CockpitStyle.fromKey("bars"))
        assertEquals(CockpitStyle.COMPACT, CockpitStyle.fromKey("compact"))
        assertNull(CockpitStyle.fromKey(null))      // no pick yet -> picker
        assertNull(CockpitStyle.fromKey("bogus"))   // stale value -> picker
    }

    @Test
    fun `fromPref defaults to 'Cyfrowy' (DIGITAL)`() {
        assertEquals(CockpitStyle.DIGITAL, CockpitStyle.DEFAULT)
        assertEquals(CockpitStyle.DIGITAL, CockpitStyle.fromPref(null))     // fresh install
        assertEquals(CockpitStyle.DIGITAL, CockpitStyle.fromPref("bogus"))  // stale value
        assertEquals(CockpitStyle.RACE, CockpitStyle.fromPref("race"))      // user's saved pick
    }

    @Test
    fun `keys and labels are unique and non-empty`() {
        val keys = CockpitStyle.entries.map { it.key }
        val labels = CockpitStyle.entries.map { it.label }
        assertEquals(keys.size, keys.toSet().size)
        assertEquals(labels.size, labels.toSet().size)
        assertTrue(keys.all { it.isNotBlank() })
        assertTrue(labels.all { it.isNotBlank() })
    }
}
