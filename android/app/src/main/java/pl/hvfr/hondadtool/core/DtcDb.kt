package pl.hvfr.hondadtool.core

/**
 * Preliminary descriptions of Honda PGM-FI DTC codes (PEP/SPC family),
 * ported from the Windows app core/dtc_db.py. Shared reports include the
 * code, its hex form and this short description.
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

    fun name(code: Int): String = PL[code]?.first ?: "nieznany kod"

    fun note(code: Int): String = PL[code]?.second ?: ""

    fun describe(code: Int): String {
        val d = PL[code] ?: return "$code (nieznany kod)"
        val note = d.second
        return "$code (${d.first})" + if (note.isNotBlank()) " [$note]" else ""
    }
}
