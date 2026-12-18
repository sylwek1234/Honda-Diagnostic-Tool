package pl.hvfr.hondadtool.transport

/** Byte transport between the app and the K-Line bus (port of transport/base.py). */
interface Transport {
    fun open()
    fun close()
    val isOpen: Boolean

    /** Put bytes on the bus. */
    fun write(data: ByteArray)

    /** Read up to n bytes; return fewer bytes only on timeout (ms). */
    fun read(n: Int, timeoutMs: Int): ByteArray

    /**
     * Generate the Honda wake-up pulse (K low 70 ms, high >=120 ms).
     * Transport-specific; throws by default.
     */
    fun wakePulse() {
        throw UnsupportedOperationException("this transport cannot generate a wake pulse")
    }

    /**
     * Alternative wake method (as in HondaECU / TunerPro port): send 80 zero
     * bytes at the line baudrate - K-Line stays low for ~77 ms (80 x 10 bits
     * at 10400 baud), which the ECU accepts as a wake pulse. The default
     * implementation works over any byte transport; the adapter echoes the
     * zeros back, so the caller must clear RX afterwards.
     */
    fun zeroPulse() {
        write(ByteArray(80))
    }

    /** Discard anything buffered on the receive side (echo, noise, partial frames). */
    fun clearRx() {
        // default: nothing buffered
    }
}
