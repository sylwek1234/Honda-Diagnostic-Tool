package pl.hvfr.hondadtool.transport

import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber

/**
 * KKL/FTDI (FT232RL) K-Line transport over USB-OTG.
 * Port of core/transport/serial_transport.py: the Honda wake-up pulse is
 * generated with serial break: TX low 70 ms, then high >=120 ms.
 */
class UsbSerialTransport(
    private val manager: UsbManager,
    private val device: UsbDevice,
    private val baudrate: Int = 10400,
) : Transport {
    private var port: UsbSerialPort? = null

    companion object {
        const val BREAK_MS = 70
        const val WAKE_HIGH_MS = 130
        private const val BYTE_TIME_MS = 10.0 / 10400.0 // ~0.96 ms per byte @10400

        /** Find FTDI-based KKL adapters among connected USB devices. */
        fun listAdapters(context: Context): List<UsbDevice> {
            val manager = context.getSystemService(Context.USB_SERVICE) as UsbManager
            val prober = UsbSerialProber.getDefaultProber()
            return manager.deviceList.values.filter { prober.probeDevice(it) != null }
        }
    }

    override val isOpen: Boolean
        get() = port != null

    override fun open() {
        if (isOpen) return
        val driver = UsbSerialProber.getDefaultProber().probeDevice(device)
            ?: throw KLineOpenError("no USB-serial driver for ${device.deviceName}")
        val connection = manager.openDevice(device)
            ?: throw KLineOpenError("USB permission not granted for ${device.deviceName}")
        val p = driver.ports[0]
        p.open(connection)
        p.setParameters(baudrate, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
        port = p
    }

    override fun close() {
        port?.let { p ->
            try {
                p.close()
            } catch (_: Exception) {
            }
        }
        port = null
    }

    override fun write(data: ByteArray) {
        val p = port ?: throw KLineOpenError("transport not open")
        p.write(data, 1000)
        // Let the transmission drain before reading the reply/echo.
        Thread.sleep((data.size * BYTE_TIME_MS * 1.2 + 2).toLong())
    }

    override fun read(n: Int, timeoutMs: Int): ByteArray {
        val p = port ?: throw KLineOpenError("transport not open")
        val buf = ByteArray(n)
        var got = 0
        try {
            got = p.read(buf, n, maxOf(timeoutMs, 10))
        } catch (_: Exception) {
        }
        return buf.copyOf(got.coerceAtLeast(0))
    }

    override fun wakePulse() {
        val p = port ?: throw KLineOpenError("transport not open")
        p.setBreak(true)
        Thread.sleep(BREAK_MS.toLong())
        p.setBreak(false)
        Thread.sleep(WAKE_HIGH_MS.toLong())
    }
}

class KLineOpenError(message: String) : pl.hvfr.hondadtool.core.KLineError(message)
