package com.pt2vhf.sattool.record

import android.content.Context
import com.pt2vhf.sattool.R
import com.pt2vhf.sattool.core.PassPredictor
import com.pt2vhf.sattool.core.Tracker
import com.pt2vhf.sattool.core.statusAt
import com.pt2vhf.sattool.data.SettingsStore
import com.pt2vhf.sattool.sdr.SdrController
import com.pt2vhf.sattool.sdr.SdrStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class RecordingState(
    val active: Boolean = false,
    val file: File? = null,
    val startedAt: Long = 0L,
    val video: Boolean = false,
    /** Started by the "record each pass" option (AOS → LOS). */
    val auto: Boolean = false,
    /** Last recording that failed, to tell the operator. */
    val failed: Boolean = false,
)

/**
 * Records what the RTL-SDR receiver plays: audio (.m4a) or audio with a drawn video (.mp4) of the
 * waterfall and the pass. Files stay in the app folder until the operator saves, shares or deletes them.
 * With "record each pass" on, a recording starts at AOS and ends at LOS while the receiver is on.
 */
class RecordingController(private val context: Context, private val sdr: SdrController, private val settings: SettingsStore) {
    val dir: File get() = File(context.filesDir, "recordings").apply { mkdirs() }

    private val _state = MutableStateFlow(RecordingState())
    val state: StateFlow<RecordingState> = _state.asStateFlow()

    private val _files = MutableStateFlow<List<File>>(emptyList())
    val files: StateFlow<List<File>> = _files.asStateFlow()

    private var encoder: MediaEncoder? = null
    private var video: VideoFrame? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Receiver thread: audio as heard. */
    fun onAudio(samples: FloatArray, count: Int) {
        encoder?.pushAudio(samples, count)
    }

    fun refreshFiles() {
        _files.value = dir.listFiles { f -> f.isFile && (f.name.endsWith(".m4a") || f.name.endsWith(".mp4")) }
            ?.sortedByDescending { it.lastModified() }.orEmpty()
    }

    @Synchronized
    fun start(withVideo: Boolean, auto: Boolean = false) {
        if (encoder != null) return
        val session = sdr.session ?: return
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())
        val safeName = session.tle.name.replace(Regex("[^A-Za-z0-9._-]+"), "-").trim('-').take(40)
        val file = File(dir, "${stamp}UTC_${session.norad}_$safeName." + if (withVideo) "mp4" else "m4a")
        val callsign = kotlinx.coroutines.runBlocking { runCatching { settings.current().callsign }.getOrDefault("") }
        val labels = Labels(
            context.getString(R.string.elevation_now), context.getString(R.string.azimuth_short),
            context.getString(R.string.pass_rising), context.getString(R.string.pass_falling),
            context.getString(R.string.rec_recorded_with),
        )
        val spec = MediaEncoder.VideoSpec()
        val frame = if (withVideo) VideoFrame(spec.width, spec.height) else null
        val tracker = Tracker(session.tle) // own instance: the encoder thread draws from it
        var pass = runCatching {
            PassPredictor(tracker, session.observer()).nextPasses(System.currentTimeMillis() - 30 * 60_000L, 24.0, 0.0, 3)
                .firstOrNull { it.losMillis > System.currentTimeMillis() }
        }.getOrNull()
        val e = MediaEncoder(
            file, if (withVideo) spec else null,
            draw = { canvas ->
                val now = System.currentTimeMillis()
                val pos = runCatching { tracker.position(session.observer(), now) }.getOrNull()
                if (pass != null && now > pass!!.losMillis) pass = null
                val st = pos?.let { p -> pass?.statusAt(now, p.elevationDeg) }
                val countdown = st?.let {
                    (if (it.phase == com.pt2vhf.sattool.core.PassPhase.BEFORE) "AOS " else "LOS ") + mmss(it.remainingMillis)
                }
                frame?.draw(
                    canvas,
                    VideoInfo(session.tle.name, session.norad, callsign, session.modeLabel(), pos?.azimuthDeg, pos?.elevationDeg,
                        st?.rising?.takeIf { st.phase == com.pt2vhf.sattool.core.PassPhase.DURING }, countdown, labels),
                )
            },
            onFailed = { scope.launch { failed() } },
        )
        video = frame
        sdr.frameListener = frame?.let { f -> { rf -> f.push(rf) } }
        encoder = e
        _state.value = RecordingState(true, file, System.currentTimeMillis(), withVideo, auto)
        e.start()
    }

    @Synchronized
    fun stop() {
        val e = encoder ?: return
        encoder = null
        sdr.frameListener = null
        video = null
        e.stop()
        val ok = e.failed == null && e.samplesWritten > 0
        if (!ok) _state.value.file?.delete()
        _state.value = RecordingState(failed = !ok)
        refreshFiles()
    }

    /** Stops off the main thread (closing the file can take a moment). */
    fun stopAsync() { scope.launch { stop() } }

    @Synchronized
    private fun failed() {
        encoder = null
        sdr.frameListener = null
        _state.value = RecordingState(failed = true)
        refreshFiles()
    }

    fun delete(file: File) {
        if (file.parentFile == dir) file.delete()
        refreshFiles()
    }

    /** Watches the receiver: ends a recording when it stops, and records each pass when the option is on. */
    fun watch() {
        refreshFiles()
        scope.launch {
            while (true) {
                delay(2_000)
                val s = sdr.state.value
                val on = s.status == SdrStatus.ON
                val st = _state.value
                if (!on) {
                    if (st.active) stop()
                    continue
                }
                val cfg = runCatching { settings.current() }.getOrNull() ?: continue
                val session = sdr.session ?: continue
                val el = runCatching { Tracker(session.tle).position(session.observer(), System.currentTimeMillis()).elevationDeg }.getOrNull() ?: continue
                if (cfg.recordEachPass && !st.active && el > 0) start(cfg.recordVideo, auto = true)
                if (st.active && st.auto && el <= 0) stop()
            }
        }
    }

    companion object {
        fun mmss(ms: Long): String {
            val s = (ms / 1000).coerceAtLeast(0)
            return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60)
            else String.format(Locale.ROOT, "%02d:%02d", s / 60, s % 60)
        }
    }
}
