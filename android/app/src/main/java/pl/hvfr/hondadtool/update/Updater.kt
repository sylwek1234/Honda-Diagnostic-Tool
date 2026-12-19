package pl.hvfr.hondadtool.update

import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Self-update from the project's static server (nginx on 88.156.223.110).
 *
 * Manifest: http://88.156.223.110/android/manifest.json
 * Its directory on the server: /var/www/BACKUP/HondaDiagnosticTool
 *
 * Pure JVM code (no Android classes) - unit-testable.
 */
object Updater {
    const val MANIFEST_URL = "http://88.156.223.110/android/manifest.json"
    const val USER_AGENT = "HondaDiagnosticTool-Android"

    /** App version appended to the User-Agent (set by MainActivity at startup),
     *  so the server-side download logger can identify the checking device. */
    @Volatile
    var clientVersion: String = ""
    private const val MAX_MANIFEST_BYTES = 1024 * 1024
    private const val CHUNK = 64 * 1024
    private const val CHUNK_TIMEOUT_MS = 30_000

    data class UpdateInfo(
        val version: String,
        val versionCode: Int,
        val url: String,
        val sha256: String,
        val size: Long,
        val notesPl: String,
        val notesEn: String,
    )

    private val SHA_RE = Regex("[0-9a-f]{64}")

    /** Parse + validate a manifest JSON. Throws IllegalArgumentException when broken. */
    fun parseManifest(json: String, baseUrl: String = MANIFEST_URL): UpdateInfo {
        val o = JSONObject(json)
        val version = o.optString("version").trim()
        val code = o.optInt("versionCode", 0)
        val sha = o.optString("sha256").trim().lowercase()
        if (version.isEmpty()) throw IllegalArgumentException("manifest: missing version")
        if (code <= 0) throw IllegalArgumentException("manifest: missing versionCode")
        if (!SHA_RE.matches(sha)) throw IllegalArgumentException("manifest: invalid sha256")
        val file = o.optString("file").trim().ifEmpty { "HondaDiagnosticTool.apk" }
        val explicit = o.optString("url").trim()
        val url = if (explicit.isNotEmpty()) explicit else resolve(baseUrl, file)
        val notes = o.optString("notes")
        return UpdateInfo(
            version = version,
            versionCode = code,
            url = url,
            sha256 = sha,
            size = o.optLong("size", 0L),
            notesPl = o.optString("notes_pl").ifEmpty { notes },
            notesEn = o.optString("notes_en").ifEmpty { notes },
        )
    }

    private fun resolve(base: String, file: String): String =
        try {
            URL(URL(base), file).toString()
        } catch (_: Exception) {
            base.substringBeforeLast('/') + "/" + file
        }

    fun isNewer(remoteCode: Int, currentCode: Int): Boolean = remoteCode > currentCode

    /**
     * Startup auto-update prompt: offer the new version only when it is newer
     * than the installed one and the user has not skipped this exact versionCode.
     * Skipping is remembered across launches; the manual "Aktualizacje..." menu
     * still lets the user install a skipped version at any time.
     */
    fun shouldPromptAtStartup(info: UpdateInfo?, currentCode: Int, skippedCode: Int): Boolean =
        info != null && isNewer(info.versionCode, currentCode) && info.versionCode != skippedCode

    /** Fetch the manifest over HTTP(S). */
    fun fetchManifest(url: String = MANIFEST_URL, timeoutMs: Int = 8_000): UpdateInfo {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            requestMethod = "GET"
            setRequestProperty("User-Agent",
                USER_AGENT + if (clientVersion.isNotEmpty()) "/$clientVersion" else "")
            setRequestProperty("Cache-Control", "no-cache")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            val bytes = conn.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(4096)
                while (out.size() < MAX_MANIFEST_BYTES) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
            return parseManifest(bytes.toString(Charsets.UTF_8), url)
        } finally {
            conn.disconnect()
        }
    }

    /** Return the remote update only when it is newer than [currentCode]. */
    fun checkForUpdate(currentCode: Int, url: String = MANIFEST_URL, timeoutMs: Int = 8_000): UpdateInfo? {
        val info = fetchManifest(url, timeoutMs)
        return if (isNewer(info.versionCode, currentCode)) info else null
    }

    fun sha256(data: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(CHUNK)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Stream [input] into [destDir], verifying declared size and SHA-256.
     * Layout: writes `.part`, verifies, then renames to
     * `HondaDiagnosticTool-<version>.apk`. Any failure deletes both files.
     *
     * [onProgress] gets (percent, bytesDone, bytesTotal); [cancel] returning
     * true aborts with InterruptedException.
     */
    fun storeVerified(
        input: InputStream,
        info: UpdateInfo,
        destDir: File,
        onProgress: (Int, Long, Long) -> Unit = { _, _, _ -> },
        cancel: () -> Boolean = { false },
    ): File {
        destDir.mkdirs()
        val safeVersion = info.version.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val finalFile = File(destDir, "HondaDiagnosticTool-$safeVersion.apk")
        val part = File(destDir, finalFile.name + ".part")
        finalFile.delete()
        val digest = MessageDigest.getInstance("SHA-256")
        var done = 0L
        var lastPct = -1
        try {
            FileOutputStream(part).use { out ->
                val buf = ByteArray(CHUNK)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    digest.update(buf, 0, n)
                    done += n
                    val pct = if (info.size > 0) ((done * 100) / info.size).toInt() else -1
                    if (pct != lastPct) {
                        lastPct = pct
                        onProgress(pct, done, info.size)
                    }
                    if (cancel()) throw InterruptedException("download cancelled")
                }
            }
            if (info.size > 0 && done != info.size) {
                throw IllegalStateException("size mismatch: got $done, expected ${info.size}")
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (actual != info.sha256) {
                throw IllegalStateException("sha256 mismatch: got $actual")
            }
            if (!part.renameTo(finalFile)) {
                part.copyTo(finalFile, overwrite = true)
                part.delete()
            }
            return finalFile
        } catch (e: Exception) {
            part.delete()
            finalFile.delete()
            throw e
        }
    }

    /** Download the APK over HTTP(S) with size + SHA-256 verification. */
    fun download(
        info: UpdateInfo,
        destDir: File,
        onProgress: (Int, Long, Long) -> Unit = { _, _, _ -> },
        cancel: () -> Boolean = { false },
        timeoutMs: Int = CHUNK_TIMEOUT_MS,
    ): File {
        val conn = (URL(info.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            requestMethod = "GET"
            setRequestProperty("User-Agent",
                USER_AGENT + if (clientVersion.isNotEmpty()) "/$clientVersion" else "")
            setRequestProperty("Cache-Control", "no-cache")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            return conn.inputStream.use { input ->
                storeVerified(input, info, destDir, onProgress, cancel)
            }
        } finally {
            conn.disconnect()
        }
    }
}
