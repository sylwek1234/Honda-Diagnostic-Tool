package pl.hvfr.hondadtool.core

import pl.hvfr.hondadtool.session.AppLogger
import pl.hvfr.hondadtool.transport.Transport
import kotlin.system.measureNanoTime

/**
 * Honda ECU session: wake-up, init, live tables, DTC (PEP/SPC family).
 * Port of core/protocol/honda.py.
 */
class HondaEcu(val link: KLineLink) {
    var initialized = false
    var liveTable: Int? = null
    var lastActivityMs = 0L

    companion object {
        // Candidate "main" live tables, richest first (HondaECU auto-detects
        // alike). 0x16/0x66 = 38770-MGH (VFR1200X Crosstourer, 26 B) — probed
        // LAST so VFR800F-family ECUs always match their own tables first.
        val LIVE_TABLE_CANDIDATES = listOf(0x11, 0x17, 0x13, 0x10, 0x16, 0x66)
        val O2_TABLES = mapOf(1 to 0x20, 2 to 0x21)

        /** Gear/shifter-drum table (discovered 2026-12-24, byte[2] = position). */
        const val GEAR_TABLE = 0xD1
        private const val MAX_IDLE_MS = 1200L

        /** High time after a wake pulse (break or zero-byte), like HondaECU 130 ms. */
        const val WAKE_HIGH_ZERO_MS = 130L

        /** Timeout for the first WAKE response - generous, the ECU is still booting. */
        const val WAKE_TIMEOUT_MS = 1000

        /**
         * Live telemetry polling: fail fast (2 attempts x 300 ms) so a dead ECU
         * link flips the status/top bar within about a second; the next poll
         * retries anyway, so long retry loops would only delay the indication.
         */
        const val LIVE_READ_RETRIES = 1
        const val LIVE_READ_TIMEOUT_MS = 300
        /** Wake attempts per live recovery cycle (first break, then zero-byte pulse). */
        const val LIVE_WAKE_ATTEMPTS = 2
    }

    /** Wake the ECU and enter diagnostic mode.
     *
     * Two wake methods alternate between attempts (like HondaECU / TunerPro):
     *  1. UART break pulse: K low 70 ms, high >=130 ms,
     *  2. zero-byte pulse: 80 x 0x00 at 10400 baud (K low ~77 ms).
     * Some FTDI/adapter combinations respond only to one of them.
     */
    fun wakeAndInit(attempts: Int = 4): Boolean {
        repeat(attempts) { tryIdx ->
            val zeroPulse = tryIdx % 2 == 1
            if (zeroPulse) {
                AppLogger.log("INIT", "Próba wake-and-init ${tryIdx + 1}/$attempts (metoda alternatywna: 80x0x00 @10400)")
                runCatching {
                    link.transport.zeroPulse()
                    Thread.sleep(WAKE_HIGH_ZERO_MS)
                    link.transport.clearRx()
                }
            } else {
                AppLogger.log("INIT", "Próba wake-and-init ${tryIdx + 1}/$attempts (metoda: break 70/130ms)")
                link.transport.wakePulse()
            }
            val wake = try {
                link.sendRequest(
                    byteArrayOf(Frames.WAKE_TYPE.toByte()),
                    byteArrayOf(Frames.TYPE_DIAG.toByte()),
                    retriesOverride = 0, timeoutOverrideMs = WAKE_TIMEOUT_MS,
                )
            } catch (e: MaxRetriesError) {
                AppLogger.log("INIT_ERR", "Błąd ramki WAKE: ${e.message}")
                return@repeat
            }
            if (wake.rdata.getOrNull(0)?.toInt() != Frames.TYPE_DIAG) {
                AppLogger.log("INIT_ERR", "Zła odpowiedź na WAKE: ${Frames.hexdump(wake.rdata)}")
                return@repeat
            }
            try {
                link.sendRequest(
                    byteArrayOf(Frames.TYPE_DIAG.toByte()),
                    byteArrayOf(Frames.CMD_ENTER_DIAG.toByte(), Frames.DIAG_MODE_NORMAL.toByte()),
                    retriesOverride = 2,
                )
            } catch (e: Exception) {
                AppLogger.log("INIT_ERR", "Błąd ENTER_DIAG: ${e.message}")
                return@repeat
            }
            initialized = true
            lastActivityMs = nowMs()
            AppLogger.log("INIT", "ECU zainicjalizowany pomyślnie w trybie diagnostycznym")
            return true
        }
        initialized = false
        return false
    }

    /** Keep-alive: re-initialise when idle too long (ECU sleeps after ~2 s). */
    fun ensureAwake(attempts: Int = 4) {
        if (!initialized || nowMs() - lastActivityMs > MAX_IDLE_MS) {
            if (!wakeAndInit(attempts)) throw MaxRetriesError("ECU did not wake up")
        }
    }

    private fun tableRequest(
        cmd: Int,
        tid: Int,
        extra: ByteArray = ByteArray(0),
        retriesOverride: Int? = null,
        timeoutOverrideMs: Int? = null,
        wakeAttempts: Int = 4,
    ): ByteArray {
        ensureAwake(wakeAttempts)
        val reqData = byteArrayOf(cmd.toByte(), tid.toByte()) + extra
        val result = link.sendRequest(
            byteArrayOf(Frames.TYPE_DIAG.toByte()),
            reqData,
            retriesOverride = retriesOverride,
            timeoutOverrideMs = timeoutOverrideMs,
        )
        lastActivityMs = nowMs()
        return result.payloadFor(reqData)
    }

