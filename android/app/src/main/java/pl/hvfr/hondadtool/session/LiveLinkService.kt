package pl.hvfr.hondadtool.session

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Foreground service holding the live ECU session while the app is in the
 * background (screen off, phone call, other app in front). Without it
 * Android 12+ freezes the background process after a few minutes and the
 * K-Line link dies (the app saves the session, but recording stops).
 *
 * Started when a live session is established (not for the simulator),
 * stopped on disconnect. Holds a partial wake lock so the 10 Hz polling
 * never stalls behind CPU sleep.
 */
class LiveLinkService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = buildNotification(
            intent?.getStringExtra(EXTRA_STATUS) ?: DEFAULT_STATUS,
        )
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        if (wakeLock?.isHeld != true) {
            wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hvfr:liveLink")
                .also { it.acquire(MAX_WAKE_MS) }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        super.onDestroy()
    }

    private fun buildNotification(text: String): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Aktywna sesja", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val launch = PendingIntent.getActivity(
            this, 0,
            packageManager.getLaunchIntentForPackage(packageName) ?: Intent(),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(applicationInfo.icon)
            .setContentTitle("Honda Diagnostic Tool — sesja")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(launch)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "live_link"
        private const val NOTIFICATION_ID = 1
        private const val EXTRA_STATUS = "status"
        private const val MAX_WAKE_MS = 12 * 60 * 60 * 1000L
        private const val DEFAULT_STATUS = "Nagrywanie danych z ECU (K-Line)"

        /** Start (or refresh) the foreground service while a live session runs. */
        fun start(context: Context, status: String = DEFAULT_STATUS) {
            val intent = Intent(context, LiveLinkService::class.java)
                .putExtra(EXTRA_STATUS, status)
            ContextCompat.startForegroundService(context, intent)
        }

        /** Stop the foreground service (session ended). */
        fun stop(context: Context) {
            context.stopService(Intent(context, LiveLinkService::class.java))
        }
    }
}
