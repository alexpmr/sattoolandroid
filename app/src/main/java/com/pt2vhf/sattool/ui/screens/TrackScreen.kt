package com.pt2vhf.sattool.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pt2vhf.sattool.R
import com.pt2vhf.sattool.core.Doppler
import com.pt2vhf.sattool.core.Pass
import com.pt2vhf.sattool.core.PassPredictor
import com.pt2vhf.sattool.core.SatPosition
import com.pt2vhf.sattool.core.Tracker
import com.pt2vhf.sattool.core.sdr.SdrMode
import com.pt2vhf.sattool.container
import com.pt2vhf.sattool.sdr.SdrStatus
import com.pt2vhf.sattool.data.Transmitter
import com.pt2vhf.sattool.data.selectFor
import com.pt2vhf.sattool.ui.MainViewModel
import com.pt2vhf.sattool.ui.components.Chip
import com.pt2vhf.sattool.ui.components.Fmt
import com.pt2vhf.sattool.ui.components.Panel
import com.pt2vhf.sattool.ui.components.PassBanner
import com.pt2vhf.sattool.ui.components.PolarPlot
import com.pt2vhf.sattool.ui.components.Readout
import com.pt2vhf.sattool.ui.components.ScreenHeader
import com.pt2vhf.sattool.ui.theme.Amber
import com.pt2vhf.sattool.ui.theme.Mono
import com.pt2vhf.sattool.ui.theme.Signal
import com.pt2vhf.sattool.ui.theme.Sky
import com.pt2vhf.sattool.ui.theme.TextDim
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun TrackScreen(
    vm: MainViewModel, norad: Int, onBack: () -> Unit, onPoint: () -> Unit, onSstv: () -> Unit, onSdr: () -> Unit = {},
    onRecordings: () -> Unit = {},
) {
    val tles by vm.repository.tles.collectAsStateWithLifecycle()
    val txMap by vm.repository.transmitters.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val obs by vm.observer.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val tle = remember(tles, norad) { tles.firstOrNull { it.catalogNumber == norad } }
    if (tle == null) {
        Column(Modifier.fillMaxSize()) {
            ScreenHeader("#$norad", onBack = onBack)
            Text(stringResource(R.string.sat_not_found), Modifier.padding(16.dp), color = TextDim)
        }
        return
    }
    val tracker = remember(tle) { Tracker(tle) }
    val pos: SatPosition? = remember(now, tracker, obs) { runCatching { tracker.position(obs.observer, now) }.getOrNull() }
    val pass: Pass? by produceState<Pass?>(null, tle, obs, now / 60_000) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                PassPredictor(Tracker(tle), obs.observer).nextPasses(System.currentTimeMillis(), 48.0, 0.0, 1).firstOrNull()
            }.getOrNull()
        }
    }
    val transmitters = txMap[norad].orEmpty().sortedWith(compareByDescending<Transmitter> { it.isTransponder }.thenBy { it.downlinkLow ?: Long.MAX_VALUE })
    val fav = norad in settings.favorites
    var showLog by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tle.name, "#$norad · ${String.format(java.util.Locale.ROOT, "%.1f", tracker.periodMinutes)} min", onBack = onBack) {
            IconButton(onClick = { vm.toggleFavorite(norad) }) {
                Icon(if (fav) Icons.Filled.Star else Icons.Filled.StarBorder, stringResource(R.string.favorite), tint = if (fav) Amber else TextDim)
            }
        }
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 0. Elevation now and time left, big (countdown and beeps before AOS)
            PassBanner(pass, pos?.elevationDeg, now)
            // 1. The satellite in the sky, to point the antenna
            Panel {
                if (pos != null) PointingRows(pos, pass, now)
                val track = pass?.track.orEmpty()
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    PolarPlot(track, pos?.let { it.azimuthDeg to it.elevationDeg }, Modifier.fillMaxWidth(0.85f))
                }
                pass?.let { p ->
                    Stars(p.stars)
                    Text(
                        "AOS ${Fmt.shortTime(p.aosMillis)} ${Fmt.compass(p.aosAzimuthDeg)} · TCA ${Fmt.roundDeg(p.maxElevationDeg)} · LOS ${Fmt.shortTime(p.losMillis)} ${Fmt.compass(p.losAzimuthDeg)}",
                        fontFamily = Mono, fontSize = 12.sp, color = TextDim,
                    )
                }
            }
            // 2. Frequencies with Doppler
            ModeSelector(transmitters, settings.selectedTx[norad], pos?.rangeRateKmS ?: 0.0, onSelect = null)
            // 3. Waterfall of the RTL-SDR receiver (live while it is on for this satellite)
            WaterfallPanel(norad, onSdr, onRecordings)
            // 4. The rest
            if (pos != null) LivePanel(pos)
            StationPanel(norad, tle, transmitters.selectFor(settings.selectedTx[norad]), { vm.observer.value.observer },
                settings.rigAddress, settings.rotorAddress)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onPoint, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Explore, null)
                    Text(" " + stringResource(R.string.point_antenna))
                }
                OutlinedButton(onClick = { showLog = true }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Edit, null)
                    Text(" " + stringResource(R.string.log_qso))
                }
            }
            val hasSstv = transmitters.any { it.isSstv }
            if (hasSstv) {
                Button(onClick = onSstv, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Image, null)
                    Text(" " + stringResource(R.string.sstv_receive))
                }
            } else {
                OutlinedButton(onClick = onSstv, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Image, null)
                    Text(" " + stringResource(R.string.sstv_receive))
                }
            }
            // AMSAT status of the last days, below the basic data and the actions
            AmsatPanel(vm, norad, tle.name, allowReport = true)
        }
    }
    if (showLog) {
        val t = transmitters.selectFor(settings.selectedTx[norad])
        QsoDialog(
            satName = tle.name,
            defaultTxHz = t?.uplinkLow,
            defaultRxHz = t?.downlinkLow,
            defaultMode = t?.mode ?: "FM",
            myGrid = com.pt2vhf.sattool.core.Maidenhead.fromLatLon(obs.observer.latDeg, obs.observer.lonDeg),
            onDismiss = { showLog = false },
            onSave = { vm.addQso(it); showLog = false },
        )
    }
}

