package com.pt2vhf.sattool.core.sdr

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Turns IQ from the dongle into 48 kHz audio for one channel. The channel offset from the capture centre
 * can move every block without clicks: this is how the Doppler correction follows the satellite while
 * the dongle itself stays on one frequency for the whole pass.
 *
 * DSP chain adapted from the PT2VHF SDR Tool (alexpmr/sdr-android, same author): NCO, two decimating
 * FIR stages to 48 kHz, a complex pass-band filter and the demodulator.
 */
class ChannelDsp(private val rate: Int, private val mode: SdrMode) {
    private val nco = Nco(rate)
    private val front = if (rate == 240_000) null else ComplexFir(rate, rate / 240_000, -97_000, 97_000, 53)
    private val narrow = ComplexFir(240_000, 5, -20_000, 20_000, 81)
    private val channel = ComplexFir(AUDIO_RATE, 1, mode.low, mode.high, if (mode.width < 10_000) 241 else 81)
    private val bfo = Nco(AUDIO_RATE).apply { frequency = 700.0 }
    private val voiceLowPass = (1 - exp(-2.0 * PI * 3_400 / AUDIO_RATE)).toFloat()
    private var previousI = 1f
    private var previousQ = 0f
    private var lowPass = 0f
    private var previousAudio = 0f
    private var highPass = 0f

    /** 48 kHz IQ centred on the channel, before the pass-band filter: feeds the spectrum view. */
    val viewI = FloatArray(AUDIO_RATE / 10)
    val viewQ = FloatArray(AUDIO_RATE / 10)
    var viewCount = 0
        private set

    /** Channel power of the last block, in dBFS. */
    var levelDb = -120f
        private set

    init {
        require(rate == 240_000 || rate == 960_000) { "Unsupported IQ rate $rate" }
    }

    /** Channel frequency minus capture centre, in Hz. Phase-continuous. */
    var offsetHz: Double
        get() = -nco.frequency
        set(value) { nco.frequency = -value }

    /** Processes one IQ block; returns how many audio samples were written to [output]. */
    fun process(inputI: FloatArray, inputQ: FloatArray, count: Int, output: FloatArray): Int {
        var outputCount = 0
        var power = 0.0
        var measured = 0
        viewCount = 0
        for (index in 0 until count) {
            val sourceI = inputI[index]
            val sourceQ = inputQ[index]
            var i = (sourceI * nco.i - sourceQ * nco.q).toFloat()
            var q = (sourceQ * nco.i + sourceI * nco.q).toFloat()
            nco.step()
            if (front != null) {
                if (!front.push(i, q)) continue
                i = front.i
                q = front.q
            }
            if (!narrow.push(i, q)) continue
            i = narrow.i
            q = narrow.q
            if (viewCount < viewI.size) {
                viewI[viewCount] = i
                viewQ[viewCount] = q
                viewCount++
            }
            channel.push(i, q)
            i = channel.i
            q = channel.q
            power += i * i + q * q
            measured++

            val sample = when (mode) {
                SdrMode.FM -> {
                    lowPass += voiceLowPass * (fm(i, q) - lowPass)
                    lowPass * 0.6f
                }
                SdrMode.AM -> sqrt(i * i + q * q) * 2.8f
                SdrMode.USB, SdrMode.LSB -> i * 2.4f
                SdrMode.CW -> {
                    val tone = (i * bfo.i - q * bfo.q).toFloat() * 1.4f
                    bfo.step()
                    tone
                }
            }
            // Removes DC, which in FM is the Doppler residue left after the correction.
            highPass = sample - previousAudio + 0.995f * highPass
            previousAudio = sample
            if (outputCount < output.size) output[outputCount++] = highPass.coerceIn(-1f, 1f)
        }
        levelDb = if (measured == 0) -120f else (10 * log10(power / measured + 1e-12)).toFloat()
        return outputCount
    }

