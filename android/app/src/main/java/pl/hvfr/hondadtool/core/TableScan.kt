package pl.hvfr.hondadtool.core

/**
 * Pure formatting for the table scanner (0x00-0xFF) — port of the Windows
 * ``worker._run_table_scan`` output (JSON + human-readable TXT). No Android
 * or Compose imports, so it is unit-testable.
 *
 * results maps table id -> hex payload string ("" = table does not exist /
 * no response).
 */
object TableScan {
    const val FIRST_TID = 0x00
    const val LAST_TID = 0xFF

    /** Raw payload as space-separated uppercase hex ("11 36 21 ..."). */
    fun hex(payload: ByteArray): String =
        payload.joinToString(" ") { "%02X".format(it) }

    /** Human-readable report, one line per table (Windows .txt format). */
    fun txt(results: Map<Int, String>): String = buildString {
        for (tid in FIRST_TID..LAST_TID) {
            val h = results[tid] ?: ""
            append("0x%02X%s: %s\n".format(tid, if (h.isNotEmpty()) " <-- " else "", h.ifEmpty { "(empty)" }))
        }
    }.trimEnd('\n')

    /** JSON object {"0x00": "11 36 ...", ...} (Windows .json format). */
    fun json(results: Map<Int, String>): String = buildString {
        append("{\n")
        val last = LAST_TID
        for (tid in FIRST_TID..last) {
            val h = results[tid] ?: ""
            append("  \"0x%02X\": %s%s\n".format(tid, "\"$h\"", if (tid == last) "" else ","))
        }
        append("}")
    }

    /** Number of tables that answered with a non-empty payload. */
    fun responding(results: Map<Int, String>): Int =
        (FIRST_TID..LAST_TID).count { (results[it] ?: "").isNotEmpty() }
}
