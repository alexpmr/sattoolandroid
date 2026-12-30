package com.pt2vhf.sattool.sdr

import android.os.Process
import com.pt2vhf.sattool.core.Observer
import com.pt2vhf.sattool.core.Tle
import com.pt2vhf.sattool.core.Tracker
import com.pt2vhf.sattool.core.sdr.IqSource
import com.pt2vhf.sattool.core.sdr.ReceiverControls
import com.pt2vhf.sattool.core.sdr.ReceiverFrame
import com.pt2vhf.sattool.core.sdr.SatReceiver
import com.pt2vhf.sattool.core.sdr.SdrError
import com.pt2vhf.sattool.core.Doppler
import com.pt2vhf.sattool.core.sdr.SimulatorSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class SdrStatus { OFF, STARTING, ON, ERROR }

data class SdrState(
    val status: SdrStatus = SdrStatus.OFF,
    val norad: Int = 0,
    val error: SdrError? = null,
    val device: String? = null,
    val frame: ReceiverFrame? = null,
)

/**
 * The one RTL-SDR receiver of the app. It lives in the app container, so it keeps playing while the
 * operator moves to the pointing screen, and stops when the app leaves the foreground.
 */
class SdrController {
    private val _state = MutableStateFlow(SdrState())
    val state: StateFlow<SdrState> = _state.asStateFlow()
    private var receiver: SatReceiver? = null

    /** Demodulated audio before volume and squelch, 48 kHz; for the SSTV decoder. */
    @Volatile var audioTap: ((FloatArray, Int) -> Unit)? = null

    /** Same audio as [audioTap], for the APRS decoder (both can run at once). */
    @Volatile var packetTap: ((FloatArray, Int) -> Unit)? = null

    /** Audio as heard (after the squelch, before the volume), 48 kHz; for the recorder and the APRS decoder. */
    @Volatile var recordTap: ((FloatArray, Int) -> Unit)? = null

    /** Every receiver frame, on the receiver thread (the pass video draws its waterfall from them). */
    @Volatile var frameListener: ((ReceiverFrame) -> Unit)? = null

    /** What is being received: satellite, orbit and observer, for the recorder, the video and the notification. */
    class Session(val norad: Int, val tle: Tle, val observer: () -> Observer, val modeLabel: () -> String)

    @Volatile var session: Session? = null
        private set

    /** Told when reception starts (true) and ends (false); the app keeps a foreground service meanwhile. */
    var onActive: ((active: Boolean, title: String?) -> Unit)? = null

    /** Marks a USB request in progress (the driver app is asking for the dongle). */
    fun starting(norad: Int) {
        stop()
        _state.value = SdrState(SdrStatus.STARTING, norad)
    }

    fun fail(norad: Int, error: SdrError) {
        stop()
        _state.value = SdrState(SdrStatus.ERROR, norad, error)
    }

    /** Starts receiving [tle] from [source]; Doppler comes from the orbit and [observer]. */
    fun start(norad: Int, tle: Tle, observer: () -> Observer, source: IqSource, controls: ReceiverControls, device: String?) {
        receiver?.close()
        val tracker = Tracker(tle) // own instance: SGP4 is not thread-safe
        val sink = try {
            AudioTrackSink(source.settleBlocks.coerceAtLeast(4) * 32)
        } catch (e: Exception) {
            source.close()
            fail(norad, SdrError.AUDIO)
            return
        }
        val rx = SatReceiver(
            source, controls,
            rangeRate = { t -> runCatching { tracker.position(observer(), t).rangeRateKmS }.getOrNull() },
            sink = sink,
            onFrame = { f ->
                // The video must never stop the reception (v0.10.1)
                runCatching { frameListener?.invoke(f) }
                _state.update { if (it.norad == norad) it.copy(frame = f) else it }
            },
        )
        rx.audioTap = { a, n ->
            audioTap?.invoke(a, n)
            packetTap?.invoke(a, n)
        }
        rx.recordTap = { a, n -> runCatching { recordTap?.invoke(a, n) } }
        session = Session(norad, tle, observer) { rx.controls.mode.label }
        receiver = rx
        _state.value = SdrState(SdrStatus.STARTING, norad, device = device)
        onActive?.invoke(true, tle.name)
        rx.start(
            onStarted = { _state.update { if (it.norad == norad) it.copy(status = SdrStatus.ON) else it } },
            onError = { e ->
                if (receiver === rx) {
                    receiver = null
                    session = null
                    onActive?.invoke(false, null)
                }
                _state.update { if (it.norad == norad) it.copy(status = SdrStatus.ERROR, error = e, frame = null) else it }
            },
            prepareThread = { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) },
        )
    }

    /** Demodulator of the running receiver, for the waterfall on the satellite screen. */
    val mode get() = receiver?.controls?.mode

    fun update(controls: ReceiverControls) {
        receiver?.controls = controls
    }

    fun stop() {
        receiver?.close()
        if (receiver != null) onActive?.invoke(false, null)
        receiver = null
        session = null
        _state.update { SdrState(SdrStatus.OFF, it.norad) }
    }

    companion object {
        /** Demo source: the satellite's real Doppler on a simulated carrier, no hardware needed. */
        fun demoSource(tle: Tle, observer: () -> Observer, controls: ReceiverControls): IqSource {
            val tracker = Tracker(tle)
            val onSat = controls.nominalHz + controls.fineOffsetHz
            return SimulatorSource(controls.mode, System.currentTimeMillis()) { t ->
                runCatching { Doppler.downlinkHz(onSat, tracker.position(observer(), t).rangeRateKmS) }.getOrDefault(onSat)
            }
        }
    }
}
