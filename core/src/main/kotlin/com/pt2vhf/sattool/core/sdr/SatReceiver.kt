package com.pt2vhf.sattool.core.sdr

import com.pt2vhf.sattool.core.Doppler
import java.io.Closeable
import kotlin.math.abs

/** Where the demodulated audio goes: the phone speaker in the app, a buffer in the tests. */
interface AudioSink : Closeable {
    fun write(samples: FloatArray, count: Int)
}

/** Everything the operator can change while listening. */
data class ReceiverControls(
    /** Downlink frequency on the satellite (what SatNOGS lists), before Doppler. */
    val nominalHz: Long,
    val mode: SdrMode,
    /** Operator's fine tuning: position inside a linear transponder, or the TLE/crystal error. */
    val fineOffsetHz: Int = 0,
    val dopplerOn: Boolean = true,
    val volume: Float = 0.7f,
    /** Squelch from the measured noise floor; wins over [squelchDb]. */
    val autoSquelch: Boolean = !mode.linear,
    /** Manual squelch level in dBFS, or null for an open channel. */
    val squelchDb: Float? = null,
    val tuner: TunerSettings = TunerSettings(),
)

/** One view of the receiver, about 12 times a second. */
class ReceiverFrame(
    /** Frequency the receiver is listening to on the ground, Doppler applied. */
    val tunedHz: Long,
    val dopplerHz: Long,
    val levelDb: Float,
    val squelchOpen: Boolean,
    /** Channel spectrum in dBFS, [AUDIO_RATE] wide, centred on [tunedHz]. */
    val spectrum: FloatArray,
    /** Threshold in use, when there is one. */
    val squelchDb: Float?,
    /** Spectrum of the whole capture in dBFS, DC (= [captureHz]) in the middle, to find signals in a transponder. */
    val wideSpectrum: FloatArray? = null,
    /** Ground frequency the dongle is tuned to: the middle of [wideSpectrum]. */
    val captureHz: Long = 0L,
    /** Width of [wideSpectrum] in Hz (the dongle sample rate). */
    val captureRate: Int = 0,
)

/**
 * Receives a satellite downlink with continuous Doppler correction. The dongle is tuned once, a little
 * below the signal (away from its DC spike), and the channel moves inside the captured band block by block
 * (20 ms) as the range rate changes; the dongle is only retuned if the signal would leave the band.
 */
