package com.pt2vhf.sattool.data

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.pt2vhf.sattool.core.sdr.AUDIO_RATE
import com.pt2vhf.sattool.core.sstv.SstvDecoder
import com.pt2vhf.sattool.sdr.SdrController
import com.pt2vhf.sattool.sdr.SdrStatus
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import com.pt2vhf.sattool.core.sstv.SstvMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SstvStatus(
    val running: Boolean = false,
    val mode: String? = null,
    val progress: Double = 0.0,
    val frequency: Double = 0.0,
    val level: Double = 0.0,
    /** Decoding the RTL-SDR audio instead of the microphone. */
    val fromSdr: Boolean = false,
)

/** Receives SSTV from the microphone (hold the phone near the radio speaker, or use a cable). */
class SstvReceiver(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    @Volatile private var decoder: SstvDecoder? = null
    private val dir = File(context.filesDir, "sstv").apply { mkdirs() }

    private val _status = MutableStateFlow(SstvStatus())
    val status: StateFlow<SstvStatus> = _status.asStateFlow()

    /** Current image being drawn (ARGB) and its size; [version] changes on every update. */
    data class Frame(val pixels: IntArray, val width: Int, val height: Int, val version: Long)

    private val _frame = MutableStateFlow<Frame?>(null)
    val frame: StateFlow<Frame?> = _frame.asStateFlow()

    private val _images = MutableStateFlow(listImages())
    val images: StateFlow<List<File>> = _images.asStateFlow()

    /** Satellite name stamped on saved files. */
    var label: String = "SSTV"

    private var lastPush = 0L

    @SuppressLint("MissingPermission")
    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            val rate = 44100
            val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = try {
                AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, rate))
            } catch (e: Exception) {
                _status.value = SstvStatus(); return@launch
            }
            if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); _status.value = SstvStatus(); return@launch }
            val dec = SstvDecoder(rate, listener)
            decoder = dec
            val buf = ShortArray(2048)
            val fbuf = FloatArray(buf.size)
            rec.startRecording()
            _status.value = SstvStatus(running = true)
            try {
                while (isActive) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n <= 0) continue
                    for (i in 0 until n) fbuf[i] = buf[i] / 32768f
                    dec.process(fbuf, n)
                    _status.value = SstvStatus(true, dec.mode?.name, dec.progress, dec.lastFrequency, dec.level)
                }
            } finally {
                rec.stop()
                rec.release()
                dec.stop()
                decoder = null
                _status.value = SstvStatus()
            }
        }
    }

    /** Decodes the audio the RTL-SDR receiver demodulates (48 kHz, before volume and squelch). */
    fun startSdr(sdr: SdrController) {
        if (job?.isActive == true) return
        job = scope.launch {
            val queue = ArrayBlockingQueue<FloatArray>(128)
            sdr.audioTap = { buf, n -> queue.offer(buf.copyOf(n)) }
            val dec = SstvDecoder(AUDIO_RATE, listener)
            decoder = dec
            _status.value = SstvStatus(running = true, fromSdr = true)
            try {
                while (isActive) {
                    val block = queue.poll(200, TimeUnit.MILLISECONDS)
                    if (block == null) {
                        if (sdr.state.value.status != SdrStatus.ON && sdr.state.value.status != SdrStatus.STARTING) break
                        continue
                    }
                    dec.process(block, block.size)
                    _status.value = SstvStatus(true, dec.mode?.name, dec.progress, dec.lastFrequency, dec.level, fromSdr = true)
                }
            } finally {
                sdr.audioTap = null
                dec.stop()
                decoder = null
                _status.value = SstvStatus()
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    fun forceMode(m: SstvMode) {
        decoder?.forceStart(m)
    }

    fun delete(f: File) {
        f.delete()
        _images.value = listImages()
    }

    private fun listImages(): List<File> =
        dir.listFiles { f -> f.extension == "png" }?.sortedByDescending { it.lastModified() }.orEmpty()

    private val listener = object : SstvDecoder.Listener {
        override fun onModeDetected(mode: SstvMode) {
            _frame.value = Frame(IntArray(mode.width * mode.height) { 0xFF000000.toInt() }, mode.width, mode.height, System.nanoTime())
        }

        override fun onRows(mode: SstvMode, pixels: IntArray, firstRow: Int, rowCount: Int) {
            val now = System.currentTimeMillis()
            if (now - lastPush > 250) {
                lastPush = now
                _frame.value = Frame(pixels.copyOf(), mode.width, mode.height, System.nanoTime())
            }
        }

        override fun onImageComplete(mode: SstvMode, pixels: IntArray, complete: Boolean) {
            _frame.value = Frame(pixels, mode.width, mode.height, System.nanoTime())
            // keep partial images only if at least a third arrived
            val rows = pixels.indices.count { it % mode.width == 0 && pixels[it] != 0xFF000000.toInt() }
            if (complete || rows > mode.height / 3) save(mode, pixels)
        }
    }

    private fun save(mode: SstvMode, pixels: IntArray) {
        val bmp = Bitmap.createBitmap(pixels, mode.width, mode.height, Bitmap.Config.ARGB_8888)
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
        val safe = label.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val name = "SSTV-$safe-${mode.name.replace(" ", "")}-$stamp.png"
        File(dir, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // also publish to the phone gallery (Pictures/PT2VHF)
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/PT2VHF")
                }
                context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)?.let { uri ->
                    context.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            }
        }
        _images.value = listImages()
    }
}
