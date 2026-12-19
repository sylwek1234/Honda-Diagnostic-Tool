package pl.hvfr.hondadtool.session

import pl.hvfr.hondadtool.core.DtcDb
import java.io.File
import java.util.Locale

/** Text log files kept on disk (default on; can be disabled in Settings). */
class LogArchive(val dir: File) {
    fun fileFor(id: Long): File = File(dir, logFileName(id))

    fun save(session: SavedSession, appVersion: String, generated: String = nowStamp()): File {
        dir.mkdirs()
        val f = fileFor(session.meta.id)
        f.writeText(FullLog.build(session, appVersion, generated), Charsets.UTF_8)
        return f
    }
}

fun logFileName(id: Long): String = "session_$id.log"

/** Human-readable full session log (metadata + DTC events + every sample). */
object FullLog {
    fun build(session: SavedSession, appVersion: String, generated: String): String {
        val sb = StringBuilder()
        sb.appendLine("Honda Diagnostic Tool v$appVersion - pełny log sesji")
        sb.appendLine("Wygenerowano: $generated")
        sb.appendLine("-".repeat(64))
        sb.appendLine("Sesja: #${session.meta.id}")
        sb.appendLine("Etykieta: ${session.meta.label.ifBlank { "-" }}")
        sb.appendLine("ECM ID: ${session.meta.ecmId.ifBlank { "-" }}")
        sb.appendLine("Rozpoczęto: ${session.meta.started}")
        sb.appendLine("Zakończono: ${session.meta.ended ?: "(trwa)"}")
        sb.appendLine("Próbki: ${session.samples.size}")
        sb.appendLine("Zdarzenia DTC: ${session.dtcEvents.size}")
        sb.appendLine("-".repeat(64))
        sb.appendLine("ZDARZENIA DTC:")
        if (session.dtcEvents.isEmpty()) {
            sb.appendLine("(brak)")
        }
        for (e in session.dtcEvents) {
            if (e.action == "read") {
                if (e.codes.isEmpty()) {
                    sb.appendLine("[${e.ts}] ODCZYT: brak zapisanych błędów")
                } else {
                    sb.appendLine("[${e.ts}] ODCZYT - kody błędów (${e.codes.size}):")
                    for (c in e.codes) {
                        sb.appendLine("    0x%02X - %s".format(c, DtcDb.describe(c)))
                    }
                }
            } else {
                val list = e.codes.joinToString(" ") { "0x%02X".format(it) }.ifBlank { "brak" }
                sb.appendLine("[${e.ts}] ${e.action.uppercase(Locale.US)}: $list")
            }
        }
        sb.appendLine("-".repeat(64))
        sb.appendLine("PRÓBKI (${session.samples.size}):")
        sb.appendLine("ts\trpm\tect_c\tthrottle_pct\tmap_mbar\tbattery_v\tspeed_kmh\tinjector_ms\tignition_deg\tiat_c\tfuel_lh")
        for (s in session.samples) {
            sb.appendLine(
                listOf(
                    formatTimestamp(s.ts),
                    s.rpm.toString(),
                    fmt1(s.ect),
                    fmt1(s.tps),
                    s.map.toString(),
                    fmt1(s.bat),
                    s.speed.toString(),
                    fmt2(s.inj),
                    fmt1(s.ign),
                    fmt1(s.iat),
                    fmt2(s.fuel),
                ).joinToString("\t")
            )
        }
        return sb.toString()
    }

    private fun fmt1(v: Double) = String.format(Locale.US, "%.1f", v)
    private fun fmt2(v: Double) = String.format(Locale.US, "%.2f", v)
}

/** Shareable report of the last DTC read (codes + descriptions). */
object DtcReport {
    fun build(dtcs: List<Int>, appVersion: String, generated: String): String {
        val sb = StringBuilder()
        sb.appendLine("Honda Diagnostic Tool v$appVersion - odczyt błędów DTC")
        sb.appendLine("Wygenerowano: $generated")
        sb.appendLine("-".repeat(64))
        if (dtcs.isEmpty()) {
            sb.appendLine("Odczyt DTC: brak zapisanych błędów ✓")
        } else {
            sb.appendLine("Odczyt DTC — kody błędów (${dtcs.size}):")
            for (code in dtcs) {
                sb.appendLine("  0x%02X (%d) — %s".format(code, code, DtcDb.describe(code)))
            }
        }
        return sb.toString()
    }
}
