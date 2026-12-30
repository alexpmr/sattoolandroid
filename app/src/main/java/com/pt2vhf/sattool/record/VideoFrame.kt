package com.pt2vhf.sattool.record

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import com.pt2vhf.sattool.core.Doppler
import com.pt2vhf.sattool.core.sdr.AUDIO_RATE
import com.pt2vhf.sattool.core.sdr.ReceiverFrame
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/** What the video shows besides the waterfall; read on each frame. */
data class VideoInfo(
    val satName: String,
    val norad: Int,
    val callsign: String,
    val modeLabel: String,
    val azimuthDeg: Double?,
    val elevationDeg: Double?,
    val rising: Boolean?,
    /** "LOS 05:12" / "AOS 00:08" or null. */
    val countdown: String?,
    val labels: Labels,
)

/** Texts in the phone's language. */
data class Labels(val elevation: String, val azimuth: String, val rising: String, val falling: String, val recorded: String)

/**
 * Draws one frame of the pass video: satellite, elevation and time left on top, frequency in the middle,
 * live spectrum and waterfall of the channel below. Frames are pushed by the receiver thread and drawn by
 * the encoder thread.
 */
class VideoFrame(private val width: Int, private val height: Int) {
    private val cols = 256
    private val rows = 300
    private val pixels = IntArray(cols * rows) { Color.BLACK }
    private val waterfall = Bitmap.createBitmap(cols, rows, Bitmap.Config.ARGB_8888)
    private var line: FloatArray? = null
    private var floor = Float.NaN
    private var last: ReceiverFrame? = null
    private val lock = Any()