    fun ecmId(): ByteArray = tableRequest(Frames.CMD_READ_TABLE, 0x00)

    fun readTable(tableId: Int): ByteArray = tableRequest(Frames.CMD_READ_TABLE, tableId)

    fun readRange(tableId: Int, start: Int, end: Int): ByteArray =
        tableRequest(Frames.CMD_READ_RANGE, tableId, byteArrayOf(start.toByte(), end.toByte()))

    /**
     * Probe the known VFR800F live-table candidates. Returns null when the ECU
     * wakes up and talks diagnostics but none of the known tables exists
     * (e.g. VFR1200X / other Keihin K-Line ECUs) — the caller can still keep
     * the diagnostic session open for the table scanner (0x00-0xFF).
     */
    /**
     * Probe the live-table candidates in order. [candidates] defaults to all
     * known tables; an [EcuProfile] passes its own (shorter) list so a known
     * ECU skips probing tables it cannot have.
     */
    fun detectLiveTableOrNull(
        candidates: List<Int> = LIVE_TABLE_CANDIDATES,
    ): Int? {
        for (tid in candidates) {
            val payload = readTable(tid)
            if (payload.size == (Decode.LIVE_PAYLOAD_SIZES[tid] ?: -1)) {
                liveTable = tid
                return tid
            }
        }
        liveTable = null
        return null
    }

    fun detectLiveTable(candidates: List<Int> = LIVE_TABLE_CANDIDATES): Int =
        detectLiveTableOrNull(candidates)
            ?: throw MaxRetriesError("no supported live table found (0x10/0x11/0x13/0x17)")

    /** One live-table answer: raw payload + decoded values (same read, no second request). */
    data class LiveFrame(val tableId: Int, val payload: ByteArray) {
        val decoded: Map<String, Double?> by lazy { Decode.decodeLive(tableId, payload) }
    }

    fun readLiveFrame(tableId: Int? = null): LiveFrame {
        val tid = tableId ?: liveTable ?: detectLiveTable()
        val payload = tableRequest(
            Frames.CMD_READ_TABLE,
            tid,
            retriesOverride = LIVE_READ_RETRIES,
            timeoutOverrideMs = LIVE_READ_TIMEOUT_MS,
            wakeAttempts = LIVE_WAKE_ATTEMPTS,
        )
        if (payload.size != (Decode.LIVE_PAYLOAD_SIZES[tid] ?: -1)) {
            liveTable = null
            throw MaxRetriesError("unexpected payload size for table 0x%02X".format(tid))
        }
        return LiveFrame(tid, payload)
    }

    fun readLive(tableId: Int? = null): Map<String, Double?> =
        readLiveFrame(tableId).decoded

    fun readO2(side: Int = 1): Map<String, Double?> {
        // VFR800F: one sensor per table (0x20 = #1, 0x21 = #2, 3 B each).
        // 38770-MGH (VFR1200X, liveTable 0x16/0x66): table 0x21 carries BOTH
        // sensors as 2 x 3 B (verified live 2026-12-26: 0E 80 01 1A 80 01 at
        // warm idle vs FF 80 00 FF 80 00 cold; 0x71 is its freeze frame).
        val mgh = liveTable == 0x16 || liveTable == 0x66
        val tid = if (mgh) 0x21 else (O2_TABLES[side] ?: 0x20)
        val payload = tableRequest(Frames.CMD_READ_TABLE, tid)
        val sub = when {
            mgh && payload.size == 6 -> payload.copyOfRange((side - 1) * 3, (side - 1) * 3 + 3)
            payload.size == 3 -> payload
            else -> throw MaxRetriesError("unexpected O2 payload for table 0x%02X".format(tid))
        }
        return Decode.decodeO2(tid, sub)
    }

    /** Read DTCs from the ECM ID table (byte 5 = count, bytes 6.. = codes). */
    fun readDtcs(): List<Int> {
        val payload = ecmId()
        if (payload.size < 6) return emptyList()
        val count = minOf(payload[5].toInt() and 0xFF, 64)
        return payload.copyOfRange(6, minOf(6 + count, payload.size))
            .map { it.toInt() and 0xFF }
            .filter { it != 0 }
    }

    /**
     * Gear/shifter-drum table (0xD1, 6 bytes) — discovered 2026-12-24 by
     * A/B table scans on a real VFR800F (RC79). byte[2] = gear position:
     * 01=1st, 03=2nd, 06=3rd, 05=4th, 02=5th, 04=6th, 07=neutral.
     * byte[0]: 01 = clutch pulled (0x80 = engine off); byte[4]: 1 = engine
     * running. Returns the raw payload, or null when the table does not
     * exist / the read fails.
     */
    fun readGearPayload(): ByteArray? = try {
        val payload = readTable(GEAR_TABLE)
        if (payload.size == 6) payload else null
    } catch (_: Exception) {
        null
    }
    /** Clear stored DTCs (experimental command). */
    fun clearDtcs() {
        ensureAwake()
        val reqData = byteArrayOf(Frames.CMD_CLEAR_DTC.toByte())
        val result = link.sendRequest(byteArrayOf(Frames.TYPE_DIAG.toByte()), reqData)
        lastActivityMs = nowMs()
        result.payloadFor(reqData)  // any valid frame = acknowledgement
    }

    private fun nowMs(): Long = System.nanoTime() / 1_000_000L
}
