package pl.hvfr.hondadtool.sim

import android.content.Context
import pl.hvfr.hondadtool.core.Frames
import pl.hvfr.hondadtool.transport.Transport
import java.io.DataInputStream

/**
 * Minimal virtual Honda ECU for on-phone demo and unit tests
 * (upgraded port of sim/ecu.py ideas: wake -> init -> tables; DTC empty;
 * live table 0x10).
 *
 * On Android (context != null) the live data replays a real recorded ride from
 * assets/sim_ride.bin (6371 samples, 17-byte table 0x10 payloads at their original
 * timeline, looped). Without a context (unit tests) the old synthetic driving-phase
 * scenario is used.
 */
class SimTransport(private val context: Context? = null) : Transport {
    private var openState = false
    private var echoBuf = ByteArray(0)
    private var replyBuf = ByteArray(0)
    private val startMs = System.nanoTime() / 1_000_000L
    private val replay: RideReplay? by lazy { context?.let { RideReplay.load(it) } }
    private var replayStartMs = startMs

    // Driving phases: idle 11 s -> cruise 10 s -> decel 7 s -> accel 8 s (loop)
    private data class Phase(val durMs: Long, val rpm: Int, val tpsPct: Double, val mapMbar: Int)
    private val phases = listOf(
        Phase(11_000, 1200, 0.0, 280),
        Phase(10_000, 2100, 18.0, 380),
        Phase(7_000, 1400, 2.0, 300),
        Phase(8_000, 4500, 60.0, 700),
    )

    override val isOpen: Boolean get() = openState
    override fun open() {
        openState = true
        replayStartMs = nowMs()
    }
    override fun close() { openState = false }

    override fun write(data: ByteArray) {
        echoBuf = data.copyOf()
        replyBuf = respond(data)
    }

    override fun read(n: Int, timeoutMs: Int): ByteArray {
        // deliver echo first (KKL convention), then the reply
        if (echoBuf.isNotEmpty()) {
            val out = echoBuf.copyOfRange(0, minOf(n, echoBuf.size))
            echoBuf = echoBuf.copyOfRange(out.size, echoBuf.size)
            return out
        }
        if (replyBuf.isNotEmpty()) {
            val out = replyBuf.copyOfRange(0, minOf(n, replyBuf.size))
            replyBuf = replyBuf.copyOfRange(out.size, replyBuf.size)
            return out
        }
        Thread.sleep(maxOf(timeoutMs, 10).toLong())
        return ByteArray(0)
    }

    override fun wakePulse() {
        // virtual: nothing to do on the wire
    }

    override fun clearRx() {
        echoBuf = ByteArray(0)
        replyBuf = ByteArray(0)
    }

    private fun respond(frame: ByteArray): ByteArray {
        if (frame.size < 4 || !Frames.validateFrame(frame)) return ByteArray(0)
        val type = frame[0].toInt() and 0xFF
        val len = frame[1].toInt() and 0xFF
        if (len != frame.size) return ByteArray(0)
        val data = frame.copyOfRange(2, frame.size - 1)
        return when {
            type == Frames.WAKE_TYPE && data.contentEquals(byteArrayOf(Frames.TYPE_DIAG.toByte())) ->
                makeResponse(0x0E, byteArrayOf(Frames.TYPE_DIAG.toByte()))  // 0E 04 72 7C
            type == Frames.TYPE_DIAG && data.size >= 1 && data[0].toInt() == Frames.CMD_ENTER_DIAG ->
                makeResponse(0x02, byteArrayOf(data[0]))                    // 02 04 00 FA
            type == Frames.TYPE_DIAG && data.size >= 2 && data[0].toInt() == Frames.CMD_READ_TABLE ->
                replyTable(data[1].toInt() and 0xFF)
            type == Frames.TYPE_DIAG && data.size >= 1 && data[0].toInt() == Frames.CMD_CLEAR_DTC ->
                makeResponse(0x02, byteArrayOf(data[0]))
            else -> ByteArray(0)
        }
    }

    private fun makeResponse(respType: Int, data: ByteArray): ByteArray {
        // LEN covers TYPE + LEN + DATA + CKSUM (= 3 + data.size), like real ECU frames
        val body = byteArrayOf(respType.toByte(), (3 + data.size).toByte()) + data
        return body + byteArrayOf(Frames.checksumHonda(body).toByte())
    }

    private fun replyTable(tid: Int): ByteArray {
        val payload: ByteArray = when (tid) {
            0x00 -> byteArrayOf(0x01, 0x01, 0x7A, 0x01, 0x03, 0x00, 0x00, 0x00, 0x00, 0x00)
            0x10 -> livePayload()
            0x11 -> livePayload() + byteArrayOf(0x00, 0x00, 0x00) // padded to 20 B
            0x20 -> byteArrayOf(0xFC.toByte(), 0x80.toByte(), 0x00)
            0xD1 -> byteArrayOf(0x00, 0x00, 0x07, 0x00, 0x01, 0x00) // neutral
            else -> ByteArray(0)
        }
        val data = byteArrayOf(Frames.CMD_READ_TABLE.toByte(), tid.toByte()) + payload
        return makeResponse(0x02, data)
    }

