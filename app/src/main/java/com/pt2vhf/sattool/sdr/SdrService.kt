package com.pt2vhf.sattool.sdr

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.pt2vhf.sattool.MainActivity
import com.pt2vhf.sattool.R
import com.pt2vhf.sattool.container

/**
 * Keeps the RTL-SDR receiver playing with the screen off or the app in the background. It only holds the
 * notification and a partial wake lock; the receiver itself lives in [SdrController]. Type mediaPlayback:
 * it plays the satellite audio the operator started.
 */
class SdrService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            container.sdr.stop()
            stopSelf()
            return START_NOT_STICKY
        }
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(intent?.getStringExtra(EXTRA_TITLE)), type)
        } catch (e: Exception) {
            // Not allowed to start from the background on this phone: reception goes on while the app is visible.
            stopSelf()
            return START_NOT_STICKY
        }
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PT2VHF:sdr")
                ?.apply { setReferenceCounted(false); acquire(3 * 60 * 60_000L) }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        super.onDestroy()
    }

    /** Swiping the app away from recents stops the reception and frees the dongle. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        container.sdr.stop()
        stopSelf()
    }

    private fun notification(title: String?): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.sdr_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, SdrService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title ?: getString(R.string.sdr_title))
            .setContentText(getString(R.string.sdr_notification_text))
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(0, getString(R.string.sdr_stop), stop)
            .build()
    }

    companion object {
        private const val CHANNEL = "sdr"
        private const val NOTIFICATION_ID = 7_401
        private const val ACTION_STOP = "com.pt2vhf.sattool.SDR_STOP"
        private const val EXTRA_TITLE = "title"

        fun start(context: Context, title: String?) {
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, SdrService::class.java).putExtra(EXTRA_TITLE, title))
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, SdrService::class.java)) }
        }
    }
}
