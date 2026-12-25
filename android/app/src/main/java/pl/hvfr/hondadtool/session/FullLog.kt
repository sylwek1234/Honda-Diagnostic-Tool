package pl.hvfr.hondadtool.session

import pl.hvfr.hondadtool.L10n
import pl.hvfr.hondadtool.core.DtcDb
import pl.hvfr.hondadtool.core.GearPos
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
        sb.appendLine(L10n.fullLogTitle(appVersion))
        sb.appendLine(L10n.shareGenerated(generated))
        sb.appendLine("-".repeat(64))
        sb.appendLine(L10n.tr("Sesja: #") + session.meta.id)
        sb.appendLine("Etykieta: ${session.meta.label.ifBlank { "-" }}")
        sb.appendLine("ECM ID: ${session.meta.ecmId.ifBlank { "-" }}")
        sb.appendLine(L10n.tr("Rozpoczęto:") + " " + session.meta.started)
        sb.appendLine(L10n.tr("Zakończono:") + " " + (session.meta.ended ?: L10n.tr("(trwa)")))
        sb.appendLine(L10n.tr("Próbki:") + " " + session.samples.size)
        sb.appendLine(L10n.tr("Zdarzenia DTC:") + " " + session.dtcEvents.size)
        sb.appendLine("-".repeat(64))
        sb.appendLine(L10n.tr("ZDARZENIA DTC:"))
        if (session.dtcEvents.isEmpty()) {
            sb.appendLine(L10n.tr("(brak)"))
        }
        for (e in session.dtcEvents) {
            if (e.action == "read") {
                if (e.codes.isEmpty()) {
                    sb.appendLine(L10n.fullLogReadNone(e.ts))
                } else {
                    sb.appendLine(L10n.fullLogReadCodes(e.ts, e.codes.size))
                    for (c in e.codes) {
                        sb.appendLine("    0x%02X - %s".format(c, DtcDb.describe(c)))
                    }
                }
            } else {
                val list = e.codes.joinToString(" ") { "0x%02X".format(it) }.ifBlank { L10n.tr("brak") }
                sb.appendLine("[${e.ts}] ${e.action.uppercase(Locale.US)}: $list")
            }
        }
        sb.appendLine("-".repeat(64))
        sb.appendLine(L10n.fullLogSamples(session.samples.size))
        sb.appendLine("ts\trpm\tect_c\tthrottle_pct\tmap_mbar\tbattery_v\tspeed_kmh\tinjector_ms\tignition_deg\tiat_c\tfuel_lh\tgear")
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
                    GearPos.label(s.gear) ?: "-",
                ).joinToString("\t")
            )
        }
        return sb.toString()
    }

    /**
     * ONE combined session log: the readable data part (metadata, DTC, samples)
     * followed by the raw communication log (TX/RX frames) of the same session.
     * Shown by the history "Log sesji" button, shared by "Udostępnij" and
     * uploaded to the server from that view — [commLog] may be null for old
     * sessions without a stored communication log.
     */
    fun buildCombined(
        session: SavedSession,
        appVersion: String,
        generated: String,
        commLog: String?,
    ): String = buildString {
        append(build(session, appVersion, generated))
        appendLine()
        appendLine("-".repeat(64))
        appendLine(L10n.tr("LOG KOMUNIKACJI (ramki TX/RX):"))
        if (commLog.isNullOrBlank()) {
            appendLine(L10n.tr("(brak)"))
        } else {
            append(commLog.trimEnd())
            appendLine()
        }
    }

    private fun fmt1(v: Double) = String.format(Locale.US, "%.1f", v)
    private fun fmt2(v: Double) = String.format(Locale.US, "%.2f", v)
}

/** Shareable report of the last DTC read (codes + descriptions). */
object DtcReport {
    fun build(dtcs: List<Int>, appVersion: String, generated: String): String {
        val sb = StringBuilder()
        sb.appendLine(L10n.shareDtcTitle(appVersion, generated))
        sb.appendLine(L10n.shareGenerated(generated))
        sb.appendLine("-".repeat(64))
        if (dtcs.isEmpty()) {
            sb.appendLine(L10n.shareDtcNone())
        } else {
            sb.appendLine(L10n.shareDtcCodes(dtcs.size))
            for (code in dtcs) {
                sb.appendLine("  0x%02X (%d) — %s".format(code, code, DtcDb.describe(code)))
            }
        }
        return sb.toString()
    }
}
