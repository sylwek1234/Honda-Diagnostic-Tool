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
}
