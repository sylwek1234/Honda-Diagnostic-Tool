package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.ui.LiveCells

/** Selection of live values shown in the Live tab (pure logic). */
class LiveCellsTest {

    @Test
    fun `default selection has exactly 8 known keys in canonical order`() {
        val en = LiveCells.enabled(LiveCells.DEFAULT)
        assertEquals(listOf("rpm", "speed", "tps", "map", "inj", "ign", "ect", "fuel"), en)
        assertTrue(en.all { it in LiveCells.ORDER })
    }

    @Test
    fun `enabled returns canonical order regardless of stored set order`() {
        val en = LiveCells.enabled(setOf("fuel", "rpm", "bogus", "ign"))
        assertEquals(listOf("rpm", "ign", "fuel"), en)
        assertTrue(LiveCells.enabled(null).isEmpty())
    }

    @Test
    fun `enabled caps at 8 and keeps the first keys in canonical order`() {
        val en = LiveCells.enabled(LiveCells.ORDER.toSet())
        assertEquals(LiveCells.ORDER.take(8), en)
        assertEquals(8, en.size)
    }

    @Test
    fun `toggle adds until max ignores extra and removes freely`() {
        var sel = emptySet<String>()
        sel = LiveCells.toggle(sel, "rpm")
        assertEquals(setOf("rpm"), sel)
        sel = LiveCells.toggle(sel, "unknown-key")
        assertEquals(setOf("rpm"), sel) // unknown key ignored

        var full = LiveCells.ORDER.take(8).toSet()
        full = LiveCells.toggle(full, "fuel") // already at max -> unchanged
        assertEquals(LiveCells.ORDER.take(8).toSet(), full)
        full = LiveCells.toggle(full, "bat") // the other key outside the cap -> unchanged
        assertEquals(LiveCells.ORDER.take(8).toSet(), full)

        val sel2 = LiveCells.toggle(setOf("rpm", "speed"), "rpm")
        assertEquals(setOf("speed"), sel2)
    }
}
