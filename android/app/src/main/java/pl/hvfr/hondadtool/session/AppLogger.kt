package pl.hvfr.hondadtool.session

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Diagnostic event / error logger that persists runtime traces into filesDir/logs/app_debug.log.
 * Can be inspected in the app dialog and shared with one click.
 */
object AppLogger {
    private val buffer = mutableListOf<String>()
    private const val MAX_MEMORY_LINES = 500
    private var logFile: File? = null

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
        return if (buffer.isEmpty()) "(brak wpisów w logu)" else buffer.joinToString("\n")
    }

    @Synchronized
    fun getLogFile(): File? = logFile

    @Synchronized
    fun clear() {
        buffer.clear()
        logFile?.delete()
    }
}
