package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.core.Flasher
import pl.hvfr.hondadtool.core.Frames
import pl.hvfr.hondadtool.core.HondaEcu
import pl.hvfr.hondadtool.core.KLineLink
import pl.hvfr.hondadtool.transport.Transport
import java.io.File
import java.nio.file.Files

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
    fun `flash read request frame matches Windows reference layout`() {
        // Windows flash.py: 82 82 00 | len 09 | addrHi addrLo addrHi chunk | checksum
        // (a stray extra zero byte made the ECU ignore the read silently)
        val data = Flasher.flashReadData(0, 12)
        assertEquals(4, data.size)
        val frame = Frames.buildRequest(Flasher.FLASH_READ_TYPE, data)
        val expected = byteArrayOf(0x82.toByte(), 0x82.toByte(), 0x00, 0x09, 0x00, 0x00, 0x00, 0x0C, 0xE7.toByte())
        assertEquals(expected.toList(), frame.toList())
        // non-zero address: [addr>>16, addr&0xFF, (addr>>8)&0xFF, chunk]
        assertEquals(listOf<Byte>(0x01, 0x00, 0x00, 0x0C), Flasher.flashReadData(0x10000, 12).toList())
        assertEquals(listOf<Byte>(0x00, 0x34, 0x12, 0x0C), Flasher.flashReadData(0x1234, 12).toList())
    }

    @Test
    fun `checksum addresses map matches Honda PEP-SPC family`() {
        assertEquals(0x3FFF8, Flasher.CHECKSUM_ADDRESSES[256])
        assertEquals(0x7FFF8, Flasher.CHECKSUM_ADDRESSES[512])
        assertEquals(0xFFFF8, Flasher.CHECKSUM_ADDRESSES[1024])
    }

    private class SilentTransport : Transport {
        override val isOpen get() = true
        override fun open() {}
        override fun close() {}
        override fun write(data: ByteArray) {}
        override fun read(n: Int, timeoutMs: Int): ByteArray = ByteArray(0)
    }

    @Test
    fun `securityPowerCycle stops immediately when cancelled`() {
        val ecu = HondaEcu(KLineLink(SilentTransport()))
        val steps = mutableListOf<String>()
        val ok = Flasher.securityPowerCycle(ecu, { steps.add(it) }, { true })
        assertFalse(ok)
        assertEquals(1, steps.size)
        assertTrue(steps[0].startsWith("[OFF]"))
    }

    @Test
    fun `readFlash returns aborted report without touching flash when cancelled at start`() {
        val ecu = HondaEcu(KLineLink(SilentTransport()))
        val out = File(Files.createTempDirectory("hvfr-cancel-test").toFile(), "rom.bin")
        val rep = Flasher.readFlash(
            ecu = ecu,
            outFile = out,
            romSizeKb = 512,
            withSecurity = true,
            onInstruction = { },
            isCancelled = { true },
        )
        assertTrue(rep.aborted)
        assertEquals(0, rep.bytesRead)
        assertEquals(512 * 1024, rep.totalBytes)
        assertFalse(out.exists())
    }
}