class SatReceiver(
    private val source: IqSource,
    initial: ReceiverControls,
    /** Range rate in km/s at a time, from the orbit; null when unknown (Doppler then stays at zero). */
    private val rangeRate: (timeMillis: Long) -> Double?,
    private val sink: AudioSink,
    private val clock: () -> Long = System::currentTimeMillis,
    private val onFrame: (ReceiverFrame) -> Unit = {},
) : Closeable {
    @Volatile var controls: ReceiverControls = initial
    /** Gets every demodulated block before volume and squelch (for the SSTV decoder). Called on the receiver thread. */
    @Volatile var audioTap: ((FloatArray, Int) -> Unit)? = null
    /**
     * Gets every block as it is heard (after the squelch) but before the volume, so a recording does not
     * depend on how loud the phone is playing. Called on the receiver thread.
     */
    @Volatile var recordTap: ((FloatArray, Int) -> Unit)? = null
    val rate = source.rate

    private var center = 0L
    private var dsp: ChannelDsp? = null
    private var mode = initial.mode
    private var tuner = initial.tuner
    private val i = FloatArray(rate / 50)
    private val q = FloatArray(rate / 50)
    private val audio = FloatArray(AUDIO_RATE / 50)
    private val fft = SpectrumFft()
    private val wide = SpectrumFft(WIDE_BINS)
    private val noise = NoiseSquelch()
    private var autoGain = AutoGain()
    private var gate = 0f
    private val heard = FloatArray(AUDIO_RATE / 50)
    private var quietBlocks = QUIET
    private var blocks = 0
    @Volatile private var closed = false
    private var worker: Thread? = null

    /** Ground frequency for [c] at [timeMillis]: the tuned point on the satellite, shifted by Doppler. */
    fun targetHz(c: ReceiverControls, timeMillis: Long): Long {
        val onSat = c.nominalHz + c.fineOffsetHz
        val rr = if (c.dopplerOn) rangeRate(timeMillis) else null
        return if (rr == null) onSat else Doppler.downlinkHz(onSat, rr)
    }

    private fun captureCenter(target: Long) = target - rate / 8

    private fun reaches(target: Long) = abs(target - center) <= rate * 0.42 - 25_000

    fun open() {
        val c = controls
        center = captureCenter(targetHz(c, clock()))
        mode = c.mode
        tuner = c.tuner
        source.open(center, tuner)
        dsp = ChannelDsp(rate, mode)
    }

    /** Reads and plays one 20 ms block. */
    fun step() {
        val c = controls
        val target = targetHz(c, clock())
        if (c.tuner != tuner) {
            tuner = c.tuner
            source.apply(tuner)
        }
        if (!reaches(target)) {
            center = captureCenter(target)
            source.tune(center)
            audio.fill(0f)
            repeat(source.settleBlocks) {
                source.read(i, q)
                sink.write(audio, audio.size)
            }
            dsp = ChannelDsp(rate, mode)
            fft.reset()
            wide.reset()
            noise.reset()
        }
        if (c.mode != mode) {
            mode = c.mode
            dsp = ChannelDsp(rate, mode)
            autoGain = AutoGain()
            quietBlocks = QUIET
        }
        val processor = dsp ?: return
        processor.offsetHz = (target - center).toDouble()
        source.read(i, q)
        if (blocks % 2 == 0) wide.push(i, q, minOf(WIDE_BINS, i.size))
        val count = processor.process(i, q, i.size, audio)
        fft.push(processor.viewI, processor.viewQ, processor.viewCount)
        audioTap?.invoke(audio, count)
        if (mode.linear || mode == SdrMode.AM) autoGain.process(audio, count)

        val threshold = if (c.autoSquelch) noise.threshold(fft.bins, mode.width, quietBlocks < QUIET) else c.squelchDb
        // SSB and CW have pauses; the channel stays open through them.
        val stepUp = if (mode.linear) 1 else HANG
        quietBlocks = if (threshold == null || processor.levelDb >= threshold) 0 else minOf(quietBlocks + stepUp, QUIET)
        val open = quietBlocks < QUIET
        // The gate opens and closes smoothly; the volume applies on top, so the recording keeps its level.
        val targetGate = if (open) 1f else 0f
        val volume = c.volume
        for (n in 0 until count) {
            gate += (targetGate - gate) * 0.014f
            heard[n] = audio[n] * gate
            audio[n] = heard[n] * volume
        }
        recordTap?.invoke(heard, count)
        sink.write(audio, count)

        if (++blocks % 4 == 0 && fft.ready) {
            val spectrum = fft.average()
            noise.update(spectrum)
            val wideSpectrum = if (wide.ready) wide.average() else null
            onFrame(
                ReceiverFrame(
                    target, target - (c.nominalHz + c.fineOffsetHz), processor.levelDb, open, spectrum, threshold,
                    wideSpectrum, center, rate,
                ),
            )
        }
    }

    /** Runs the receiver on its own thread until [close]; [onError] reports why it stopped early. */
    fun start(onStarted: () -> Unit, onError: (SdrError) -> Unit, prepareThread: () -> Unit = {}) {
        val t = Thread({
            try {
                runCatching(prepareThread)
                open()
                onStarted()
                while (!closed) step()
            } catch (error: Exception) {
                if (!closed) onError(source.explain(error))
            } finally {
                runCatching { source.close() }
                runCatching { sink.close() }
            }
        }, "PT2VHF-SDR")
        worker = t
        t.start()
    }

    override fun close() {
        closed = true
        runCatching { source.close() }
        worker?.interrupt()
    }

    private companion object {
        /** 20 ms blocks below the squelch before muting SSB/CW; other modes mute [HANG] times sooner. */
        const val QUIET = 40
        const val HANG = 5
        /** Bins of the whole-capture spectrum: 234 Hz each at the dongle's 960 kS/s. */
        const val WIDE_BINS = 4_096
    }
}
