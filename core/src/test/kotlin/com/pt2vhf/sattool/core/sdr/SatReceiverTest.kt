package com.pt2vhf.sattool.core.sdr

import com.pt2vhf.sattool.core.Doppler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt

class SatReceiverTest {
    private val nominal = 437_800_000L
    private val start = 1_800_000_000_000L

    /** A pass squeezed into [seconds]: range rate from -7 to +7 km/s (±10 kHz at 437.8 MHz). */
    private fun rangeRate(seconds: Double): (Long) -> Double = { t ->
        val x = ((t - start) / 1_000.0 / seconds).coerceIn(0.0, 1.0)
        -7.0 + 14.0 * x
    }

    private class Capture : AudioSink {
        val samples = ArrayList<Float>()
        override fun write(samples: FloatArray, count: Int) { for (n in 0 until count) this.samples += samples[n] }
        override fun close() = Unit
    }

    private fun run(mode: SdrMode, doppler: Boolean, seconds: Double, controls: (ReceiverControls) -> ReceiverControls = { it }): Capture {
        val rr = rangeRate(seconds)
        val source = SimulatorSource(mode, start, pace = false) { t -> Doppler.downlinkHz(nominal, rr(t)) }
        val sink = Capture()
        val rx = SatReceiver(
            source,
            controls(ReceiverControls(nominal, mode, dopplerOn = doppler, autoSquelch = false, volume = 1f)),
            rr, sink, clock = { source.timeMillis },
        )
        rx.open()
        repeat((seconds * 50).toInt()) { rx.step() }
        return sink
    }

    /** Power of [freq] relative to the whole window (0..1). */
    private fun toneShare(x: List<Float>, freq: Double): Double {
        val w = 2 * PI * freq / AUDIO_RATE
        var s1 = 0.0
        var s2 = 0.0
        var energy = 0.0
        for (v in x) {
            val s = v + 2 * cos(w) * s1 - s2
            s2 = s1
            s1 = s
            energy += v * v
        }
        val power = s1 * s1 + s2 * s2 - 2 * cos(w) * s1 * s2
        return if (energy == 0.0) 0.0 else 2 * power / (x.size * energy)
    }

    private fun windows(c: Capture, ms: Int = 200): List<List<Float>> =
        c.samples.drop(AUDIO_RATE / 2).chunked(AUDIO_RATE * ms / 1_000).filter { it.size == AUDIO_RATE * ms / 1_000 }

    @Test
    fun fmStaysInTheChannelThroughThePassWithDoppler() {
        val shares = windows(run(SdrMode.FM, doppler = true, seconds = 12.0)).map { toneShare(it, 1_000.0) }
        assertTrue("1 kHz tone lost in some window: ${shares.map { "%.2f".format(it) }}", shares.all { it > 0.5 })
    }

    @Test
    fun withoutDopplerTheFmSignalLeavesTheChannel() {
        val shares = windows(run(SdrMode.FM, doppler = false, seconds = 12.0)).map { toneShare(it, 1_000.0) }
        // At the start and at the end the signal is ±10 kHz away from the nominal frequency, outside the ±8 kHz filter.
        assertTrue("expected the tone to be lost without Doppler: ${shares.map { "%.2f".format(it) }}", shares.first() < 0.2 && shares.last() < 0.2)
    }

    @Test
    fun usbToneKeepsItsPitchWithDoppler() {
        val c = run(SdrMode.USB, doppler = true, seconds = 12.0)
        for (w in windows(c, 500)) {
            val best = (900..1_100 step 5).maxBy { toneShare(w, it.toDouble()) }
            assertEquals("USB tone pitch drifted", 1_000.0, best.toDouble(), 25.0)
        }
    }

