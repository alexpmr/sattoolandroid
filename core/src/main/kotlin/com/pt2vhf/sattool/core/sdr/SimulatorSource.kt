package com.pt2vhf.sattool.core.sdr

import java.io.IOException
import java.util.Random
import java.util.concurrent.locks.LockSupport
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * A satellite downlink without hardware: noise plus one carrier whose frequency follows [signalHz]
 * (the real Doppler of the pass), modulated in [mode] with a 1 kHz tone. Lets the operator see the
 * correction at work, and the tests check that the receiver keeps the signal in the channel.
 */
class SimulatorSource(
    private val mode: SdrMode,
    private val startMillis: Long,
    private val pace: Boolean = true,
    private val signalLevel: Double = 0.25,
    private val signalHz: (timeMillis: Long) -> Long,
) : IqSource {
    override val rate = 240_000
    private val random = Random(25)
    private var center = 0L
    private var samples = 0L
    private var phase = 0.0
    private var tonePhase = 0.0
    private var nextBlock = 0L
    @Volatile private var closed = false

    /** Time of the next sample, on the simulated clock. */
    val timeMillis: Long get() = startMillis + samples * 1_000 / rate

    override fun open(center: Long, tuner: TunerSettings) {
        nextBlock = System.nanoTime()
        tune(center)
    }

    override fun tune(center: Long) { this.center = center }

    override fun apply(tuner: TunerSettings) = Unit

    override fun read(i: FloatArray, q: FloatArray) {
        if (pace) {
            while (!closed) {
                val delay = nextBlock - System.nanoTime()
                if (delay <= 0) break
                LockSupport.parkNanos(delay)
            }
        }
        if (closed) throw IOException("stopped")
        val offset = 2 * PI * (signalHz(timeMillis) - center) / rate
        val toneStep = 2 * PI * 1_000 / rate
        val deviation = 2 * PI * 3_000 / rate
        for (n in i.indices) {
            val tone = sin(tonePhase)
            var amplitude = signalLevel
            var side = 0.0
            when (mode) {
                SdrMode.FM -> phase += deviation * tone
                SdrMode.USB -> side = tonePhase
                SdrMode.LSB -> side = -tonePhase
                SdrMode.AM -> amplitude *= 1 + 0.5 * tone
                SdrMode.CW -> if ((samples / (rate / 10)) % 3 == 2L) amplitude = 0.0
            }
            i[n] = ((random.nextFloat() - 0.5f) * 0.07f + amplitude * cos(phase + side)).toFloat()
            q[n] = ((random.nextFloat() - 0.5f) * 0.07f + amplitude * sin(phase + side)).toFloat()
            phase = wrap(phase + offset)
            tonePhase = wrap(tonePhase + toneStep)
            samples++
        }
        nextBlock = maxOf(nextBlock, System.nanoTime() - 30_000_000L) + i.size * 1_000_000_000L / rate
    }

    override fun close() { closed = true }

    private fun wrap(x: Double) = when {
        x >= PI -> x - 2 * PI
        x < -PI -> x + 2 * PI
        else -> x
    }
}
