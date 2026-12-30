package com.pt2vhf.sattool

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import com.pt2vhf.sattool.alarm.RefreshWorker
import com.pt2vhf.sattool.data.QsoLog
import com.pt2vhf.sattool.data.SatRepository
import com.pt2vhf.sattool.data.SettingsStore
import com.pt2vhf.sattool.data.SstvReceiver
import org.osmdroid.config.Configuration

class AppContainer(context: Context) {
    val settings = SettingsStore(context)
    val repository = SatRepository(context, settings)
    val qsoLog = QsoLog(context)
    val sstv = SstvReceiver(context)
    val amsat = com.pt2vhf.sattool.data.AmsatRepository(context)
    val sdr = com.pt2vhf.sattool.sdr.SdrController()
    val recorder = com.pt2vhf.sattool.record.RecordingController(context, sdr, settings)
    val aprs = com.pt2vhf.sattool.aprs.AprsMonitor()
    val station = com.pt2vhf.sattool.station.StationController()
}

class SatToolApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        Configuration.getInstance().userAgentValue = packageName
        Configuration.getInstance().osmdroidBasePath = cacheDir
        Configuration.getInstance().osmdroidTileCache = java.io.File(cacheDir, "tiles")
        createChannels()
        container.sdr.onActive = { active, title ->
            if (active) com.pt2vhf.sattool.sdr.SdrService.start(this, title) else com.pt2vhf.sattool.sdr.SdrService.stop(this)
        }
        container.sdr.recordTap = { a, n -> container.recorder.onAudio(a, n) }
        container.sdr.packetTap = { a, n -> container.aprs.onAudio(a, n) }
        container.recorder.watch()
        RefreshWorker.schedulePeriodic(this)
    }

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel(CHANNEL_PASSES, getString(R.string.channel_passes), NotificationManager.IMPORTANCE_HIGH)
        ch.description = getString(R.string.channel_passes_desc)
        nm.createNotificationChannel(ch)
    }

    companion object {
        const val CHANNEL_PASSES = "passes"
    }
}

val Context.container: AppContainer get() = (applicationContext as SatToolApp).container
