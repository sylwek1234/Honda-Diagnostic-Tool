package pl.hvfr.hondadtool.core

/**
 * Honda K-Line frame building and parsing (Keihin PEP/SPC family).
 *
 * Port of core/frames.py (GPL-3.0-or-later).
 *
 * Frame layout:
 *     request:   TYPE...  LEN  DATA...  CKSUM
 *     response:  TYPE'...  LEN  DATA...  CKSUM
 *
 *     TYPE' = request TYPE per byte & 0x0F (e.g. 0x72 -> 0x02, 0xFE -> 0x0E)
 *     LEN   = total frame length (including TYPE, LEN and CKSUM bytes)
 *     DATA  = responses start with an echo of the request DATA, then payload
 *
 * Wake-up: K-line low 70 ms, high >=120 ms, then frame FE 04 72 8C
 * (expected answer 0E 04 72 7C), then 72 05 00 F0 99 (answer 02 04 00 FA).
 */
object Frames {
    const val WAKE_TYPE = 0xFE
    const val TYPE_DIAG = 0x72

    // Request DATA payloads (after the TYPE header)
    const val CMD_ENTER_DIAG = 0x00
    const val CMD_CLEAR_DTC = 0x70
    const val CMD_READ_TABLE = 0x71
    const val CMD_READ_RANGE = 0x72
    const val CMD_SECURITY = 0x27
    const val CMD_FLASH_READ = 0x82

    const val DIAG_MODE_NORMAL = 0xF0
    const val DIAG_MODE_ENHANCED = 0xF1

    /** Honda 8-bit checksum: two's complement of the byte sum. */
    fun checksumHonda(data: ByteArray): Int {
        var s = 0
        for (b in data) s += b.toInt() and 0xFF
        return ((s xor 0xFF) + 1) and 0xFF
    }

    /** Carry-flag checksum used by flash write blocks (HondaECU: checksum8bit). */
    fun checksumCarry(data: ByteArray): Int {
        var s = 0
        for (b in data) s += b.toInt() and 0xFF
        return 0xFF - ((s - 1) shr 8)
    }

    /** Build a complete request frame (with length and checksum). */
    fun buildRequest(mtype: ByteArray, data: ByteArray = ByteArray(0)): ByteArray {
        val size = 0x02 + mtype.size + data.size
        val msg = ByteArray(mtype.size + 1 + data.size)
        mtype.copyInto(msg)
        msg[mtype.size] = size.toByte()
        data.copyInto(msg, mtype.size + 1)
        return msg + byteArrayOf(checksumHonda(msg).toByte())
    }

    /** Expected response TYPE for a given request TYPE (each byte & 0x0F). */
    fun responseTypeFor(mtype: ByteArray): ByteArray = ByteArray(mtype.size) { i ->
        (mtype[i].toInt() and 0x0F).toByte()
    }

    /** True when the frame checksum is valid (sum incl. checksum == 0 mod 256). */
    fun validateFrame(frame: ByteArray): Boolean {
        if (frame.size < 3) return false
        var s = 0
        for (b in frame) s += b.toInt() and 0xFF
        return (s and 0xFF) == 0
    }

    fun hexdump(data: ByteArray): String =
        data.joinToString(" ") { "%02X".format(it) }
}
