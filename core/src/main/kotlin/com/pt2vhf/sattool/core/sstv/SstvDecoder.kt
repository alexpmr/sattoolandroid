package com.pt2vhf.sattool.core.sstv

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Streaming SSTV receiver: audio in, image rows out.
 *
 * Audio is FM-demodulated to an instantaneous-frequency track (complex mixing to baseband, FIR low-pass,
 * phase differentiation), decimated to about 11–22 kHz. A VIS header selects the mode; each line is then
 * re-aligned on its sync pulse, which removes slant caused by sound-card clock error.
 */
class SstvDecoder(private val sampleRate: Int, private val listener: Listener) {

    interface Listener {
        fun onModeDetected(mode: SstvMode) {}
        /** Rows [firstRow] until firstRow + rowsPerLine were updated in [pixels] (ARGB, width x height). */
        fun onRows(mode: SstvMode, pixels: IntArray, firstRow: Int, rowCount: Int) {}
        fun onImageComplete(mode: SstvMode, pixels: IntArray, complete: Boolean) {}
    }

    enum class State { SEARCHING, RECEIVING }

    // ---- demodulator
    private val decim = maxOf(1, sampleRate / 16000)
    val trackRate: Double = sampleRate.toDouble() / decim
    private val lo = 1700.0
    private val loStep = 2 * PI * lo / sampleRate
    private var loPhase = 0.0
    private val taps = lowpass(1000.0 / sampleRate, 63)
    private val histI = DoubleArray(taps.size)
    private val histQ = DoubleArray(taps.size)
    private var histPos = 0
    private var prevPhase = 0.0
    private var decimCount = 0
    private var smooth = 1900.0

    // ---- frequency track (with a moving base so old samples can be dropped)
    private var track = FloatArray(1 shl 20)
    private var trackLen = 0
    private var base = 0L // absolute index of track[0]

    // ---- decoder state
    var state = State.SEARCHING
        private set
    var mode: SstvMode? = null
        private set
    private var searchPos = 0L
    private var nextLineStart = 0.0 // absolute, in track samples
    private var lineIndex = 0
    private var badSyncs = 0
    private var pixels = IntArray(0)

    /** Latest instantaneous frequency (Hz), for a tuning indicator. */
    var lastFrequency: Double = 0.0
        private set

    /** Signal level 0..1 of the last block. */
    var level: Double = 0.0
        private set

    val progress: Double get() = mode?.let { lineIndex.toDouble() / it.lines } ?: 0.0

    fun reset() {
        state = State.SEARCHING
        mode = null
        searchPos = base + trackLen
        lineIndex = 0
    }

    /** Forces reception in [m] starting now (for when the VIS header was missed). */
    fun forceStart(m: SstvMode) {
        startImage(m, (base + trackLen).toDouble())
    }

    fun process(samples: FloatArray, count: Int = samples.size) {
        var peak = 0.0
        for (n in 0 until count) {
            val x = samples[n].toDouble()
            if (abs(x) > peak) peak = abs(x)
            histI[histPos] = x * cos(loPhase)
            histQ[histPos] = -x * sin(loPhase)
            loPhase += loStep
            if (loPhase > 2 * PI) loPhase -= 2 * PI
            histPos = (histPos + 1) % taps.size
            decimCount++
            if (decimCount < decim) continue
            decimCount = 0
            var i = 0.0
            var q = 0.0
            var k = histPos
            for (t in taps.indices) {
                i += histI[k] * taps[t]
                q += histQ[k] * taps[t]
                k++; if (k == taps.size) k = 0
            }
            val ph = atan2(q, i)
            var d = ph - prevPhase
            prevPhase = ph
            while (d > PI) d -= 2 * PI
            while (d < -PI) d += 2 * PI
            var f = lo + d * sampleRate / (2 * PI * decim)
            if (f < 900.0) f = 900.0 else if (f > 2700.0) f = 2700.0
            smooth += 0.5 * (f - smooth)
            append(smooth.toFloat())
        }
        level = peak.coerceIn(0.0, 1.0)
        lastFrequency = smooth
        run()
    }