    private fun phase(): Phase {
        val t = (System.nanoTime() / 1_000_000L - startMs)
        val cycle = phases.sumOf { it.durMs }
        var p = t % cycle
        for (ph in phases) {
            if (p < ph.durMs) return ph
            p -= ph.durMs
        }
        return phases[0]
    }

    /** 0x10 layout: RPM u16, 12 x u8, injector u16, ignition u8 (17 B). */
    private fun livePayload(): ByteArray {
        replay?.let { return it.payloadAt(nowMs() - replayStartMs) }
        val ph = phase()
        val rpm = ph.rpm + ((t() / 900) % 2).toInt() * 20
        val out = mutableListOf<Int>()
        fun push(v: Int) = out.add(v and 0xFF)
        val ect = 82  // warmed-up
        val iat = 31
        val mapMbar = ph.mapMbar
        val bat = 138  // 13.8 V
        val speed = (ph.tpsPct * 2).toInt()
        val injector = ((rpm * mapMbar / 1e6 * 1.19 + 2.3) / 265.5 * 0xFFFF).toInt().coerceIn(0, 0xFFFF)
        val ignition = ((-64.0 + rpm / 9000.0 * 40.0 + 64) / 127.5 * 255).toInt().coerceIn(0, 255)
        push(rpm shr 8); push(rpm and 0xFF)                       // [0] RPM u16 BE, bytes 0-1
        push((5.0 / 5.0 * 255).toInt()); push((ph.tpsPct * 1.6).toInt())   // [1] tps_v, [2] throttle raw (bytes 2-3)
        push((3.2 / 5.0 * 255).toInt()); push(ect + 40)                    // [3] ect_v, [4] ECT+40 (bytes 4-5)
        push((2.0 / 5.0 * 255).toInt()); push(iat + 40)                    // [5] iat_v, [6] IAT+40 (bytes 6-7)
        push((mapMbar / 10.0 / 5.0 * 255).toInt()); push(mapMbar / 10)     // [7] map_v, [8] MAP raw (10 mbar) (bytes 8-9)
        push(0); push(0)                                                   // [9],[10] unknowns (bytes 10-11)
        push(bat)                                                          // [11] battery (byte 12)
        push(speed)                                                        // [12] speed (byte 13)
        push(injector shr 8); push(injector and 0xFF)                      // [13] injector u16 BE (bytes 14-15)
        push(ignition)                                                     // [14] ignition (byte 16)
        val arr = out.map { it.toByte() }.toByteArray()
        require(arr.size == 17) { "live payload ${arr.size}" }
        return arr
    }

    private fun nowMs(): Long = System.nanoTime() / 1_000_000L
    private fun t(): Long = nowMs() - startMs
}

/**
 * Recorded real ride (assets/sim_ride.bin): magic "HVFRSIM1", BE int32 count,
 * then count x (BE u16 dtMs, 17-byte table 0x10 live payload). Replayed in real
 * time (binary search over cumulative timestamps) and looped at the end.
 */
private class RideReplay private constructor(
    private val offsets: LongArray,
    private val payloads: Array<ByteArray>,
) {
    private val totalMs: Long = offsets.lastOrNull() ?: 0L

    fun payloadAt(elapsedMs: Long): ByteArray {
        if (payloads.isEmpty()) return ByteArray(17)
        val t = if (totalMs > 0L) ((elapsedMs % totalMs) + totalMs) % totalMs else 0L
        var lo = 0
        var hi = offsets.size - 1
        var idx = 0
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (offsets[mid] <= t) {
                idx = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return payloads[idx]
    }

    companion object {
        private const val MAGIC = "HVFRSIM1"
        private const val PAYLOAD_SIZE = 17

        fun load(context: Context): RideReplay? = runCatching {
            context.assets.open("sim_ride.bin").use { raw ->
                val input = DataInputStream(raw)
                val magic = ByteArray(MAGIC.length)
                input.readFully(magic)
                require(String(magic, Charsets.US_ASCII) == MAGIC) { "bad sim asset magic" }
                val count = input.readInt()
                require(count in 1..200_000) { "bad sim asset count $count" }
                val offsets = LongArray(count)
                val payloads = Array(count) { ByteArray(PAYLOAD_SIZE) }
                var t = 0L
                for (i in 0 until count) {
                    t += input.readUnsignedShort()
                    offsets[i] = t
                    input.readFully(payloads[i])
                }
                RideReplay(offsets, payloads)
            }
        }.getOrNull()
    }
}
