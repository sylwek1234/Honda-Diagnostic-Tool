package pl.hvfr.hondadtool

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.session.SampleSession
import java.nio.file.Files

/** Bundled demo session: copied into the history once, deleted stays deleted. */
class SampleSessionTest {
    @Test
    fun `ensure copies the bundled demo session exactly once`() {
        val dir = Files.createTempDirectory("hvfr-sample").toFile()
        try {
            var reads = 0
            val bytes = byteArrayOf(1, 2, 3)
            assertTrue(SampleSession.ensure(dir) { reads++; bytes })
            assertEquals(1, reads)
            assertArrayEquals(bytes, SampleSession.targetFile(dir).readBytes())
            assertEquals(SampleSession.FILE_NAME, SampleSession.targetFile(dir).name)

            // second call: the file exists -> the asset is not read again,
            // and a user-modified file is left untouched
            SampleSession.targetFile(dir).writeBytes("KEPT".toByteArray())
            assertFalse(SampleSession.ensure(dir) { reads++; bytes })
            assertEquals(1, reads)
            assertEquals("KEPT", SampleSession.targetFile(dir).readText())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `target file lives directly in the sessions directory`() {
        val dir = Files.createTempDirectory("hvfr-sample2").toFile()
        try {
            val f = SampleSession.targetFile(dir)
            assertEquals(dir, f.parentFile)
            assertTrue(f.name.startsWith("session_"))
            assertTrue(f.name.endsWith(".hvfr"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