    private fun append(v: Float) {
        if (trackLen == track.size) {
            // drop data that is no longer needed
            val keepFrom = (if (state == State.RECEIVING) nextLineStart.toLong() - ms(50.0) else searchPos) - base
            val drop = keepFrom.coerceIn(0L, trackLen.toLong() - 1).toInt()
            if (drop > track.size / 4) {
                System.arraycopy(track, drop, track, 0, trackLen - drop)
                trackLen -= drop
                base += drop
            } else {
                track = track.copyOf(track.size * 2)
            }
        }
        track[trackLen++] = v
    }

    private fun ms(v: Double): Long = (v * trackRate / 1000.0).roundToInt().toLong()
    private fun msD(v: Double): Double = v * trackRate / 1000.0

    private val end: Long get() = base + trackLen

    /** Mean frequency over absolute track range [a, b). */
    private fun mean(a: Long, b: Long): Double {
        val s = (a - base).coerceAtLeast(0).toInt()
        val e = (b - base).coerceAtMost(trackLen.toLong()).toInt()
        if (e <= s) return 0.0
        var sum = 0.0
        for (i in s until e) sum += track[i]
        return sum / (e - s)
    }

    private fun meanD(a: Double, b: Double): Double {
        val s = a.roundToInt().toLong()
        var e = b.roundToInt().toLong()
        if (e <= s) e = s + 1
        return mean(s, e)
    }

    private fun run() {
        var progressed = true
        while (progressed) {
            progressed = when (state) {
                State.SEARCHING -> searchVis()
                State.RECEIVING -> decodeLine()
            }
        }
    }

    // ------------------------------------------------------------------ VIS

    private fun near(v: Double, target: Double, tol: Double) = abs(v - target) <= tol

    private fun searchVis(): Boolean {
        val visLen = ms(910.0)
        val step = maxOf(1L, ms(1.0))
        if (searchPos < base) searchPos = base
        while (searchPos + visLen + ms(40.0) <= end) {
            val p = searchPos
            // cheap tests first: the 10 ms break and the start bit
            if (near(mean(p + ms(302.0), p + ms(308.0)), 1200.0, 80.0) &&
                near(mean(p + ms(615.0), p + ms(635.0)), 1200.0, 80.0) &&
                near(mean(p + ms(20.0), p + ms(290.0)), 1900.0, 60.0) &&
                near(mean(p + ms(320.0), p + ms(600.0)), 1900.0, 60.0)
            ) {
                // refine: start bit falling edge = where the 1200 Hz begins after the second leader
                var best = p
                var bestErr = Double.MAX_VALUE
                var o = p - ms(3.0)
                while (o <= p + ms(3.0)) {
                    val err = abs(mean(o + ms(612.0), o + ms(638.0)) - 1200.0) + abs(mean(o + ms(580.0), o + ms(608.0)) - 1900.0)
                    if (err < bestErr) { bestErr = err; best = o }
                    o++
                }
                var code = 0
                var ones = 0
                for (bit in 0 until 8) {
                    val a = best + ms(640.0 + bit * 30.0 + 5.0)
                    val b = best + ms(640.0 + bit * 30.0 + 25.0)
                    val f = mean(a, b)
                    val one = f < 1200.0
                    if (one) { ones++; if (bit < 7) code = code or (1 shl bit) }
                }
                val m = SstvMode.byVis(code)
                if (m != null && ones % 2 == 0) {
                    startImage(m, best + msD(910.0))
                    return true
                }
            }
            searchPos += step
        }
        return false
    }

    private fun startImage(m: SstvMode, visEnd: Double) {
        mode = m
        state = State.RECEIVING
        lineIndex = 0
        badSyncs = 0
        pixels = IntArray(m.width * m.height) { 0xFF000000.toInt() }
        nextLineStart = visEnd + msD(m.startOffsetMs)
        listener.onModeDetected(m)
    }

    // ------------------------------------------------------------------ lines

