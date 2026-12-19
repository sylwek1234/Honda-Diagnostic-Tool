package pl.hvfr.hondadtool.core

import pl.hvfr.hondadtool.L10n

/**
 * Preliminary descriptions of Honda PGM-FI DTC codes (PEP/SPC family),
 * ported from the Windows app core/dtc_db.py. Shared reports include the
 * code, its hex form and this short description. Language-aware: the
 * description follows the app language (L10n).
 */
object DtcDb {
    // code -> (Polish description, optional note)
    private val PL: Map<Int, Pair<String, String>> = mapOf(
        1 to ("Czujnik MAP" to ""),
        7 to ("Czujnik temperatury płynu (ECT)" to ""),
        8 to ("Czujnik położenia przepustnicy (TPS)" to ""),
        9 to ("Czujnik temperatury dolotu (IAT)" to ""),
        11 to ("Czujnik prędkości (VSS)" to ""),
        12 to ("Wtryskiwacz" to ""),
        21 to ("Sonda lambda #1 (O2)" to "typowe przy wyłączonej lambdzie w mapie"),
        23 to ("Sonda lambda #2 (O2)" to "typowe przy wyłączonej lambdzie w mapie"),
        29 to ("Układ zapłonowy / sygnał ICM" to ""),
        33 to ("Pamięć ECM (EEPROM)" to ""),
    )

    // code -> (English description, optional note)
    private val EN: Map<Int, Pair<String, String>> = mapOf(
        1 to ("MAP sensor" to ""),
        7 to ("ECT sensor" to ""),
        8 to ("TPS sensor" to ""),
        9 to ("IAT sensor" to ""),
        11 to ("Vehicle speed sensor" to ""),
        12 to ("Injector" to ""),
        21 to ("O2 sensor #1" to "typical with the lambda disabled in the map"),
        23 to ("O2 sensor #2" to "typical with the lambda disabled in the map"),
        29 to ("Ignition control module" to ""),
        33 to ("ECM EEPROM" to ""),
    )

    private fun table(): Map<Int, Pair<String, String>> = if (L10n.isEn) EN else PL

    fun name(code: Int): String = table()[code]?.first ?: L10n.tr("nieznany kod")

    fun note(code: Int): String = table()[code]?.second ?: ""

    fun describe(code: Int): String {
        val d = table()[code] ?: return "$code (${L10n.tr("nieznany kod")})"
        val note = d.second
        return "$code (${d.first})" + if (note.isNotBlank()) " [$note]" else ""
    }
}
