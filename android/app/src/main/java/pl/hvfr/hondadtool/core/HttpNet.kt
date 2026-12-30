package pl.hvfr.hondadtool.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.HttpURLConnection
import java.net.URL

/**
 * HTTP over a network that actually has internet. While the phone is
 * attached to the Wi-Fi bridge AP (no internet), Android may keep that AP
 * as the default network, which would send uploads into a dead end. This
 * helper binds the connection to a validated non-Wi-Fi network (mobile
 * data) when one exists, so log uploads and update checks keep working
 * during a live session. Falls back to the default network otherwise.
 */
object HttpNet {

    @Volatile private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun open(url: URL): HttpURLConnection {
        val net = appContext?.let { ctx -> runCatching {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE)
                as ConnectivityManager
            cm.allNetworks.firstOrNull { n ->
                val caps = cm.getNetworkCapabilities(n)
                caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true &&
                    !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            }
        }.getOrNull() }
        return try {
            (net?.openConnection(url) ?: url.openConnection()) as HttpURLConnection
        } catch (_: Exception) {
            url.openConnection() as HttpURLConnection
        }
    }
}