    @Test
    fun fineOffsetMovesTheTunedPoint() {
        // The simulated carrier sits 3 kHz above the nominal frequency; USB tuned 3 kHz up hears 1 kHz again.
        val rr = rangeRate(4.0)
        val source = SimulatorSource(SdrMode.USB, start, pace = false) { t -> Doppler.downlinkHz(nominal + 3_000, rr(t)) }
        val sink = Capture()
        var last: ReceiverFrame? = null
        val rx = SatReceiver(source, ReceiverControls(nominal, SdrMode.USB, fineOffsetHz = 3_000, autoSquelch = false), rr, sink,
            clock = { source.timeMillis }, onFrame = { last = it })
        rx.open()
        repeat(200) { rx.step() }
        val w = sink.samples.takeLast(AUDIO_RATE / 2)
        assertTrue(toneShare(w, 1_000.0) > 0.5)
        val frame = checkNotNull(last)
        assertEquals(Doppler.downlinkHz(nominal + 3_000, rr(source.timeMillis)).toDouble(), frame.tunedHz.toDouble(), 300.0)
        assertTrue("receding at the end: about -10 kHz of Doppler", frame.dopplerHz in -11_000..-9_000)
        assertEquals(1_024, frame.spectrum.size)
    }

    @Test
    fun autoSquelchMutesNoiseAndOpensOnASignal() {
        fun level(signal: Double): Double {
            val source = SimulatorSource(SdrMode.FM, start, pace = false, signalLevel = signal) { nominal }
            val sink = Capture()
            val rx = SatReceiver(source, ReceiverControls(nominal, SdrMode.FM, dopplerOn = false, autoSquelch = true), { 0.0 }, sink,
                clock = { source.timeMillis })
            rx.open()
            repeat(150) { rx.step() }
            val tail = sink.samples.takeLast(AUDIO_RATE / 2)
            return sqrt(tail.sumOf { (it * it).toDouble() } / tail.size)
        }
        val noiseOnly = level(0.0)
        val withSignal = level(0.25)
        assertTrue("squelch should mute noise, rms=$noiseOnly", noiseOnly < 0.01)
        assertTrue("squelch should open on a signal, rms=$withSignal", withSignal > 0.1)
    }

    @Test
    fun dongleIsRetunedOnlyWhenTheSignalLeavesTheCapture() {
        val tunes = ArrayList<Long>()
        val inner = SimulatorSource(SdrMode.FM, start, pace = false) { nominal }
        val source = object : IqSource by inner {
            override fun open(center: Long, tuner: TunerSettings) { tunes += center; inner.open(center, tuner) }
            override fun tune(center: Long) { tunes += center; inner.tune(center) }
        }
        val rx = SatReceiver(source, ReceiverControls(nominal, SdrMode.FM), { 7.0 }, Capture(), clock = { inner.timeMillis })
        rx.open()
        repeat(50) { rx.step() }
        assertEquals("a whole pass of Doppler fits in one capture", 1, tunes.size)
        rx.controls = rx.controls.copy(fineOffsetHz = 200_000)
        repeat(5) { rx.step() }
        assertEquals(2, tunes.size)
        assertTrue(abs(tunes[1] - (nominal + 200_000 - 30_000)) < 15_000)
    }

    @Test
    fun followsARealIssPassAroundTca() {
        val iss = com.pt2vhf.sattool.core.Tle(
            "ISS (ZARYA)",
            "1 25544U 98067A   24001.50000000  .00016717  00000-0  30472-3 0  9990",
            "2 25544  51.6416 247.4627 0006703 130.5360 325.0288 15.50377579432501",
        )
        val obs = com.pt2vhf.sattool.core.Observer(-15.79, -47.88, 1100.0)
        val pass = com.pt2vhf.sattool.core.PassPredictor(com.pt2vhf.sattool.core.Tracker(iss), obs)
            .nextPasses(iss.epochMillis, 48.0).maxBy { it.maxElevationDeg }
        val tracker = com.pt2vhf.sattool.core.Tracker(iss)
        val rr: (Long) -> Double = { tracker.position(obs, it).rangeRateKmS }
        val t0 = pass.tcaMillis - 15_000
        // The simulated satellite uses its own tracker, as the real one would follow its own orbit.
        val satTracker = com.pt2vhf.sattool.core.Tracker(iss)
        val source = SimulatorSource(SdrMode.FM, t0, pace = false) { t -> Doppler.downlinkHz(nominal, satTracker.position(obs, t).rangeRateKmS) }
        val sink = Capture()
        val rx = SatReceiver(source, ReceiverControls(nominal, SdrMode.FM, autoSquelch = false), rr, sink, clock = { source.timeMillis })
        rx.open()
        repeat(30 * 50) { rx.step() }
        val shift = Doppler.shiftHz(nominal, rr(t0)) - Doppler.shiftHz(nominal, rr(t0 + 30_000))
        assertTrue("TCA should sweep several kHz in 30 s, got $shift Hz (max el ${pass.maxElevationDeg})", abs(shift) > 3_000)
        val shares = windows(sink).map { toneShare(it, 1_000.0) }
        assertTrue(shares.all { it > 0.5 })
    }