    private fun fm(i: Float, q: Float): Float {
        val angle = atan2(q * previousI - i * previousQ, i * previousI + q * previousQ)
        previousI = i
        previousQ = q
        return (angle * AUDIO_RATE / (2.0 * PI * FM_DEVIATION)).toFloat().coerceIn(-2f, 2f)
    }

    private companion object {
        /** Typical deviation of amateur satellite FM repeaters. */
        const val FM_DEVIATION = 3_500
    }
}

/** Numerically controlled oscillator whose frequency can change without a phase jump. */
internal class Nco(private val rate: Int) {
    var i = 1.0
        private set
    var q = 0.0
        private set
    private var stepI = 1.0
    private var stepQ = 0.0
    private var samples = 0

    var frequency: Double = 0.0
        set(value) {
            field = value
            stepI = cos(2 * PI * value / rate)
            stepQ = sin(2 * PI * value / rate)
        }

    fun step() {
        val next = i * stepI - q * stepQ
        q = q * stepI + i * stepQ
        i = next
        if (++samples == 4_096) {
            val norm = sqrt(i * i + q * q)
            i /= norm
            q /= norm
            samples = 0
        }
    }
}

/** Windowed-sinc FIR for a complex band from [low] to [high] Hz, with optional decimation. */
internal class ComplexFir(rate: Int, private val factor: Int, low: Int, high: Int, private val taps: Int) {
    private val real = FloatArray(taps)
    private val imag = FloatArray(taps)
    private val iHistory = FloatArray(taps * 2)
    private val qHistory = FloatArray(taps * 2)
    private var cursor = 0
    private var phase = 0
    private val symmetric = low == -high
    var i = 0f
        private set
    var q = 0f
        private set

    init {
        val cutoff = (high - low) / (2.0 * rate)
        val middle = (high + low) / (2.0 * rate)
        val half = taps / 2
        var sum = 0.0
        for (tap in 0 until taps) {
            val x = tap - half
            val sinc = if (x == 0) 2 * cutoff else sin(2 * PI * cutoff * x) / (PI * x)
            val window = 0.54 - 0.46 * cos(2 * PI * tap / (taps - 1))
            val coefficient = sinc * window
            val angle = 2 * PI * middle * x
            real[tap] = (coefficient * cos(angle)).toFloat()
            imag[tap] = (coefficient * sin(angle)).toFloat()
            sum += coefficient
        }
        for (tap in 0 until taps) {
            real[tap] = (real[tap] / sum).toFloat()
            imag[tap] = (imag[tap] / sum).toFloat()
        }
    }

    fun push(valueI: Float, valueQ: Float): Boolean {
        val newest = cursor + taps
        iHistory[cursor] = valueI
        iHistory[newest] = valueI
        qHistory[cursor] = valueQ
        qHistory[newest] = valueQ
        if (++cursor == taps) cursor = 0
        if (++phase < factor) return false
        phase = 0
        var accI = 0f
        var accQ = 0f
        if (symmetric) {
            for (tap in 0 until taps) {
                accI += iHistory[newest - tap] * real[tap]
                accQ += qHistory[newest - tap] * real[tap]
            }
        } else {
            for (tap in 0 until taps) {
                val inputI = iHistory[newest - tap]
                val inputQ = qHistory[newest - tap]
                accI += inputI * real[tap] - inputQ * imag[tap]
                accQ += inputQ * real[tap] + inputI * imag[tap]
            }
        }
        i = accI
        q = accQ
        return true
    }
}

/** Automatic gain for the linear modes, where loudness follows signal strength. */
class AutoGain {
    private val decay = exp(-1.0 / (AUDIO_RATE * 0.3)).toFloat()
    private val attack = (1 - exp(-1.0 / (AUDIO_RATE * 0.002))).toFloat()
    private var envelope = TARGET / MAX_GAIN

