package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.core.GearPos

/**
 * Gear-display filter for the noisy 0xD1 byte[2] (2026-12-25 diagnostic logs):
 * transient sensor codes between shift-drum detents must never make the
 * indicator jump by 2+ gears or show a dash after a gear was already shown.
 */
class GearFilterTest {
    // Raw byte[2] codes: 01=1st, 07=N, 03=2nd, 06=3rd, 05=4th, 02=5th, 04=6th
    private val neutral = 0x07
    private val first = 0x01
    private val second = 0x03
    private val third = 0x06
    private val fourth = 0x05
    private val fifth = 0x02
    private val sixth = 0x04

    @Test
    fun `valid sequential shifts are accepted immediately in both directions`() {
        val f = GearPos.GearFilter()
        val up = listOf(first, neutral, second, third, fourth, fifth, sixth)
        var t = 0L
        for (g in up) {
            assertEquals(g, f.offer(g, t))
            t += 730
        }
        for (g in up.reversed().drop(1)) {
            assertEquals(g, f.offer(g, t))
            t += 730
        }
    }

    @Test
    fun `direct first to second change is accepted without neutral`() {
        val f = GearPos.GearFilter()
        assertEquals(first, f.offer(first, 0))
        assertEquals(second, f.offer(second, 730))
        assertEquals(first, f.offer(first, 1460))
    }

    @Test
    fun `jump from first to third is rejected while transient then neutral is accepted`() {
        val f = GearPos.GearFilter()
        assertEquals(first, f.offer(first, 0))
        // raw 0x06 ("3") while shifting 1 -> 2, seen 3 times (~2.2 s in the log)
        assertEquals(first, f.offer(third, 730))
        assertEquals(first, f.offer(third, 1460))
        assertEquals(first, f.offer(third, 2190))
        assertEquals(neutral, f.offer(neutral, 2920))
        assertEquals(second, f.offer(second, 3650))
    }

    @Test
    fun `log pattern neutral third-repeats then second never shows third`() {
        // 17:08 session 09:09-09:21: N, 06,06,06, N,N, 06, N, 06, N,N,N, 06, N, 06,06,06, 03,03
        val f = GearPos.GearFilter()
        val pattern = listOf(
            neutral,
            third, third, third,
            neutral, neutral,
            third,
            neutral,
            third,
            neutral, neutral, neutral,
            third,
            neutral,
            third, third, third,
            second, second,
        )
        val shown = mutableListOf<Int>()
        pattern.forEachIndexed { i, raw ->
            val out = f.offer(raw, i * 730L)
            shown.add(out!!)
        }
        assertTrue(shown.none { it == third })
        assertTrue(shown.dropLast(2).all { it == neutral })
        assertEquals(second, shown[shown.size - 2])
        assertEquals(second, shown.last())
    }

    @Test
    fun `zero and unknown bytes are ignored once a gear is known`() {
        val f = GearPos.GearFilter()
        assertEquals(third, f.offer(third, 0))
        assertEquals(third, f.offer(0x00, 730))
        assertEquals(third, f.offer(0x00, 1460))
        assertEquals(third, f.offer(0xFF, 2190))
        assertEquals(fourth, f.offer(fourth, 2920))
    }

    @Test
    fun `zero before any valid reading returns null`() {
        val f = GearPos.GearFilter()
        assertNull(f.offer(0x00, 0))
        assertNull(f.offer(0x00, 730))
        assertEquals(second, f.offer(second, 1460))
    }

    @Test
    fun `three to four ignores bogus six and follows fourth`() {
        val f = GearPos.GearFilter()
        assertEquals(third, f.offer(third, 0))
        // 18:33-18:35 in the log: 04,04,04,04 over ~1.6 s, 00, then 05
        assertEquals(third, f.offer(sixth, 730))
        assertEquals(third, f.offer(sixth, 1460))
        assertEquals(third, f.offer(sixth, 2190))
        assertEquals(third, f.offer(0x00, 2600))
        assertEquals(fourth, f.offer(fourth, 2920))
    }

    @Test
    fun `stable non-adjacent gear is accepted after hold and walked one gear at a time`() {
        val f = GearPos.GearFilter(GearPos.JUMP_HOLD_MS)
        assertEquals(first, f.offer(first, 0))
        val out = mutableListOf<Int>()
        // (byte 04 = 6th) stays stable: 0 .. 2920 ms (first-seen + hold)
        for (i in 1..9) out.add(f.offer(sixth, i * 730L)!!)
        assertEquals(
            listOf(first, first, first, first, neutral, second, third, fourth, fifth),
            out,
        )
        assertEquals(sixth, f.offer(sixth, 7300))
    }

    @Test
    fun `candidate interrupted by another non-adjacent value restarts the hold`() {
        val f = GearPos.GearFilter(1000)
        assertEquals(first, f.offer(first, 0))
        assertEquals(first, f.offer(sixth, 100))   // candidate 6th since 100
        assertEquals(first, f.offer(sixth, 700))
        assertEquals(first, f.offer(fifth, 1100))  // new candidate 5th since 1100
        assertEquals(first, f.offer(fifth, 1500))
        assertEquals(first, f.offer(fifth, 2099))
        // hold elapsed at 2100 -> first step toward 5th = neutral
        assertEquals(neutral, f.offer(fifth, 2100))
        assertEquals(second, f.offer(fifth, 2200))
        assertEquals(third, f.offer(fifth, 2300))
        assertEquals(fourth, f.offer(fifth, 2400))
        assertEquals(fifth, f.offer(fifth, 2500))
    }

    @Test
    fun `bouncing readings from the 21-16 log never produce a jump of two gears or a dash`() {
        // 19:27-19:39: 6th held, then 00,02,00,04,06,02,05,07,07,01,01,01...
        val raw = listOf(
            sixth, sixth, sixth,
            0x00, fifth, 0x00, sixth, third, fifth, fourth, neutral, neutral,
            first, first, first, first, first, first, first, first,
        )
        val f = GearPos.GearFilter()
        val order = listOf(first, neutral, second, third, fourth, fifth, sixth)
        var prev: Int? = null
        for ((i, r) in raw.withIndex()) {
            val shown = f.offer(r, i * 730L)
            assertTrue("dash after a gear was shown", shown != null)
            if (prev != null) {
                val d = kotlin.math.abs(order.indexOf(shown) - order.indexOf(prev))
                val direct12 = (shown == first && prev == second) || (shown == second && prev == first)
                assertTrue("illegal display jump $prev -> $shown", d <= 1 || direct12)
            }
            prev = shown
        }
        assertEquals(first, prev)
    }
}