    @Test
    fun dspKeepsUpWithTheDongleRate() {
        val dsp = ChannelDsp(960_000, SdrMode.FM)
        val i = FloatArray(19_200) { kotlin.random.Random.nextFloat() - 0.5f }
        val q = FloatArray(19_200) { kotlin.random.Random.nextFloat() - 0.5f }
        val out = FloatArray(AUDIO_RATE / 50)
        repeat(100) { dsp.process(i, q, i.size, out) }
        val t = System.nanoTime()
        repeat(500) { dsp.offsetHz = it * 10.0; dsp.process(i, q, i.size, out) }
        val seconds = (System.nanoTime() - t) / 1e9
        println("10 s of 960 kS/s IQ processed in %.2f s".format(seconds))
        assertTrue(seconds < 5.0)
    }

    @Test
    fun audioTapGetsTheAudioEvenWithTheSquelchClosed() {
        val source = SimulatorSource(SdrMode.FM, start, pace = false) { nominal }
        val sink = Capture()
        val tapped = ArrayList<Float>()
        val rx = SatReceiver(source, ReceiverControls(nominal, SdrMode.FM, dopplerOn = false, autoSquelch = false, squelchDb = 0f), { 0.0 }, sink,
            clock = { source.timeMillis })
        rx.audioTap = { buf, n -> for (k in 0 until n) tapped += buf[k] }
        rx.open()
        repeat(100) { rx.step() }
        assertEquals(sink.samples.size, tapped.size)
        assertTrue("speaker muted by the squelch", sink.samples.takeLast(4_800).all { abs(it) < 1e-3 })
        assertTrue("SSTV still gets the 1 kHz tone", toneShare(tapped.takeLast(AUDIO_RATE / 2), 1_000.0) > 0.5)
    }

    @Test
    fun wideSpectrumShowsASignalAwayFromTheChannel() {
        // A USB station 30 kHz above the tuned point of a linear transponder, outside the 48 kHz channel view.
        val station = nominal + 30_000
        val source = SimulatorSource(SdrMode.USB, start, pace = false) { station }
        var last: ReceiverFrame? = null
        val rx = SatReceiver(
            source, ReceiverControls(nominal, SdrMode.USB, dopplerOn = false, autoSquelch = false),
            { null }, Capture(), clock = { source.timeMillis }, onFrame = { last = it },
        )
        rx.open()
        repeat(50) { rx.step() }
        val f = last!!
        val wide = f.wideSpectrum!!
        val peak = wide.indices.maxByOrNull { wide[it] }!!
        val peakHz = f.captureHz + (peak - wide.size / 2).toLong() * f.captureRate / wide.size
        assertTrue("peak at $peakHz, station at $station", abs(peakHz - (station + 1_000)) < 1_000)
        assertTrue(f.captureHz < nominal && nominal - f.captureHz < f.captureRate / 2)
    }

    @Test
    fun modesForSatNogsTransmitters() {
        assertEquals(SdrMode.FM, SdrMode.forTransmitter("FM", false))
        assertEquals(SdrMode.FM, SdrMode.forTransmitter("AFSK", false))
        assertEquals(SdrMode.FM, SdrMode.forTransmitter("SSTV", false))
        assertEquals(SdrMode.USB, SdrMode.forTransmitter("USB", true))
        assertEquals(SdrMode.USB, SdrMode.forTransmitter(null, true))
        assertEquals(SdrMode.LSB, SdrMode.forTransmitter("LSB", true))
        assertEquals(SdrMode.CW, SdrMode.forTransmitter("CW", false))
        assertEquals(SdrMode.USB, SdrMode.forTransmitter("BPSK", false))
        assertEquals(SdrMode.FM, SdrMode.forTransmitter(null, false))
    }
}
