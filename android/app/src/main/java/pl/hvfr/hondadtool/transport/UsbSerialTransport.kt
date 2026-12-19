package pl.hvfr.hondadtool.transport

import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import pl.hvfr.hondadtool.session.AppLogger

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

    // Bytes read from the USB port but not yet consumed by the framing layer.
    // A single 64-byte FTDI packet can carry the TX echo AND the start of the
    // ECU response - the excess must NEVER be discarded, it is stashed here
    // and returned by the following read() calls.
    private var pending = ByteArray(0)
    private var pendingOffset = 0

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
        AppLogger.log("USB", "Otwieram port dla ${device.deviceName} (baud=$baudrate)")
        val driver = UsbSerialProber.getDefaultProber().probeDevice(device)
            ?: throw KLineOpenError("brak sterownika USB dla ${device.deviceName}")
        val connection = manager.openDevice(device)
            ?: throw KLineOpenError("Brak zgody na USB dla ${device.deviceName} (odłącz i podłącz kabel OTG, aby Android zapytał o zgodę)")
        val p = driver.ports[0]
        p.open(connection)
        p.setParameters(baudrate, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
        runCatching { p.dtr = true }
        runCatching { p.rts = true }
        // FTDI chips have an internal latency timer (default 16ms). Set to 1ms or 2ms for instant packet delivery
        runCatching {
            val m = p.javaClass.getMethod("setLatencyTimer", Int::class.javaPrimitiveType)
            m.invoke(p, 2)
            AppLogger.log("USB", "Ustawiono FTDI Latency Timer na 2 ms")
        }
        runCatching { p.purgeHwBuffers(true, true) }
        port = p
        AppLogger.log("USB", "Port ${device.deviceName} otwarty pomyślnie, DTR=true, RTS=true")
    }

    override fun close() {
        port?.let { p ->
            try {
                runCatching { p.dtr = false }
                runCatching { p.rts = false }
                p.close()
                AppLogger.log("USB", "Port zamknięty")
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
        val out = ByteArray(n)
        var got = 0

        // 1. serve stashed bytes first (never discard anything)
        if (pendingOffset < pending.size) {
            val take = minOf(pending.size - pendingOffset, n)
            System.arraycopy(pending, pendingOffset, out, 0, take)
            pendingOffset += take
            got = take
            if (pendingOffset >= pending.size) {
                pending = ByteArray(0)
                pendingOffset = 0
            }
        }
        if (got >= n) return out

        // 2. read from the USB port until the deadline; the FTDI endpoint
        //    packet is 64 bytes (2 status + up to 62 data), so the read buffer
        //    must be exactly one packet - bigger reads would block waiting
        //    for more data instead of returning the short packet in hand.
        val slice = ByteArray(64)
        val deadline = System.currentTimeMillis() + timeoutMs
        while (got < n) {
            val remainMs = (deadline - System.currentTimeMillis()).toInt()
            if (remainMs <= 0) break
            val readNow = try {
                p.read(slice, maxOf(remainMs, 10))
            } catch (e: Exception) {
                AppLogger.log("USB_ERR", "Błąd odczytu portu: ${e.message}")
                0
            }
            if (readNow <= 0) {
                Thread.sleep(2)
                continue
            }
            val take = minOf(readNow, n - got)
            System.arraycopy(slice, 0, out, got, take)
            got += take
            if (readNow > take) {
                // stash the excess for the next read() call
                pending = slice.copyOfRange(take, readNow)
                pendingOffset = 0
            }
        }
        return out.copyOf(got)
    }

    override fun wakePulse() {
        val p = port ?: throw KLineOpenError("transport not open")
        AppLogger.log("KLINE", "Wysyłam wake pulse (break ${BREAK_MS}ms, high ${WAKE_HIGH_MS}ms)")
        p.setBreak(true)
        Thread.sleep(BREAK_MS.toLong())
        p.setBreak(false)
        Thread.sleep(WAKE_HIGH_MS.toLong())
        // purge AFTER the high phase, right before the wake frame is sent -
        // exactly like HondaECU init(): break -> sleep(130) -> flush -> send.
        // The ECU cannot answer a break pulse, so nothing valid is lost here.
        runCatching { p.purgeHwBuffers(true, true) }
    }

    override fun clearRx() {
        pending = ByteArray(0)
        pendingOffset = 0
        val p = port ?: return
        runCatching { p.purgeHwBuffers(true, false) }
    }
}

class KLineOpenError(message: String) : pl.hvfr.hondadtool.core.KLineError(message)
