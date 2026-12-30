package pl.hvfr.hondadtool.session

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.hvfr.hondadtool.L10n
import java.io.File
import java.net.HttpURLConnection
import pl.hvfr.hondadtool.core.HttpNet
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Diagnostic event / error logger that persists runtime traces into filesDir/logs/app_debug.log.
 * Can be inspected in the app dialog, shared locally or uploaded directly to the server.
 */
object AppLogger {
    private val buffer = mutableListOf<String>()
    private const val MAX_MEMORY_LINES = 2000
    /** Upload the tail of the on-disk log (covers the whole ROM procedure);
     *  the in-memory buffer alone is far too small during live polling. */
    private const val MAX_UPLOAD_BYTES = 1024 * 1024
    private var logFile: File? = null
    private var logDir: File? = null
    private var pendingFile: File? = null
    private var pendingActive = false
    private var sessionLogFile: File? = null
    const val UPLOAD_URL = "http://88.156.223.110/android/upload_log.php"

    /**
     * Unique installation id (random UUID, persisted in SharedPreferences).
     * Set once by MainActivity at startup; visible in "O programie" and in the
     * header of every uploaded log, so server-side data can be matched to the
     * exact app installation that sent it.
     */
    @Volatile
    var installId: String = "UNKNOWN"

    fun init(filesDir: File) {
        val dir = File(filesDir, "logs")
        dir.mkdirs()
        logDir = dir
        logFile = File(dir, "app_debug.log")
        // a pending connection log left by a killed process is never a session
        runCatching { File(dir, "session_pending.comm.log").delete() }
        log("AppLogger initialized in ${logFile?.absolutePath}")
    }

    /**
     * Starts buffering communication lines for a connection attempt. Once the
     * ECU initialises and the session id is known, [bindSession] turns this
     * buffer into `session_<id>.comm.log`; a failed attempt is discarded so the
     * "last session" log always stays the last real session.
     */
    @Synchronized
    fun startPendingSession() {
        val dir = logDir ?: return
        runCatching { File(dir, "session_pending.comm.log").delete() }
        pendingFile = File(dir, "session_pending.comm.log")
        pendingActive = true
        sessionLogFile = null
    }

    /** Attaches the pending connection buffer to the newly created session [id]. */
    @Synchronized
    fun bindSession(id: Long) {
        val dir = logDir ?: return
        val target = File(dir, SessionLog.fileName(id))
        val pending = pendingFile
        if (pendingActive && pending != null && pending.isFile && pending.length() > 0L) {
            runCatching {
                if (target.exists()) target.delete()
                if (!pending.renameTo(target)) {
                    target.writeBytes(pending.readBytes())
                    pending.delete()
                }
            }
        } else if (pendingActive) {
            runCatching { pending?.delete() }
        }
        pendingActive = false
        pendingFile = null
        sessionLogFile = target
    }

    /** Ends the active session capture (the session comm log file stays on disk). */
    @Synchronized
    fun endSession() {
        sessionLogFile = null
    }

    /** Drops a failed connection attempt buffer. */
    @Synchronized
    fun discardPendingSession() {
        if (pendingActive) {
            val f = pendingFile
            runCatching { f?.delete() }
        }
        pendingActive = false
        pendingFile = null
    }

    fun sessionLogFile(id: Long): File? = logDir?.let { File(it, SessionLog.fileName(id)) }

    /** Stored communication log of session [id], or null when it has none yet. */
    @Synchronized
    fun getSessionLog(id: Long): String? {
        val f = sessionLogFile(id) ?: return null
        return runCatching {
            if (f.isFile && f.length() > 0L) f.readText(Charsets.UTF_8) else null
        }.getOrNull()
    }

    /**
     * Clears the stored communication log of session [id]. The file is truncated
     * to an empty marker (not deleted) so a cleared session stays empty and is
     * not reconstructed from the global app log fallback; active capture keeps
     * appending new lines to it.
     */
    @Synchronized
    fun clearSessionLog(id: Long) {
        val f = sessionLogFile(id) ?: return
        runCatching { f.writeText("", Charsets.UTF_8) }
    }

