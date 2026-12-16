package pl.hvfr.hondadtool.sim

import pl.hvfr.hondadtool.core.Frames
import pl.hvfr.hondadtool.transport.Transport

/**
 * Minimal virtual Honda ECU for on-phone demo and unit tests
 * (upgraded port of sim/ecu.py ideas: wake -> init -> tables; DTC empty;
 * live table 0x10 with a driving-phase scenario).
 */
class SimTransport : Transport {
    private var openState = false
    private var echoBuf = ByteArray(0)
    private var replyBuf = ByteArray(0)
    private val startMs = System.nanoTime() / 1_000_000L

    // Driving phases: idle 11 s -> cruise 10 s -> decel 7 s -> accel 8 s (loop)
    private data class Phase(val durMs: Long, val rpm: Int, val tpsPct: Double, val mapMbar: Int)
    private val phases = listOf(
        Phase(11_000, 1200, 0.0, 280),
        Phase(10_000, 2100, 18.0, 380),
        Phase(7_000, 1400, 2.0, 300),
        Phase(8_000, 4500, 60.0, 700),
    )

    override val isOpen: Boolean get() = openState
    override fun open() { openState = true }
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
        val body = byteArrayOf(respType.toByte(), (2 + data.size).toByte()) + data
        return body + byteArrayOf(Frames.checksumHonda(body).toByte())
    }

    private fun replyTable(tid: Int): ByteArray {
        val payload: ByteArray = when (tid) {
            0x00 -> byteArrayOf(0x01, 0x01, 0x7A, 0x01, 0x03, 0x00, 0x00, 0x00, 0x00, 0x00)
            0x10 -> livePayload()
            0x11 -> livePayload() + byteArrayOf(0x00, 0x00, 0x00) // padded to 20 B
            0x20 -> byteArrayOf(0xFC.toByte(), 0x80.toByte(), 0x00)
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
        push(rpm shr 8); push(rpm and 0xFF)                       // RPM u16 BE
        push((5.0 / 5.0 * 255).toInt()); push((ph.tpsPct * 1.6).toInt())   // tps_v, throttle raw
        push((3.2 / 5.0 * 255).toInt()); push(ect + 40)                    // ect_v, ECT+40
        push((2.0 / 5.0 * 255).toInt()); push(iat + 40)                    // iat_v, IAT+40
        push((mapMbar / 10.0 / 5.0 * 255).toInt()); push(0)                // map_v, unknown
        push(0); push(bat)                                                 // unknown, battery
        push(speed)                                                        // speed
        push(0); push(0)                                                   // unknowns
        push(injector shr 8); push(injector and 0xFF)                      // injector u16 BE
        push(ignition)                                                     // ignition
        val arr = out.map { it.toByte() }.toByteArray()
        require(arr.size == 17) { "live payload ${arr.size}" }
        return arr
    }

    private fun t(): Long = System.nanoTime() / 1_000_000L - startMs
}
