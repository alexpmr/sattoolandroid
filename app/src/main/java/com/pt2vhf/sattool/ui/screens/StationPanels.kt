package com.pt2vhf.sattool.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pt2vhf.sattool.R
import com.pt2vhf.sattool.container
import com.pt2vhf.sattool.core.Doppler
import com.pt2vhf.sattool.core.Observer
import com.pt2vhf.sattool.core.Tle
import com.pt2vhf.sattool.data.Transmitter
import com.pt2vhf.sattool.station.LinkStatus
import com.pt2vhf.sattool.ui.components.Fmt
import com.pt2vhf.sattool.ui.components.Panel
import com.pt2vhf.sattool.ui.theme.Alert
import com.pt2vhf.sattool.ui.theme.Amber
import com.pt2vhf.sattool.ui.theme.Mono
import com.pt2vhf.sattool.ui.theme.Signal
import com.pt2vhf.sattool.ui.theme.TextDim

/**
 * Radio (Doppler) and rotor through Hamlib rigctld / rotctld on the network, as in the SAT Tool for Windows.
 * The addresses are set in Settings; without them the panel only says where to set them.
 */
@Composable
fun StationPanel(norad: Int, tle: Tle, tx: Transmitter?, observer: () -> Observer, rigAddress: String, rotorAddress: String) {
    val station = LocalContext.current.container.station
    val st by station.state.collectAsStateWithLifecycle()
    val mine = st.norad == norad
    Panel {
        Text(stringResource(R.string.station_title), style = MaterialTheme.typography.titleMedium)
        if (rigAddress.isBlank() && rotorAddress.isBlank()) {
            Text(stringResource(R.string.station_not_set), color = TextDim, fontSize = 12.sp)
            return@Panel
        }
        if (rigAddress.isNotBlank()) {
            val on = mine && st.rig != LinkStatus.OFF
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.station_rig))
                    Text(rigAddress, color = TextDim, fontSize = 12.sp)
                }
                Switch(on, { want ->
                    if (want && tx != null) station.startRig(norad, tle, observer, tx, rigAddress) else station.stopRig()
                }, enabled = tx != null)
            }
            if (mine) LinkLine(st.rig, st.rigError) {
                listOfNotNull(st.rxHz?.let { "↓ " + Doppler.formatMHz(it) }, st.txHz?.let { "↑ " + Doppler.formatMHz(it) }).joinToString("   ")
            }
        }
        if (rotorAddress.isNotBlank()) {
            val on = mine && st.rotor != LinkStatus.OFF
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.station_rotor))
                    Text(rotorAddress, color = TextDim, fontSize = 12.sp)
                }
                Switch(on, { want -> if (want) station.startRotor(norad, tle, observer, rotorAddress) else station.stopRotor() })
            }
            if (mine) LinkLine(st.rotor, st.rotorError) {
                if (st.rotorAz != null && st.rotorEl != null) "Az ${Fmt.roundDeg(st.rotorAz!!)}  El ${Fmt.roundDeg(st.rotorEl!!)}" else ""
            }
        }
        Text(stringResource(R.string.station_note), color = TextDim, fontSize = 11.sp)
    }
}

@Composable
private fun LinkLine(status: LinkStatus, error: String?, detail: () -> String) {
    when (status) {
        LinkStatus.OFF -> {}
        LinkStatus.CONNECTING -> Text(stringResource(R.string.station_connecting), color = Amber, fontSize = 12.sp)
        LinkStatus.ON -> Text(detail(), fontFamily = Mono, color = Signal, fontSize = 13.sp)
        LinkStatus.ERROR -> Text(
            stringResource(R.string.station_error) + if (error == "address") "" else ": $error",
            color = Alert, fontSize = 12.sp,
        )
    }
}

/** APRS / AX.25 packets decoded from the receiver audio (AFSK 1200), newest on top. */
@Composable
fun AprsPanel(norad: Int, receiving: Boolean, defaultOn: Boolean) {
    val aprs = LocalContext.current.container.aprs
    val packets by aprs.packets.collectAsStateWithLifecycle()
    val active by aprs.active.collectAsStateWithLifecycle()
    val mine = packets.filter { it.norad == norad }
    LaunchedEffect(norad, receiving, defaultOn) { if (receiving && defaultOn) aprs.enable(norad, true) }
    val on = receiving && active == norad
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.aprs_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.aprs_help), color = TextDim, fontSize = 12.sp)
            }
            Switch(on, { want -> aprs.enable(norad, want) }, enabled = receiving)
        }
        if (mine.isEmpty()) {
            if (on) Text(stringResource(R.string.aprs_waiting), color = TextDim, fontSize = 12.sp)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                mine.take(30).forEach { p ->
                    Text(Fmt.time(p.timeMillis) + "  " + p.text, fontFamily = Mono, fontSize = 12.sp)
                }
            }
            TextButton(onClick = { aprs.clear() }) { Text(stringResource(R.string.aprs_clear)) }
        }
    }
}
