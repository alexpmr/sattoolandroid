package com.pt2vhf.sattool.alarm

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.pt2vhf.sattool.MainActivity
import com.pt2vhf.sattool.R
import com.pt2vhf.sattool.SatToolApp
import com.pt2vhf.sattool.container
import com.pt2vhf.sattool.core.Observer
import com.pt2vhf.sattool.core.Pass
import com.pt2vhf.sattool.core.PassPredictor
import com.pt2vhf.sattool.core.Tracker
import com.pt2vhf.sattool.data.AmsatRules
import com.pt2vhf.sattool.data.LocationHelper
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

object PassAlarmScheduler {
    private const val MAX_ALARMS = 20
    private const val EXTRA_NAME = "name"
    private const val EXTRA_NORAD = "norad"
    private const val EXTRA_AOS = "aos"
    private const val EXTRA_MAXEL = "maxel"
    private const val EXTRA_AZ = "az"

    /** Recomputes passes for favourites (next 24 h) and (re)schedules notification alarms. */
    suspend fun reschedule(context: Context) {
        val c = context.container
        val s = c.settings.current()
        if (c.repository.tles.value.isEmpty()) c.repository.loadCache()
        cancelAll(context)
        if (!s.alarmsEnabled) return
        val loc = if (s.useGps) LocationHelper.lastKnown(context) else null
        val obs = if (loc != null) Observer(loc.latitude, loc.longitude, loc.altitude) else Observer(s.latDeg, s.lonDeg, s.altM)
        val now = System.currentTimeMillis()
        // Option "hide Not Heard": no alarm for satellites AMSAT lists only as not heard in the last 24 h.
        val amsat = if (s.hideNotHeard) { c.amsat.refreshIfOlder(30 * 60_000L); c.amsat.snapshot.value } else null
        val passes = c.repository.tles.value
            .filter { it.catalogNumber in s.favorites }
            .filterNot { AmsatRules.hide(s.hideNotHeard, amsat, it.catalogNumber, it.name, now) }
            .flatMap { tle ->
                runCatching { PassPredictor(Tracker(tle), obs).nextPasses(now, 24.0, s.alarmMinElevationDeg) }.getOrDefault(emptyList())
            }
            .filter { it.aosMillis - s.alarmMinutesBefore * 60_000L > now }
            .sortedBy { it.aosMillis }
            .take(MAX_ALARMS)
        passes.forEachIndexed { i, p -> schedule(context, i, p, s.alarmMinutesBefore) }
    }

    private fun pending(context: Context, requestCode: Int, intent: Intent?): PendingIntent? {
        val i = intent ?: Intent(context, PassAlarmReceiver::class.java)
        val flags = PendingIntent.FLAG_IMMUTABLE or (if (intent == null) PendingIntent.FLAG_NO_CREATE else PendingIntent.FLAG_UPDATE_CURRENT)
        return PendingIntent.getBroadcast(context, requestCode, i, flags)
    }

    private fun cancelAll(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        for (i in 0 until MAX_ALARMS) {
            pending(context, 1000 + i, null)?.let { am.cancel(it); it.cancel() }
        }
    }

    private fun schedule(context: Context, index: Int, p: Pass, minutesBefore: Int) {
        val am = context.getSystemService(AlarmManager::class.java)
        val intent = Intent(context, PassAlarmReceiver::class.java)
            .putExtra(EXTRA_NAME, p.satName)
            .putExtra(EXTRA_NORAD, p.catalogNumber)
            .putExtra(EXTRA_AOS, p.aosMillis)
            .putExtra(EXTRA_MAXEL, p.maxElevationDeg)
            .putExtra(EXTRA_AZ, p.aosAzimuthDeg)
        val pi = pending(context, 1000 + index, intent) ?: return
        val at = p.aosMillis - minutesBefore * 60_000L
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else am.setWindow(AlarmManager.RTC_WAKEUP, at - 60_000L, 120_000L, pi)
    }

    fun notify(context: Context, intent: Intent) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val name = intent.getStringExtra(EXTRA_NAME) ?: return
        val norad = intent.getIntExtra(EXTRA_NORAD, 0)
        val aos = intent.getLongExtra(EXTRA_AOS, 0L)
        val maxEl = intent.getDoubleExtra(EXTRA_MAXEL, 0.0)
        val az = intent.getDoubleExtra(EXTRA_AZ, 0.0)
        val open = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MainActivity.EXTRA_TRACK_NORAD, norad)
        val contentPi = PendingIntent.getActivity(context, norad, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(aos))
        val text = context.getString(R.string.notif_pass_text, time, maxEl.roundToInt(), az.roundToInt())
        val n = NotificationCompat.Builder(context, SatToolApp.CHANNEL_PASSES)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(context.getString(R.string.notif_pass_title, name))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(contentPi)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setWhen(aos)
            .build()
        NotificationManagerCompat.from(context).notify(norad, n)
    }
}

class PassAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        PassAlarmScheduler.notify(context, intent)
        RefreshWorker.runOnce(context, refreshData = false)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        RefreshWorker.runOnce(context, refreshData = false)
    }
}

/** Periodically refreshes TLEs and reschedules favourite pass alarms. */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val repo = applicationContext.container.repository
        if (inputData.getBoolean(KEY_REFRESH, true)) {
            repo.loadCache()
            repo.refresh()
        }
        PassAlarmScheduler.reschedule(applicationContext)
        return Result.success()
    }

    companion object {
        private const val KEY_REFRESH = "refresh"

        fun schedulePeriodic(context: Context) {
            val req = PeriodicWorkRequestBuilder<RefreshWorker>(12, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("refresh", ExistingPeriodicWorkPolicy.KEEP, req)
        }

        fun runOnce(context: Context, refreshData: Boolean) {
            val req = OneTimeWorkRequestBuilder<RefreshWorker>()
                .setInputData(androidx.work.workDataOf(KEY_REFRESH to refreshData))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("reschedule", ExistingWorkPolicy.REPLACE, req)
        }
    }
}
