package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.core.TableScan

/** Table scanner formatting (pure logic, Windows "Skaner tabel" parity). */
class TableScanTest {

    @Test
    fun `hex formats bytes as uppercase space separated`() {
        assertEquals("", TableScan.hex(byteArrayOf()))
        assertEquals("00", TableScan.hex(byteArrayOf(0)))
        assertEquals("0A FF 7C", TableScan.hex(byteArrayOf(0x0A, 0xFF.toByte(), 0x7C)))
    }

    @Test
    fun `txt marks responding tables and marks empty ones`() {
        val results = mapOf(0x10 to "00 11", 0x11 to "")
        val txt = TableScan.txt(results)
        val lines = txt.split("\n")
        assertEquals(256, lines.size)
        assertEquals("0x00: (empty)", lines.first())
        assertEquals("0x10 <-- : 00 11", lines[0x10])
        assertEquals("0x11: (empty)", lines[0x11])
        assertEquals("0xFF: (empty)", lines[0xFF])
    }

    @Test
    fun `json contains all 256 table keys in order`() {
        val json = TableScan.json(mapOf(0x10 to "AA BB"))
        assertTrue(json.startsWith("{"))
        assertTrue(json.trimEnd().endsWith("}"))
        for (tid in 0x00..0xFF) {
            assertTrue(json.contains("\"0x%02X\"".format(tid)))
        }
        assertTrue(json.contains("\"0x10\": \"AA BB\""))
        assertTrue(json.contains("\"0x11\": \"\""))
    }

    @Test
    fun `responding counts non-empty payloads only`() {
        val results = mapOf(0x10 to "AA", 0x11 to "", 0x12 to "00")
        assertEquals(2, TableScan.responding(results))
        assertEquals(0, TableScan.responding(emptyMap()))
    }
}
