package pl.hvfr.hondadtool.session

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.hvfr.hondadtool.L10n
import java.io.File
import java.net.HttpURLConnection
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
        logFile = File(dir, "app_debug.log")
        log("AppLogger initialized in ${logFile?.absolutePath}")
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
    }

    fun log(message: String) = log("APP", message)

    @Synchronized
    fun getRecentLog(): String {
        return if (buffer.isEmpty()) L10n.tr("(brak wpisów w logu)") else buffer.joinToString("\n")
    }

    @Synchronized
    fun getLogFile(): File? = logFile

    /** Full-disk tail (up to [MAX_UPLOAD_BYTES]) for diagnostics upload,
     *  prefixed with a header carrying the unique APP-ID. */
    @Synchronized
    fun getUploadText(): String {
        val f = logFile
        val fromDisk = if (f != null && f.isFile && f.length() > 0L) {
            runCatching {
                java.io.RandomAccessFile(f, "r").use { raf ->
                    val len = raf.length()
                    val start = maxOf(0L, len - MAX_UPLOAD_BYTES)
                    raf.seek(start)
                    val bytes = ByteArray((len - start).toInt())
                    raf.readFully(bytes)
                    val s = String(bytes, Charsets.UTF_8)
                    if (start > 0L) s.substringAfter('\n', s) else s
                }
            }.getOrNull()
        } else null
        val tail = if (!fromDisk.isNullOrBlank()) fromDisk else getRecentLog()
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

    @Synchronized
    fun clear() {
        buffer.clear()
        logFile?.delete()
    }

    /**
     * Upload current log directly to the server endpoint via HTTP POST.
     * Returns a status message string for the UI.
     */
    suspend fun uploadToServer(): String = withContext(Dispatchers.IO) {
        val text = getUploadText()
        try {
            val conn = (URL(UPLOAD_URL).openConnection() as HttpURLConnection).apply {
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
                val err = L10n.tr("Błąd serwera HTTP ") + code
                log("UPLOAD_ERR", err)
                err
            }
        } catch (e: Exception) {
            val err = L10n.tr("Błąd wysyłania: ") + (e.message?.take(80) ?: "")
            log("UPLOAD_ERR", err)
            err
        }
    }
}

