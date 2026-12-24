package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pl.hvfr.hondadtool.ui.CockpitStyle

/** Cockpit tab: only the "Cyfrowy" dashboard remains (pure logic). */
class CockpitStyleTest {

    @Test
    fun `only the digital dashboard exists and removed keys return null`() {
        assertEquals(listOf(CockpitStyle.DIGITAL), CockpitStyle.entries)
        assertEquals(CockpitStyle.DIGITAL, CockpitStyle.fromKey("digital"))
        assertNull(CockpitStyle.fromKey("sport"))
        assertNull(CockpitStyle.fromKey("race"))
        assertNull(CockpitStyle.fromKey("bars"))
        assertNull(CockpitStyle.fromKey("compact"))
        assertNull(CockpitStyle.fromKey(null))
        assertNull(CockpitStyle.fromKey("bogus"))
    }

    @Test
    fun `fromPref always resolves to 'Cyfrowy' (old saved layouts are ignored)`() {
        assertEquals(CockpitStyle.DIGITAL, CockpitStyle.DEFAULT)
        assertEquals(CockpitStyle.DIGITAL, CockpitStyle.fromPref(null))
        assertEquals(CockpitStyle.DIGITAL, CockpitStyle.fromPref("bogus"))
        assertEquals(CockpitStyle.DIGITAL, CockpitStyle.fromPref("sport"))
        assertEquals(CockpitStyle.DIGITAL, CockpitStyle.fromPref("race"))
        assertEquals(CockpitStyle.DIGITAL, CockpitStyle.fromPref("bars"))
        assertEquals(CockpitStyle.DIGITAL, CockpitStyle.fromPref("compact"))
        assertEquals(CockpitStyle.DIGITAL, CockpitStyle.fromPref("digital"))
    }

    @Test
    fun `keys and labels are unique and non-empty`() {
        val keys = CockpitStyle.entries.map { it.key }
        val labels = CockpitStyle.entries.map { it.label }
        assertEquals(keys.size, keys.toSet().size)
        assertEquals(labels.size, labels.toSet().size)
        assertEquals(true, keys.all { it.isNotBlank() })
        assertEquals(true, labels.all { it.isNotBlank() })
    }
}
