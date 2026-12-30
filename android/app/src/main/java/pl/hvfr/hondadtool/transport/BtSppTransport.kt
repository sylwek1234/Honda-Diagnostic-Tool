package pl.hvfr.hondadtool.transport

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import java.io.IOException
import java.io.InputStream

/**
 * Bluetooth Classic SPP transport — a transparent bridge to the K-Line bus.
 *
 * Designed for an ESP32 + L9637D bridge: the phone connects to the ESP32's
 * Bluetooth Serial Port Profile (UUID 00001101) and the ESP32 relays every
 * byte to the L9637D K-Line transceiver at 10400 baud 8N1 (see
 * tools/esp32_kline_bridge/ for the firmware and wiring).
 *
 * Wake-up: a BREAK pulse is not possible over SPP, so both [wakePulse] and
 * [zeroPulse] use the Honda zero-byte method (80 zero bytes at the line
 * baudrate ≈ 77 ms of K-Line low — accepted by Honda ECUs, see
 * HondaEcu.wakeAndInit). The bridge forwards the zeros to the K-Line.
 *
 * The relay is transparent, so the K-Line echo (the bus follows our own
 * transmission) comes back over SPP exactly like on FTDI adapters —
 * KLineLink's echo suppression works unchanged.
 */
class BtSppTransport(private val device: BluetoothDevice) : Transport {

    private var socket: BluetoothSocket? = null
    private val monitor = Object()
    private val rx = ArrayDeque<Byte>()
    @Volatile private var readerRunning = false
    private var reader: Thread? = null

    override val isOpen: Boolean get() = socket?.isConnected == true

    override fun open() {
        val s = device.createRfcommSocketToServiceRecord(SPP_UUID)
        try {
            s.connect()   // BLUETOOTH_CONNECT must be granted on Android 12+
        } catch (e: Exception) {
            runCatching { s.close() }
            throw IOException("BT connect: ${e.message}", e)
        }
        socket = s
        startReader(s.inputStream)
    }

    private fun startReader(input: InputStream) {
        readerRunning = true
        reader = Thread {
            val chunk = ByteArray(4096)
            try {
                while (readerRunning) {
                    val n = input.read(chunk)
                    if (n <= 0) break
                    synchronized(monitor) {
                        for (i in 0 until n) rx.addLast(chunk[i])
                        (monitor as Object).notifyAll()
                    }
                }
            } catch (_: Exception) {
                // stream closed / BT dropped — the read() deadline reports it
            }
        }.apply { isDaemon = true; start() }
    }

    override fun close() {
        readerRunning = false
        runCatching { socket?.close() }
        socket = null
        synchronized(monitor) { rx.clear(); (monitor as Object).notifyAll() }
    }

    override fun write(data: ByteArray) {
        val out = socket?.outputStream ?: throw IOException("BT not connected")
        out.write(data)
        out.flush()
    }

    override fun read(n: Int, timeoutMs: Int): ByteArray {
        val deadline = System.currentTimeMillis() + timeoutMs
        val out = ByteArray(n)
        var got = 0
        synchronized(monitor) {
            while (got < n) {
                while (rx.isNotEmpty() && got < n) out[got++] = rx.removeFirst()
                val remain = deadline - System.currentTimeMillis()
                if (got >= n || remain <= 0) break
                try { (monitor as Object).wait(minOf(remain, 50L)) } catch (_: InterruptedException) { break }
            }
        }
        return out.copyOf(got)
    }

    override fun clearRx() {
        synchronized(monitor) { rx.clear() }
    }

    /** No BREAK over SPP — use the zero-byte wake (the bridge relays the zeros). */
    override fun wakePulse() {
        zeroPulse()
    }

    override fun zeroPulse() {
        write(wakeZeros())
    }

    companion object {
        /** Standard Bluetooth Classic SPP service UUID. */
        val SPP_UUID: java.util.UUID = java.util.UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

        /** Honda zero-byte wake: 80 zero bytes ≈ 77 ms of K-Line low at 10400 baud. */
        fun wakeZeros(): ByteArray = ByteArray(80)
    }
}