    private val bg = Color.rgb(0x0B, 0x12, 0x20)
    private val amber = Color.rgb(0xFF, 0xB3, 0x00)
    private val signal = Color.rgb(0x4C, 0xD9, 0x64)
    private val dim = Color.rgb(0x8A, 0x97, 0xB0)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val mono = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f; color = amber }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val utc = SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }

    /** Receiver thread: adds one waterfall row. */
    fun push(frame: ReceiverFrame) {
        val c = columns(frame.spectrum)
        val sorted = c.copyOf().apply { sort() }
        val measured = sorted[cols / 4]
        synchronized(lock) {
            floor = if (floor.isNaN()) measured else floor + 0.1f * (measured - floor)
            System.arraycopy(pixels, 0, pixels, cols, cols * (rows - 1))
            val low = floor - 3f
            val high = floor + 40f
            for (x in 0 until cols) pixels[x] = color(((c[x] - low) / (high - low)).coerceIn(0f, 1f))
            line = c
            last = frame
        }
    }

    fun draw(canvas: Canvas, info: VideoInfo) {
        val w = width.toFloat()
        val pad = w * 0.05f
        canvas.drawColor(bg)
        var y = pad + w * 0.06f
        // Satellite and time
        text.textSize = w * 0.075f
        text.color = Color.WHITE
        text.typeface = Typeface.DEFAULT_BOLD
        canvas.drawText(info.satName, pad, y, text)
        mono.textSize = w * 0.032f
        mono.color = dim
        y += w * 0.05f
        canvas.drawText("#${info.norad} · ${info.callsign} · ${utc.format(Date())}", pad, y, mono)

        // Elevation and time left, big
        y += w * 0.04f
        val boxH = w * 0.30f
        fill.color = Color.rgb(0x15, 0x20, 0x35)
        canvas.drawRoundRect(RectF(pad, y, w - pad, y + boxH), 18f, 18f, fill)
        val el = info.elevationDeg
        mono.color = dim
        mono.textSize = w * 0.035f
        canvas.drawText(info.labels.elevation.uppercase(), pad * 1.6f, y + w * 0.06f, mono)
        mono.textSize = w * 0.13f
        mono.color = if (el != null && el > 0) signal else dim
        canvas.drawText(if (el == null) "—" else "%.0f°".format(Locale.ROOT, el), pad * 1.6f, y + w * 0.20f, mono)
        info.rising?.let {
            mono.textSize = w * 0.035f
            mono.color = dim
            canvas.drawText(if (it) "↑ " + info.labels.rising else "↓ " + info.labels.falling, pad * 1.6f, y + w * 0.275f, mono)
        }
        info.countdown?.let {
            mono.textSize = w * 0.075f
            mono.color = amber
            val tw = mono.measureText(it)
            canvas.drawText(it, w - pad * 1.6f - tw, y + w * 0.17f, mono)
        }
        info.azimuthDeg?.let {
            mono.textSize = w * 0.045f
            mono.color = Color.WHITE
            val s = info.labels.azimuth + " %.0f°".format(Locale.ROOT, it)
            canvas.drawText(s, w - pad * 1.6f - mono.measureText(s), y + w * 0.255f, mono)
        }
        y += boxH + w * 0.09f

        val (row, spectrum, frame) = synchronized(lock) {
            waterfall.setPixels(pixels, 0, cols, 0, 0, cols, rows)
            Triple(floor, line?.copyOf(), last)
        }
        // Frequency
        mono.textSize = w * 0.085f
        mono.color = amber
        canvas.drawText(frame?.let { Doppler.formatMHz(it.tunedHz) + " MHz" } ?: "—", pad, y, mono)
        mono.textSize = w * 0.035f
        mono.color = dim
        y += w * 0.055f
        val doppler = frame?.let { (if (it.dopplerHz >= 0) "+" else "−") + "%,d Hz".format(Locale.ROOT, abs(it.dopplerHz)) } ?: ""
        val level = frame?.let { "%.0f dBFS".format(Locale.ROOT, it.levelDb) } ?: ""
        canvas.drawText("${info.modeLabel} · Doppler $doppler · $level", pad, y, mono)
        y += w * 0.04f

        // Spectrum and waterfall
        val top = y
        val bottom = height - pad - w * 0.08f
        val specH = (bottom - top) * 0.22f
        fill.color = Color.BLACK
        canvas.drawRect(pad, top, w - pad, bottom, fill)
        if (spectrum != null && !row.isNaN()) {
            val path = Path()
            spectrum.forEachIndexed { x, db ->
                val py = top + specH * (1f - ((db - (row - 3f)) / 43f).coerceIn(0f, 1f))
                val px = pad + x * (w - 2 * pad) / (cols - 1)
                if (x == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            canvas.drawPath(path, stroke)
        }
        canvas.drawBitmap(waterfall, Rect(0, 0, cols, rows), RectF(pad, top + specH, w - pad, bottom), null)
        fill.color = Color.argb(140, 0xFF, 0xB3, 0x00)
        canvas.drawRect(w / 2 - 1f, top, w / 2 + 1f, bottom, fill)
        mono.textSize = w * 0.028f
        mono.color = dim
        canvas.drawText("−20 kHz", pad, bottom + w * 0.035f, mono)
        canvas.drawText("+20 kHz", w - pad - mono.measureText("+20 kHz"), bottom + w * 0.035f, mono)

        // Branding
        text.typeface = Typeface.DEFAULT
        text.textSize = w * 0.032f
        text.color = dim
        val brand = info.labels.recorded + " · PT2VHF Sat Tool · www.pt2vhf.com"
        canvas.drawText(brand, (w - text.measureText(brand)) / 2, height - pad * 0.6f, text)
    }

    private fun columns(spectrum: FloatArray): FloatArray {
        val n = spectrum.size
        val first = (n / 2 - n * (SPAN_HZ / 2) / AUDIO_RATE).toInt()
        val last = (n / 2 + n * (SPAN_HZ / 2) / AUDIO_RATE).toInt()
        val per = (last - first).toFloat() / cols
        return FloatArray(cols) { c ->
            val a = first + (c * per).toInt()
            val b = maxOf(a + 1, first + ((c + 1) * per).toInt())
            var m = -200f
            for (k in a until minOf(b, n)) if (k >= 0 && spectrum[k] > m) m = spectrum[k]
            m
        }
    }

    /** Same palette as the waterfall on screen: dark blue → cyan → yellow → white. */
    private fun color(v: Float): Int {
        val r: Float
        val g: Float
        val b: Float
        when {
            v < 0.33f -> { val t = v / 0.33f; r = 0f; g = 0.3f * t; b = 0.25f + 0.55f * t }
            v < 0.66f -> { val t = (v - 0.33f) / 0.33f; r = t; g = 0.3f + 0.6f * t; b = 0.8f - 0.6f * t }
            else -> { val t = (v - 0.66f) / 0.34f; r = 1f; g = 0.9f + 0.1f * t; b = 0.2f + 0.8f * t }
        }
        return Color.rgb((r * 255).toInt(), (g * 255).toInt(), (b * 255).toInt())
    }

    private companion object {
        const val SPAN_HZ = 40_000f
    }
}