    private fun decodeLine(): Boolean {
        val m = mode ?: return false
        if (lineIndex >= m.lines) {
            finish(true)
            return true
        }
        val window = msD(4.0)
        val lineLen = msD(m.lineMs)
        if (nextLineStart + lineLen + window + msD(m.syncMs) > end) return false

        // align on the sync pulse
        val expectedSync = nextLineStart + msD(m.syncOffsetMs)
        val syncLen = msD(m.syncMs)
        var bestOff = 0.0
        var bestScore = Double.MAX_VALUE
        var off = -window
        while (off <= window) {
            val score = abs(meanD(expectedSync + off, expectedSync + off + syncLen) - 1200.0)
            if (score < bestScore) { bestScore = score; bestOff = off }
            off += 1.0
        }
        val lineStart = if (bestScore < 120.0) {
            badSyncs = 0
            nextLineStart + bestOff
        } else {
            badSyncs++
            nextLineStart
        }
        if (badSyncs > 30) {
            finish(false)
            return true
        }

        val values = HashMap<Channel, DoubleArray>(4)
        var t = lineStart
        for (seg in m.segments) {
            val dur = msD(seg.durationMs)
            seg.channel?.let { ch ->
                val arr = DoubleArray(m.width)
                val px = dur / m.width
                for (x in 0 until m.width) {
                    val f = meanD(t + x * px, t + (x + 1) * px)
                    arr[x] = ((f - 1500.0) / 800.0 * 255.0).coerceIn(0.0, 255.0)
                }
                values[ch] = arr
            }
            t += dur
        }
        val firstRow = lineIndex * m.rowsPerLine
        for (r in 0 until m.rowsPerLine) {
            val row = firstRow + r
            if (row >= m.height) break
            for (x in 0 until m.width) {
                pixels[row * m.width + x] = when (m.colorSpace) {
                    ColorSpace.RGB -> argb(values[Channel.R]!![x], values[Channel.G]!![x], values[Channel.B]!![x])
                    ColorSpace.YCRCB -> {
                        val y = values[if (r == 0) Channel.Y0 else Channel.Y1]!![x]
                        ycc(y, values[Channel.CB]!![x], values[Channel.CR]!![x])
                    }
                }
            }
        }
        listener.onRows(m, pixels, firstRow, m.rowsPerLine)
        nextLineStart = lineStart + lineLen
        lineIndex++
        return true
    }

    private fun finish(complete: Boolean) {
        val m = mode ?: return
        listener.onImageComplete(m, pixels.copyOf(), complete)
        state = State.SEARCHING
        searchPos = nextLineStart.toLong()
        mode = null
    }

    /** Stops the current image (if any) and reports what was received. */
    fun stop() {
        if (state == State.RECEIVING && lineIndex > 0) finish(false)
        reset()
    }

    companion object {
        fun argb(r: Double, g: Double, b: Double): Int {
            val ri = r.roundToInt().coerceIn(0, 255)
            val gi = g.roundToInt().coerceIn(0, 255)
            val bi = b.roundToInt().coerceIn(0, 255)
            return (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
        }

        /** ITU-R BT.601 (studio range Y 16..235) to RGB, as used by PD and Robot modes. */
        fun ycc(y: Double, cb: Double, cr: Double): Int {
            val yy = (y - 16.0) * 1.164
            val r = yy + 1.596 * (cr - 128.0)
            val g = yy - 0.392 * (cb - 128.0) - 0.813 * (cr - 128.0)
            val b = yy + 2.017 * (cb - 128.0)
            return argb(r, g, b)
        }

        /** Windowed-sinc low-pass; [fc] is cutoff / sampleRate. */
        private fun lowpass(fc: Double, n: Int): DoubleArray {
            val h = DoubleArray(n)
            val m = (n - 1) / 2.0
            var sum = 0.0
            for (i in 0 until n) {
                val x = i - m
                val sinc = if (x == 0.0) 2 * fc else sin(2 * PI * fc * x) / (PI * x)
                val w = 0.54 - 0.46 * cos(2 * PI * i / (n - 1))
                h[i] = sinc * w
                sum += h[i]
            }
            for (i in 0 until n) h[i] /= sum
            return h
        }
    }
}