    @Synchronized
    fun log(tag: String, message: String) {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        val line = "[$stamp] [$tag] $message"
        if (buffer.size >= MAX_MEMORY_LINES) {
            buffer.removeAt(0)
        }
        buffer.add(line)
        logFile?.let { f ->
            runCatching {
                f.appendText(line + "\n", Charsets.UTF_8)
            }
        }
        val sessionTarget = sessionLogFile ?: if (pendingActive) pendingFile else null
        sessionTarget?.let { f ->
            runCatching {
                f.appendText(line + "\n", Charsets.UTF_8)
            }
        }
    }

    fun log(message: String) = log("APP", message)

    @Synchronized
    fun getRecentLog(): String {
        return if (buffer.isEmpty()) L10n.tr("(brak wpisów w logu)") else buffer.joinToString("\n")
    }

    @Synchronized
    fun getLogFile(): File? = logFile

    /** Tail of the on-disk app log (up to [maxBytes]) without the upload header. */
    @Synchronized
    fun getDiskLog(maxBytes: Long = 4L * 1024 * 1024): String {
        val f = logFile
        return if (f != null && f.isFile && f.length() > 0L) {
            runCatching {
                java.io.RandomAccessFile(f, "r").use { raf ->
                    val len = raf.length()
                    val start = maxOf(0L, len - maxBytes)
                    raf.seek(start)
                    val bytes = ByteArray((len - start).toInt())
                    raf.readFully(bytes)
                    val s = String(bytes, Charsets.UTF_8)
                    if (start > 0L) s.substringAfter('\n', s) else s
                }
            }.getOrNull() ?: getRecentLog()
        } else getRecentLog()
    }

    private fun withUploadHeader(tail: String): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        return buildString {
            appendLine("=== Honda Diagnostic Tool — log diagnostyczny ===")
            appendLine("APP-ID: $installId")
            appendLine("Wersja: ${pl.hvfr.hondadtool.BuildConfig.VERSION_NAME} (versionCode ${pl.hvfr.hondadtool.BuildConfig.VERSION_CODE})")
            appendLine("Wysłano: $stamp")
            appendLine("=====================================================")
            append(tail)
        }
    }

    /** Full-disk tail (up to [MAX_UPLOAD_BYTES]) for diagnostics upload,
     *  prefixed with a header carrying the unique APP-ID. */
    @Synchronized
    fun getUploadText(): String {
        val tail = getDiskLog(MAX_UPLOAD_BYTES.toLong()).let {
            if (it.isNotBlank()) it else getRecentLog()
        }
        return withUploadHeader(tail)
    }

    @Synchronized
    fun clear() {
        buffer.clear()
        logFile?.delete()
    }

    /**
     * Upload current log directly to the server endpoint via HTTP POST.
     * Returns a status message string for the UI.
     */
    suspend fun uploadToServer(textOverride: String? = null): String = withContext(Dispatchers.IO) {
        // pusty/krótki textOverride (np. sesja bez wpisu komunikacji) ->
        // wyślij pełny log z dysku, żeby nic nie przepadło
        val override = textOverride?.takeIf { it.length >= 400 }
        val text = if (override != null) withUploadHeader(override) else getUploadText()
        try {
            val conn = HttpNet.open(URL(UPLOAD_URL)).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Content-Type", "text/plain; charset=utf-8")
            }
            conn.outputStream.use { os ->
                os.write(text.toByteArray(Charsets.UTF_8))
            }
            val code = conn.responseCode
            if (code in 200..299) {
                val resp = conn.inputStream.bufferedReader().readText()
                log("UPLOAD", "Log wysłany pomyślnie na serwer ($code): $resp")
                L10n.tr("Wysłano na serwer pomyślnie ✓")
            } else {
                val err = L10n.tr("Błąd serwera HTTP ") + code +
                    " (sieć: ${HttpNet.lastChoice})"
                log("UPLOAD_ERR", err)
                err
            }
        } catch (e: Exception) {
            val err = L10n.tr("Błąd wysyłania: ") + (e.message?.take(80) ?: "") +
                " (sieć: ${HttpNet.lastChoice})"
            log("UPLOAD_ERR", err)
            err
        }
    }
}