    fun process(samples: FloatArray, count: Int) {
        for (index in 0 until count) {
            val level = kotlin.math.abs(samples[index])
            envelope = if (level > envelope) envelope + attack * (level - envelope) else maxOf(level, envelope * decay)
            samples[index] = (samples[index] * minOf(TARGET / maxOf(envelope, 1e-6f), MAX_GAIN)).coerceIn(-1f, 1f)
        }
    }

    private companion object {
        const val TARGET = 0.4f
        const val MAX_GAIN = 200f
    }
}

/** Averaged FFT of the 48 kHz channel view, in dBFS, DC in the middle. */
class SpectrumFft(private val size: Int = 1_024) {
    private val bits = Integer.numberOfTrailingZeros(size)
    private val i = FloatArray(size)
    private val q = FloatArray(size)
    private val bufI = FloatArray(size)
    private val bufQ = FloatArray(size)
    private var filled = 0
    private val window = FloatArray(size) { (0.5 - 0.5 * cos(2 * PI * it / (size - 1))).toFloat() }
    private val normal = window.sum()
    private val cosine = FloatArray(size / 2) { cos(-2 * PI * it / size).toFloat() }
    private val sine = FloatArray(size / 2) { sin(-2 * PI * it / size).toFloat() }
    private val total = FloatArray(size)
    private var transforms = 0

    val bins: Int get() = size
    val ready: Boolean get() = transforms > 0

    fun push(sourceI: FloatArray, sourceQ: FloatArray, count: Int) {
        for (n in 0 until count) {
            bufI[filled] = sourceI[n]
            bufQ[filled] = sourceQ[n]
            if (++filled == size) {
                filled = 0
                transform()
                for (k in 0 until size) {
                    val bin = (k + size / 2) % size
                    total[k] += (i[bin] * i[bin] + q[bin] * q[bin]) / (normal * normal)
                }
                transforms++
            }
        }
    }

    fun average(): FloatArray {
        val result = FloatArray(size) { 10f * log10(total[it] / maxOf(transforms, 1) + 1e-12f) }
        total.fill(0f)
        transforms = 0
        return result
    }

    fun reset() {
        total.fill(0f)
        transforms = 0
        filled = 0
    }

    private fun transform() {
        for (index in 0 until size) {
            val target = Integer.reverse(index) ushr (32 - bits)
            i[target] = bufI[index] * window[index]
            q[target] = bufQ[index] * window[index]
        }
        var width = 2
        while (width <= size) {
            val half = width / 2
            val stride = size / width
            for (start in 0 until size step width) {
                for (x in 0 until half) {
                    val a = start + x
                    val b = a + half
                    val t = x * stride
                    val re = i[b] * cosine[t] - q[b] * sine[t]
                    val im = i[b] * sine[t] + q[b] * cosine[t]
                    i[b] = i[a] - re
                    q[b] = q[a] - im
                    i[a] += re
                    q[a] += im
                }
            }
            width *= 2
        }
    }
}

/** Auto squelch threshold: a margin above the noise floor measured in the channel spectrum view. */
class NoiseSquelch {
    private var noiseDb = Float.NaN

    fun update(spectrum: FloatArray) {
        // The channel sits in the middle: the noise is measured on the quieter outer bins.
        val sorted = spectrum.copyOf().apply { sort() }
        val measured = sorted[sorted.size / 4]
        noiseDb = if (noiseDb.isNaN()) measured else noiseDb + 0.2f * (measured - noiseDb)
    }

    fun reset() { noiseDb = Float.NaN }

    /** Channel level (dBFS) that opens the squelch, or null before the first spectrum. */
    fun threshold(bins: Int, width: Int, open: Boolean): Float? {
        if (noiseDb.isNaN()) return null
        // Hann window: each FFT bin collects 1.5 bins of noise.
        val channel = noiseDb + 10 * log10(width / (1.5f * AUDIO_RATE / bins))
        return channel + 6 + 10 / sqrt(maxOf(1f, width * 0.02f)) - if (open) 2 else 0
    }
}
