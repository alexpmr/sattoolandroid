package com.pt2vhf.sattool.station

import com.pt2vhf.sattool.core.Doppler
import com.pt2vhf.sattool.core.Observer
import com.pt2vhf.sattool.core.Tle
import com.pt2vhf.sattool.core.Tracker
import com.pt2vhf.sattool.core.station.HamlibLink
import com.pt2vhf.sattool.core.station.Rigctld
import com.pt2vhf.sattool.core.station.Rotctld
import com.pt2vhf.sattool.core.station.parseHostPort
import com.pt2vhf.sattool.data.Transmitter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

enum class LinkStatus { OFF, CONNECTING, ON, ERROR }

data class StationState(
    val norad: Int = 0,
    val rig: LinkStatus = LinkStatus.OFF,
    val rotor: LinkStatus = LinkStatus.OFF,
    val rigError: String? = null,
    val rotorError: String? = null,
    val rxHz: Long? = null,
    val txHz: Long? = null,
    /** Last position the rotor reported. */
    val rotorAz: Double? = null,
    val rotorEl: Double? = null,
)

/**
 * Radio and rotor through Hamlib over the network, like the SAT Tool for Windows: rigctld gets the RX and
 * TX frequencies with Doppler every second (never while the radio transmits), rotctld follows the satellite
 * while it is above the horizon. PTT is never touched.
 */
class StationController {
    private val _state = MutableStateFlow(StationState())
    val state: StateFlow<StationState> = _state.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var rigJob: Job? = null
    private var rotorJob: Job? = null

    /** Follows [tle] on the radio at [address] (rigctld), with the transmitter [tx]. */
    fun startRig(norad: Int, tle: Tle, observer: () -> Observer, tx: Transmitter, address: String) {
        stopRig()
        val hp = parseHostPort(address, 4532)
        if (hp == null) {
            _state.update { it.copy(norad = norad, rig = LinkStatus.ERROR, rigError = "address") }
            return
        }
        _state.update { it.copy(norad = norad, rig = LinkStatus.CONNECTING, rigError = null) }
        rigJob = scope.launch {
            val rig = Rigctld(HamlibLink(hp.first, hp.second))
            val tracker = Tracker(tle)
            val (down, up) = workingPoint(tx)
            try {
                rig.probe()
                _state.update { it.copy(rig = LinkStatus.ON) }
                var failures = 0
                while (isActive) {
                    try {
                        val rr = tracker.position(observer(), System.currentTimeMillis()).rangeRateKmS
                        val rx = down?.let { Doppler.downlinkHz(it, rr) }
                        val txHz = up?.let { Doppler.uplinkHz(it, rr) }
                        val mode = tx.mode
                        if (rx != null) rig.setRx(rx, mode)
                        if (txHz != null) rig.setTx(txHz, mode)
                        failures = 0
                        _state.update { it.copy(rig = LinkStatus.ON, rigError = null, rxHz = rx, txHz = txHz) }
                    } catch (e: Exception) {
                        if (++failures >= 3) throw e
                    }
                    delay(1_000)
                }
            } catch (e: Exception) {
                if (isActive) _state.update { it.copy(rig = LinkStatus.ERROR, rigError = e.message ?: e.javaClass.simpleName) }
            } finally {
                rig.close()
            }
        }
    }

    /** Points the rotor at [address] (rotctld) at [tle] while it is above the horizon. */
    fun startRotor(norad: Int, tle: Tle, observer: () -> Observer, address: String) {
        stopRotor()
        val hp = parseHostPort(address, 4533)
        if (hp == null) {
            _state.update { it.copy(norad = norad, rotor = LinkStatus.ERROR, rotorError = "address") }
            return
        }
        _state.update { it.copy(norad = norad, rotor = LinkStatus.CONNECTING, rotorError = null) }
        rotorJob = scope.launch {
            val rot = Rotctld(HamlibLink(hp.first, hp.second))
            val tracker = Tracker(tle)
            try {
                val (az0, el0) = rot.position()
                _state.update { it.copy(rotor = LinkStatus.ON, rotorAz = az0, rotorEl = el0) }
                var lastAz = Double.NaN
                var lastEl = Double.NaN
                var failures = 0
                while (isActive) {
                    try {
                        val p = tracker.position(observer(), System.currentTimeMillis())
                        if (p.elevationDeg > 0 && (lastAz.isNaN() || angle(p.azimuthDeg, lastAz) >= 2.0 || abs(p.elevationDeg - lastEl) >= 2.0)) {
                            rot.move(p.azimuthDeg, p.elevationDeg)
                            lastAz = p.azimuthDeg
                            lastEl = p.elevationDeg
                        }
                        val (az, el) = rot.position()
                        failures = 0
                        _state.update { it.copy(rotor = LinkStatus.ON, rotorError = null, rotorAz = az, rotorEl = el) }
                    } catch (e: Exception) {
                        if (++failures >= 3) throw e
                    }
                    delay(1_000)
                }
            } catch (e: Exception) {
                if (isActive) _state.update { it.copy(rotor = LinkStatus.ERROR, rotorError = e.message ?: e.javaClass.simpleName) }
            } finally {
                rot.stop()
                rot.close()
            }
        }
    }

    fun stopRig() {
        rigJob?.cancel()
        rigJob = null
        _state.update { it.copy(rig = LinkStatus.OFF, rigError = null, rxHz = null, txHz = null) }
    }

    fun stopRotor() {
        rotorJob?.cancel()
        rotorJob = null
        _state.update { it.copy(rotor = LinkStatus.OFF, rotorError = null) }
    }

    fun stopAll() { stopRig(); stopRotor() }

    private fun angle(a: Double, b: Double): Double {
        val d = abs(a - b) % 360.0
        return if (d > 180) 360 - d else d
    }

    companion object {
        /**
         * Frequencies on the satellite to work with: the listed ones, or the middle of a linear transponder
         * (the uplink follows the inversion).
         */
        fun workingPoint(t: Transmitter): Pair<Long?, Long?> {
            val dl = t.downlinkLow
            val dh = t.downlinkHigh
            val ul = t.uplinkLow
            val uh = t.uplinkHigh
            if (dl != null && dh != null && dh > dl && ul != null && uh != null && uh > ul) {
                return (dl + dh) / 2 to (ul + uh) / 2
            }
            return dl to ul
        }
    }
}
