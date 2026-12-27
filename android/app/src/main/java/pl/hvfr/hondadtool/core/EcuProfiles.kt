package pl.hvfr.hondadtool.core

/**
 * Known Honda ECU profiles. A profile is selected automatically at connect
 * time from the calibration ID (bytes 0–4 of table 0x00 / ECM ID) and can be
 * overridden per connection from the "Model ECU…" menu (Settings → next
 * connect). New Honda models are added by appending an [EcuProfile] to
 * [EcuProfiles.KNOWN] — the menu and auto-detection pick them up.
 *
 * Calibration IDs observed in the field / public sources:
 *  - VFR800F RC79 (38770-MJM, Keihin PEP/SPC): `01017A0103`,
 *  - VFR1200X Crosstourer DCT (38770-MGH-N12, Keihin SH7058): `08017D0101`
 *    (MCU Innovations lists `08017D0301` for other N12 variants).
 */
data class EcuProfile(
    val id: String,
    val name: String,
    val calIds: Set<String>,
    /** Live-table probe order for [HondaEcu.detectLiveTableOrNull]. */
    val liveCandidates: List<Int>,
)

object EcuProfiles {
    val VFR800F = EcuProfile(
        id = "vfr800f",
        name = "VFR800F (RC79)",
        calIds = setOf("01017A0103"),
        liveCandidates = listOf(0x11, 0x17, 0x13, 0x10),
    )
    val VFR1200X = EcuProfile(
        id = "vfr1200x",
        name = "VFR1200X Crosstourer (MGH)",
        calIds = setOf("08017D0101", "08017D0301"),
        liveCandidates = listOf(0x16, 0x66),
    )

    /** VT1300CT (VT1300, ECU Keihin 38770-MFR-673, scan 2026-12-27):
     *  live 0x11 (20 B, VFR800F layout + 3 tail bytes) + twin 0x61. */
    val VT1300CT = EcuProfile(
        id = "vt1300ct",
        name = "VT1300CT (VT1300)",
        calIds = setOf("01007B0402"),
        liveCandidates = listOf(0x11, 0x61),
    )

    /** User-selectable profiles — the menu lists these (new models go here). */
    val KNOWN = listOf(VFR800F, VFR1200X, VT1300CT)

    /** Settings value meaning "detect automatically" (default). */
    const val AUTO = "auto"

    /** Hex calibration ID (10 chars) from the first 5 bytes of the ECM ID payload. */
    fun calIdOf(ecmPayload: ByteArray?): String? {
        if (ecmPayload == null || ecmPayload.size < 5) return null
        return ecmPayload.take(5).joinToString("") { "%02X".format(it) }
    }

    /** Profile by settings ID; null = no forced profile (auto detection). */
    fun byIdOrNull(id: String?): EcuProfile? = KNOWN.firstOrNull { it.id == id }

    /** Auto-detection from the calibration ID; null when the ECU is unknown. */
    fun detectByCalId(calId: String?): EcuProfile? {
        if (calId.isNullOrBlank()) return null
        return KNOWN.firstOrNull { calId in it.calIds }
    }

    /**
     * Fallback classification when the calibration ID is unknown: by the live
     * table that actually answered (null = diagnostic mode / unknown ECU).
     */
    fun refineByTable(table: Int?): EcuProfile? = when (table) {
        in VFR800F.liveCandidates -> VFR800F
        in VFR1200X.liveCandidates -> VFR1200X
        else -> null
    }
}
