package pl.hvfr.hondadtool.update

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files

/** Update manifest parsing + APK verification (pure JVM, no network). */
class UpdaterTest {
    private val payload = ByteArray(300_000) { (it % 251).toByte() }
    private val payloadSha = Updater.sha256(payload)

    private fun manifest(
        version: String = "1.2.3",
        code: Int = 123,
        sha: String = payloadSha,
        size: Long = payload.size.toLong(),
    ) = """{"app":"Honda Diagnostic Tool","version":"$version","versionCode":$code,
        |"file":"HondaDiagnosticTool.apk","sha256":"$sha","size":$size,
        |"notes_pl":"Nowa wersja","notes_en":"New version"}""".trimMargin()

    private fun tempDir(): File = Files.createTempDirectory("hvfr-upd-test").toFile()

    @Test
    fun parseManifestReadsFieldsAndResolvesUrl() {
        val info = Updater.parseManifest(manifest())
        assertEquals("1.2.3", info.version)
        assertEquals(123, info.versionCode)
        assertEquals("http://88.156.223.110/android/HondaDiagnosticTool.apk", info.url)
        assertEquals(payloadSha, info.sha256)
        assertEquals(payload.size.toLong(), info.size)
        assertEquals("Nowa wersja", info.notesPl)
        assertEquals("New version", info.notesEn)
    }

    @Test
    fun parseManifestRejectsBrokenInput() {
        assertThrows(IllegalArgumentException::class.java) {
            Updater.parseManifest(manifest(sha = "not-a-sha"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Updater.parseManifest(manifest(version = ""))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Updater.parseManifest(manifest(code = 0))
        }
    }

    @Test
    fun newerOnlyWhenVersionCodeIsHigher() {
        assertTrue(Updater.isNewer(937, 936))
        assertFalse(Updater.isNewer(936, 936))
        assertFalse(Updater.isNewer(930, 936))
    }

    @Test
    fun startupPromptOffersOnlyNewerAndUnskippedVersion() {
        val info = Updater.parseManifest(manifest(version = "1.2.4", code = 124))
        assertTrue(Updater.shouldPromptAtStartup(info, currentCode = 123, skippedCode = 0))
        assertFalse(Updater.shouldPromptAtStartup(info, currentCode = 123, skippedCode = 124))
        assertFalse(Updater.shouldPromptAtStartup(info, currentCode = 124, skippedCode = 0))
        assertFalse(Updater.shouldPromptAtStartup(null, currentCode = 123, skippedCode = 0))
        // a newer release than the skipped one is offered again
        val newer = Updater.parseManifest(manifest(version = "1.2.5", code = 125))
        assertTrue(Updater.shouldPromptAtStartup(newer, currentCode = 123, skippedCode = 124))
    }

    @Test
    fun sha256MatchesJdkDigest() {
        val tmp = File(tempDir(), "payload.bin")
        tmp.writeBytes(payload)
        val jdk = java.security.MessageDigest.getInstance("SHA-256")
            .digest(payload).joinToString("") { "%02x".format(it) }
        assertEquals(jdk, payloadSha)
        assertEquals(jdk, Updater.sha256(tmp))
    }

    @Test
    fun storeVerifiedWritesApkAndReportsProgress() {
        val dir = tempDir()
        val info = Updater.parseManifest(manifest())
        val progress = mutableListOf<Int>()
        val out = Updater.storeVerified(
            ByteArrayInputStream(payload), info, dir,
            onProgress = { pct, _, _ -> progress.add(pct) },
        )
        assertEquals("HondaDiagnosticTool-1.2.3.apk", out.name)
        assertArrayEquals(payload, out.readBytes())
        assertTrue("progress callback was not called", progress.isNotEmpty())
        assertEquals(100, progress.last())
        assertFalse(File(dir, out.name + ".part").exists())
    }

    @Test
    fun storeVerifiedRejectsShaMismatchAndCleansUp() {
        val dir = tempDir()
        val info = Updater.parseManifest(manifest(sha = "0".repeat(64)))
        val e = assertThrows(IllegalStateException::class.java) {
            Updater.storeVerified(ByteArrayInputStream(payload), info, dir)
        }
        assertTrue(e.message!!.startsWith("sha256 mismatch"))
        assertEquals(0, dir.listFiles()?.size ?: 0)
    }

    @Test
    fun storeVerifiedRejectsSizeMismatchAndCleansUp() {
        val dir = tempDir()
        val info = Updater.parseManifest(manifest(size = payload.size.toLong() + 5))
        val e = assertThrows(IllegalStateException::class.java) {
            Updater.storeVerified(ByteArrayInputStream(payload), info, dir)
        }
        assertTrue(e.message!!.startsWith("size mismatch"))
        assertEquals(0, dir.listFiles()?.size ?: 0)
    }

    @Test
    fun storeVerifiedCancelLeavesNoFiles() {
        val dir = tempDir()
        val info = Updater.parseManifest(manifest())
        assertThrows(InterruptedException::class.java) {
            Updater.storeVerified(ByteArrayInputStream(payload), info, dir, cancel = { true })
        }
        assertEquals(0, dir.listFiles()?.size ?: 0)
    }

    @Test
    fun manifestWithoutExplicitUrlFallsBackToFileNextToManifest() {
        val info = Updater.parseManifest(manifest())
        assertNotNull(info.url)
        assertTrue(info.url.endsWith("/android/HondaDiagnosticTool.apk"))
    }

    @Test
    fun draftBuildChecksDraftThenOfficialAndOfficialOnlyOfficial() {
        assertEquals(
            listOf(Updater.DRAFT_MANIFEST_URL, Updater.OFFICIAL_MANIFEST_URL),
            Updater.manifestUrls("draft"),
        )
        assertEquals(listOf(Updater.OFFICIAL_MANIFEST_URL), Updater.manifestUrls("official"))
        // an unknown/blank channel never touches the draft channel
        assertEquals(listOf(Updater.OFFICIAL_MANIFEST_URL), Updater.manifestUrls(""))
        assertEquals("http://88.156.223.110/android/draft/manifest.json", Updater.DRAFT_MANIFEST_URL)
        assertEquals("http://88.156.223.110/android/manifest.json", Updater.OFFICIAL_MANIFEST_URL)
    }

    @Test
    fun draftManifestResolvesApkNextToDraftManifest() {
        val info = Updater.parseManifest(manifest(), Updater.DRAFT_MANIFEST_URL)
        assertEquals("http://88.156.223.110/android/draft/HondaDiagnosticTool.apk", info.url)
    }

    @Test
    fun newestUpdatePicksHighestNewerVersionAcrossChannels() {
        val draft = Updater.parseManifest(manifest(version = "0.9.127", code = 1027))
        val officialOld = Updater.parseManifest(manifest(version = "0.9.114", code = 1014))
        val officialNew = Updater.parseManifest(manifest(version = "0.9.128", code = 1028))
        // draft ahead: draft wins, official older build ignored
        assertEquals(draft, Updater.newestUpdate(1026, listOf(draft, officialOld)))
        // official overtakes the draft build: tester moves to the newer official release
        assertEquals(officialNew, Updater.newestUpdate(1026, listOf(draft, officialNew, officialOld)))
        // equal or older offers are not updates
        assertNull(Updater.newestUpdate(1027, listOf(draft, officialOld)))
        assertNull(Updater.newestUpdate(1027, emptyList()))
    }
}
