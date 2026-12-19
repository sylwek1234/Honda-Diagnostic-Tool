package pl.hvfr.hondadtool.core

import pl.hvfr.hondadtool.session.AppLogger
import pl.hvfr.hondadtool.transport.Transport

/**
 * Reliable request/response layer over a K-Line transport.
 * Port of core/link.py: echo suppression (KKL adapters loop TX back to RX),
 * frame framing, checksum validation and retries.
 */
class RequestResult(
    val rmtype: ByteArray,   // response TYPE bytes
    val rdata: ByteArray,    // echo of request DATA + payload
    val raw: ByteArray,      // full frame bytes
) {
    /** Response payload = rdata without the echoed request DATA. */
    fun payloadFor(requestData: ByteArray): ByteArray {
        if (rdata.size >= requestData.size &&
            rdata.copyOfRange(0, requestData.size).contentEquals(requestData)
        ) {
            return rdata.copyOfRange(requestData.size, rdata.size)
        }
        return rdata
    }
}

class KLineLink(
    val transport: Transport,
    var echo: Boolean = true,
    private val responseTimeoutMs: Int = 500,
    private val retries: Int = 10,
) {
    var txCount = 0L
    var rxCount = 0L

    /** Optional frame log callback: (direction "tx"/"rx", frame bytes). */
    var onFrame: ((String, ByteArray) -> Unit)? = null

    /** Send a request and return a validated response.
     *  Throws [MaxRetriesError] when the ECU does not answer properly.
     *
     *  Matches the original HondaECU `send()`:
     *   - RX buffers are flushed BEFORE every transmission (stale bytes from a
     *     late previous response must never poison the next exchange),
     *   - the whole response (echo + header + data) shares ONE deadline.
     */
    fun sendRequest(
        mtype: ByteArray,
        data: ByteArray = ByteArray(0),
        retriesOverride: Int? = null,
        timeoutOverrideMs: Int? = null,
        logFrames: Boolean = true,
    ): RequestResult {
        val retries = retriesOverride ?: retries
        val timeoutMs = timeoutOverrideMs ?: responseTimeoutMs
        val msg = Frames.buildRequest(mtype, data)
        val typeLen = mtype.size

        var lastError: KLineError? = null
        repeat(retries + 1) {
            // discard anything stale before transmitting (HondaECU: dev.flush())
            runCatching { transport.clearRx() }
            transport.write(msg)
            txCount += msg.size
            onFrame?.invoke("tx", msg)
            if (logFrames) AppLogger.log("TX", Frames.hexdump(msg))

            // one shared deadline for echo + header + rest of the frame
            val deadline = System.currentTimeMillis() + timeoutMs
            fun readExactShared(n: Int): ByteArray? {
                val remainMs = (deadline - System.currentTimeMillis()).toInt()
                if (remainMs <= 0) return null
                val buf = transport.read(n, remainMs)
                return if (buf.size != n) null else buf
            }

            // K-Line is half duplex over a single wire: KKL adapters loop our
            // own transmission back to RX. Discard it before reading the reply.
            if (echo && readExactShared(msg.size) == null) {
                lastError = KLineTimeout("brak echa z adaptera (kabel KKL bez echa lub odłączony)")
                AppLogger.log("RX_ERR", "Brak echa nadanej ramki (${msg.size} B)")
                return@repeat
            }

            val head = readExactShared(typeLen + 1)
            if (head == null) {
                lastError = KLineTimeout("brak nagłówka odpowiedzi z ECU (deadline ${timeoutMs}ms)")
                AppLogger.log("RX_ERR", "Brak nagłówka odpowiedzi (deadline)")
                return@repeat
            }
            if (logFrames) AppLogger.log("RX_HEAD", Frames.hexdump(head))
            val rmtype = head.copyOfRange(0, typeLen)
            val length = head[typeLen].toInt() and 0xFF
            // NOTE: the response TYPE header is NOT validated - Honda's
            // convention differs per command family (diagnostic frames echo
            // type&0x0F, flash/security frames do not always). The real gate
            // is frame length + checksum, exactly like the HondaECU reference.
            if (length < typeLen + 3) {
                lastError = ProtocolError("błędna długość odpowiedzi $length (nagłówek ${Frames.hexdump(rmtype)})")
                AppLogger.log("RX_ERR", "Zła długość: $length (nagłówek ${Frames.hexdump(rmtype)})")
                return@repeat
            }

            val rest = readExactShared(length - typeLen - 1)
            if (rest == null) {
                lastError = KLineTimeout("ucięta odpowiedź z ECU (oczekiwano ${length - typeLen - 1} B reszty)")
                AppLogger.log("RX_ERR", "Ucięta reszta ramki (brak ${length - typeLen - 1} B)")
                return@repeat
            }

            val frame = head + rest
            rxCount += frame.size
            onFrame?.invoke("rx", frame)
            if (logFrames) AppLogger.log("RX", Frames.hexdump(frame))
            if (!Frames.validateFrame(frame)) {
                lastError = ChecksumError("błędna suma kontrolna: ${Frames.hexdump(frame)}")
                AppLogger.log("RX_ERR", "Błędna suma kontrolna ramki: ${Frames.hexdump(frame)}")
                return@repeat
            }

            val rdata = frame.copyOfRange(typeLen + 1, frame.size - 1)
            return RequestResult(rmtype, rdata, frame)
        }
        throw MaxRetriesError("brak odpowiedzi po ${retries + 1} próbach: ${lastError?.message}")
    }
}
