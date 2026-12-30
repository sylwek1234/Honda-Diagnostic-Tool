package pl.hvfr.hondadtool.transport

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

/**
 * Wi-Fi bridge transport: a TCP connection to the ESP32 access point
 * ("HONDA-KLINE", softAP gateway 192.168.4.1) running a transparent
 * K-Line <-> TCP pass-through on port 35000. The phone joins the AP once
 * in system settings; the app only opens a socket — no pairing and no
 * BLUETOOTH_CONNECT permission. Trade-off: while connected to the bridge
 * AP the phone has no internet (uploads resume after the session ends,
 * the phone falls back to mobile data on its own).
 */
class TcpTransport(private val context: Context, private val host: String, private val port: Int) : Transport {

    private var socket: Socket? = null

    override val isOpen: Boolean
        get() = socket?.isConnected == true && socket?.isClosed == false

    override fun open() {
        val s = wifiBoundSocket() ?: Socket()
        try {
            s.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            s.tcpNoDelay = true     // forward the wake bytes without Nagle delay
            s.soTimeout = 1000      // overridden per read() below
        } catch (e: Exception) {
            runCatching { s.close() }
            throw IOException("Wi-Fi connect: ${e.message}", e)
        }
        socket = s
    }

    /**
     * Socket bound to the Wi-Fi network. With the bridge AP connected but
     * without internet, Android keeps mobile data as the default network
     * and an unbound socket would try to reach 192.168.4.1 over LTE
     * (EHOSTUNREACH). Binding pins the socket to the Wi-Fi interface.
     */
    private fun wifiBoundSocket(): Socket? = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE)
            as ConnectivityManager
        val wifi = cm.allNetworks.firstOrNull {
            cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        } ?: return null
        wifi.socketFactory.createSocket()
    }.getOrNull()

    override fun close() {
        runCatching { socket?.close() }
        socket = null
    }

    override fun write(data: ByteArray) {
        val out = socket?.getOutputStream() ?: throw IOException("Wi-Fi not connected")
        out.write(data)
        out.flush()
    }

    override fun read(n: Int, timeoutMs: Int): ByteArray {
        val input = socket?.getInputStream() ?: throw IOException("Wi-Fi not connected")
        val deadline = System.currentTimeMillis() + timeoutMs
        val out = ByteArray(n)
        var got = 0
        while (got < n) {
            val remain = deadline - System.currentTimeMillis()
            if (remain <= 0) break
            socket?.soTimeout = minOf(remain, 500L).toInt().coerceAtLeast(1)
            val r = try {
                input.read(out, got, n - got)
            } catch (_: SocketTimeoutException) {
                break   // deadline hit — return what we have
            }
            if (r < 0) {
                // peer closed the socket (bridge powered off / rebooted)
                if (got == 0) throw IOException("Wi-Fi bridge closed")
                break
            }
            if (r == 0) break
            got += r
        }
        return out.copyOf(got)
    }

    /** No BREAK possible over TCP — use the zero-byte wake (the bridge relays it). */
    override fun wakePulse() {
        zeroPulse()
    }

    companion object {
        /** ESP32 softAP default gateway + the bridge TCP port. */
        const val BRIDGE_HOST = "192.168.4.1"
        const val BRIDGE_PORT = 35000
        private const val CONNECT_TIMEOUT_MS = 10000
    }
}
