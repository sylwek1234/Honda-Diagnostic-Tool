package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.ui.DigitCells

/** Fixed digit wheels: numbers are right-aligned in equal cells so digits never slide. */
class DigitCellsTest {

    @Test
    fun `digits are right aligned in fixed slots`() {
        assertEquals(listOf(null, "4", "2"), DigitCells.cells("42", 3))
        assertEquals(listOf(null, null, "7"), DigitCells.cells("7", 3))
        assertEquals(listOf("1", "4", "2"), DigitCells.cells("142", 3))
        assertEquals(listOf(null, null, "0"), DigitCells.cells("0", 3))
        assertEquals(listOf(null, null, "1", "2", "0"), DigitCells.cells("120", 5))
    }

    @Test
    fun `ones and tens digits keep their slot for every two or three digit value`() {
        val values = listOf("0", "7", "42", "99", "100", "128", "199", "205")
        for (v in values) {
            val cells = DigitCells.cells(v, 3)
            assertEquals("slots for $v", 3, cells.size)
            assertEquals("ones for $v", v.last().toString(), cells[2])
            if (v.length >= 2) assertEquals("tens for $v", v[v.length - 2].toString(), cells[1])
        }
    }

    @Test
    fun `value longer than slots grows to the left without moving the last digit`() {
        assertEquals(listOf("1", "2", "3", "4"), DigitCells.cells("1234", 3))
        assertEquals("4", DigitCells.cells("1234", 3).last())
        assertEquals(listOf("1", "0", "0", "0", "0", "0"), DigitCells.cells("100000", 5))
    }

    @Test
    fun `placeholder is centred and empty text leaves blank cells`() {
        assertEquals(listOf(null, "—", null), DigitCells.cells("—", 3))
        assertEquals(listOf(null, null, "—", null, null), DigitCells.cells("—", 5))
        assertEquals(listOf(null, null, null), DigitCells.cells("", 3))
        assertEquals(listOf(null, null, null), DigitCells.cells("   ", 3))
    }

    @Test
    fun `cell pitch stays below one em so neighbouring digits do not touch`() {
        assertTrue(DigitCells.CELL_EM > 0.5f)
        assertTrue(DigitCells.CELL_EM < 1f)
    }

    @Test
    fun `visible digits are centred around the screen centre left-right`() {
        val p = 100f
        assertEquals(listOf(0f), DigitCells.offsets(1, p).toList())
        assertEquals(listOf(-50f, 50f), DigitCells.offsets(2, p).toList())
        assertEquals(listOf(-100f, 0f, 100f), DigitCells.offsets(3, p).toList())
        // 9 → 1 digit at centre, 42 → 2 digits around centre, 142 → 3 digits around centre
        assertEquals(1, DigitCells.cells("9", 3).filterNotNull().size)
        assertEquals(listOf("4", "2"), DigitCells.cells("42", 3).filterNotNull())
        assertEquals(listOf("1", "4", "2"), DigitCells.cells("142", 3).filterNotNull())
    }
}
