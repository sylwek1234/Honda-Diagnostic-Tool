package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.core.Flasher
import pl.hvfr.hondadtool.core.Frames

class FlasherTest {
    @Test
    fun `validateRomChecksum detects valid and corrupted checksum`() {
        val size = 512 * 1024
        val dummy = ByteArray(size) { (it % 127).toByte() }
        val csAddr = 0x7FFF8

        // Calculate expected checksum using Honda formula over all bytes except csAddr
        val withoutCs = ByteArray(size - 1)
        System.arraycopy(dummy, 0, withoutCs, 0, csAddr)
        System.arraycopy(dummy, csAddr + 1, withoutCs, csAddr, size - csAddr - 1)
        val expected = Frames.checksumHonda(withoutCs)

        dummy[csAddr] = expected.toByte()
        val resultOk = Flasher.validateRomChecksum(dummy, csAddr)
        assertEquals(expected, resultOk.stored)
        assertEquals(expected, resultOk.computed)
        assertTrue(resultOk.ok)

        // Corrupt by 1
        dummy[csAddr] = (expected xor 0xFF).toByte()
        val resultBad = Flasher.validateRomChecksum(dummy, csAddr)
        assertFalse(resultBad.ok)
    }

    @Test
    fun `checksum addresses map matches Honda PEP-SPC family`() {
        assertEquals(0x3FFF8, Flasher.CHECKSUM_ADDRESSES[256])
        assertEquals(0x7FFF8, Flasher.CHECKSUM_ADDRESSES[512])
        assertEquals(0xFFFF8, Flasher.CHECKSUM_ADDRESSES[1024])
    }
}