@Composable
private fun PointingRows(pos: SatPosition, pass: Pass?, now: Long) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (pos.aboveHorizon) Chip(stringResource(R.string.in_view), Signal) else Chip(stringResource(R.string.below_horizon), TextDim)
        Chip(stringResource(if (pos.sunlit) R.string.sunlit else R.string.eclipsed), if (pos.sunlit) Amber else Sky)
        Box(Modifier.weight(1f))
        pass?.let {
            val txt = if (now < it.aosMillis) "AOS −" + Fmt.countdown(it.aosMillis - now)
            else "LOS −" + Fmt.countdown(it.losMillis - now)
            Text(txt, fontFamily = Mono, color = Amber)
        }
    }
    Row(Modifier.fillMaxWidth()) {
        Readout("Az", Fmt.deg(pos.azimuthDeg) + " " + Fmt.compass(pos.azimuthDeg), Modifier.weight(1f))
        Readout("El", Fmt.deg(pos.elevationDeg), Modifier.weight(1f), valueColor = if (pos.aboveHorizon) Signal else Color0)
    }
}

@Composable
private fun LivePanel(pos: SatPosition) {
    Panel {
        Row(Modifier.fillMaxWidth()) {
            Readout(stringResource(R.string.range), Fmt.km(pos.rangeKm), Modifier.weight(1f))
            Readout(stringResource(R.string.range_rate), Fmt.kmS(pos.rangeRateKmS), Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth()) {
            Readout(stringResource(R.string.altitude), Fmt.km(pos.altKm), Modifier.weight(1f))
            Readout(stringResource(R.string.subpoint), Fmt.latLon(pos.latDeg, pos.lonDeg), Modifier.weight(1f))
        }
    }
}

/** Live waterfall of the RTL-SDR when it is receiving this satellite; otherwise the button that opens the receiver. */
@Composable
private fun WaterfallPanel(norad: Int, onSdr: () -> Unit, onRecordings: () -> Unit) {
    val sdr = LocalContext.current.container.sdr
    val state by sdr.state.collectAsStateWithLifecycle()
    val frame = state.frame.takeIf { state.norad == norad && state.status == SdrStatus.ON }
    Panel {
        if (frame != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.sdr_spectrum), style = MaterialTheme.typography.labelSmall, color = TextDim, modifier = Modifier.weight(1f))
                Text("%.0f dBFS".format(frame.levelDb), fontFamily = Mono, fontSize = 12.sp, color = if (frame.squelchOpen) Signal else TextDim)
            }
            SpectrumView(frame, sdr.mode ?: SdrMode.FM)
            RecordControls(receiving = true, onOpenList = onRecordings)
        }
        Button(onClick = onSdr, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Radio, null)
            Text(" " + stringResource(R.string.sdr_listen))
        }
    }
}

private val Color0 = androidx.compose.ui.graphics.Color.Unspecified

@Composable
fun FrequencyPanel(list: List<Transmitter>, rangeRate: Double, maxItems: Int = Int.MAX_VALUE) {
    Panel {
        Text(stringResource(R.string.frequencies_doppler), style = MaterialTheme.typography.titleMedium)
        if (list.isEmpty()) {
            Text(stringResource(R.string.no_transmitters), color = TextDim)
            return@Panel
        }
        list.take(maxItems).forEachIndexed { i, t ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(t.description, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    t.mode?.let { Chip(it, Sky) }
                    if (t.invert) Chip("INV", Amber)
                }
                t.downlinkLow?.let { dl ->
                    FreqLine("↓ RX", dl, Doppler.downlinkHz(dl, rangeRate), t.downlinkHigh?.let { Doppler.downlinkHz(it, rangeRate) })
                }
                t.uplinkLow?.let { ul ->
                    FreqLine("↑ TX", ul, Doppler.uplinkHz(ul, rangeRate), t.uplinkHigh?.let { Doppler.uplinkHz(it, rangeRate) })
                }
            }
        }
        Text(stringResource(R.string.doppler_note), color = TextDim, fontSize = 11.sp)
    }
}

@Composable
private fun FreqLine(label: String, nominal: Long, corrected: Long, correctedHigh: Long?) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(label, fontFamily = Mono, color = TextDim, fontSize = 12.sp, modifier = Modifier.padding(end = 8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                Doppler.formatMHz(corrected) + (correctedHigh?.let { " – " + Doppler.formatMHz(it) } ?: ""),
                fontFamily = Mono, fontSize = 18.sp, color = Amber,
            )
            val shift = corrected - nominal
            Text(
                "${Doppler.formatMHz(nominal)}  (${if (shift >= 0) "+" else ""}$shift Hz)",
                fontFamily = Mono, fontSize = 11.sp, color = TextDim,
            )
        }
    }
}
