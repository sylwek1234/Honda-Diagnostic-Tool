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
 * helper prefers a validated non-Wi-Fi network (mobile data), falls back
 * to any non-Wi-Fi network, and only then to the default network.
 */
object HttpNet {

    @Volatile private var appContext: Context? = null

    /** Which network the last open() selected — surfaced in upload errors. */
    @Volatile var lastChoice: String = "domyślna"
        private set

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private fun bestNetwork(): android.net.Network? {
        val ctx = appContext ?: return null
        return runCatching {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE)
                as ConnectivityManager
            val all = cm.allNetworks.toList()
            // 1) validated non-Wi-Fi: mobile data with internet
            all.firstOrNull { n ->
                val caps = cm.getNetworkCapabilities(n)
                caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true &&
                    !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            }
            // 2) any non-Wi-Fi (even unvalidated beats a dead AP)
                ?: all.firstOrNull { n ->
                    cm.getNetworkCapabilities(n)
                        ?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == false
                }
        }.getOrNull()
    }

    fun open(url: URL): HttpURLConnection {
        val net = bestNetwork()
        lastChoice = if (net != null) "komórkowa" else "domyślna"
        return try {
            (net?.openConnection(url) ?: url.openConnection()) as HttpURLConnection
        } catch (_: Exception) {
            url.openConnection() as HttpURLConnection
        }
    }
}
