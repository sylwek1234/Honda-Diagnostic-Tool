package pl.hvfr.hondadtool.session

import java.io.File

/**
 * The bundled demo session — a real 15-minute VFR800F (RC79) ride with the
 * first 40 samples trimmed (asset `sample_session.hvfr`, fixed id 1, label
 * "PRZYKŁAD"). It is copied into the session history on the first app start
 * so Replay/history can be tried without a bike. The fixed id makes it
 * COEXIST with the user's original recording of the same ride.
 *
 * If the user deletes it, the "sample_session_v2_added" prefs flag (set by
 * the caller) keeps it from coming back on the next start.
 *
 * Pure file logic — unit-tested in SampleSessionTest.
 */
object SampleSession {
    const val ASSET = "sample_session.hvfr"
    const val ID = 1L
    const val FILE_NAME = "session_1.hvfr"   // id inside meta.json
    const val LABEL = "PRZYKŁAD"

    /** Where the demo session lives in the history directory. */
    fun targetFile(sessionsDir: File): File = File(sessionsDir, FILE_NAME)

    /**
     * Copies the bundled demo session into [sessionsDir] unless it is already
     * there; returns true when the file was created now. [assetBytes] is lazy
     * so the APK asset is only read when actually needed.
     */
    fun ensure(sessionsDir: File, assetBytes: () -> ByteArray): Boolean {
        if (targetFile(sessionsDir).isFile) return false
        sessionsDir.mkdirs()
        val tmp = File(sessionsDir, "$FILE_NAME.tmp")
        tmp.writeBytes(assetBytes())
        val target = targetFile(sessionsDir)
        if (!tmp.renameTo(target)) {
            target.writeBytes(tmp.readBytes())
            tmp.delete()
        }
        return true
    }
}
