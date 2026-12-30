package com.pt2vhf.sattool.aprs

import com.pt2vhf.sattool.core.aprs.AfskDemodulator
import com.pt2vhf.sattool.core.aprs.Ax25
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

data class AprsPacket(val timeMillis: Long, val norad: Int, val text: String)

/**
 * Decodes APRS / AX.25 (AFSK 1200) from the RTL-SDR audio, like the SAT Tool for Windows: the ISS
 * digipeater and other packet satellites. Decoding runs on its own thread so the audio never waits.
 */
class AprsMonitor {
    private val _packets = MutableStateFlow<List<AprsPacket>>(emptyList())
    val packets: StateFlow<List<AprsPacket>> = _packets.asStateFlow()

    private val _active = MutableStateFlow(0)
    /** Satellite being decoded, or 0 when off. */
    val active: StateFlow<Int> = _active.asStateFlow()
    val norad: Int get() = _active.value
    private val queue = ArrayBlockingQueue<FloatArray>(200)
    private var worker: Thread? = null

    @Synchronized
    fun enable(norad: Int, on: Boolean) {
        if (!on) {
            _active.value = 0
            worker?.interrupt()
            worker = null
            queue.clear()
            return
        }
        _active.value = norad
        if (worker != null) return
        val t = Thread({
            val demod = AfskDemodulator()
            try {
                while (!Thread.currentThread().isInterrupted) {
                    val block = queue.poll(500, TimeUnit.MILLISECONDS) ?: continue
                    for (frame in demod.process(block)) {
                        val p = AprsPacket(System.currentTimeMillis(), this.norad, Ax25.toText(frame))
                        _packets.update { (listOf(p) + it).take(200) }
                    }
                }
            } catch (_: InterruptedException) {
            }
        }, "PT2VHF-APRS")
        t.isDaemon = true
        worker = t
        t.start()
    }

    /** Receiver thread: one block of audio as heard. */
    fun onAudio(samples: FloatArray, count: Int) {
        if (norad == 0) return
        queue.offer(samples.copyOf(count))
    }

    fun clear() { _packets.value = emptyList() }
}
