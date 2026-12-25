package com.pt2vhf.sattool.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pt2vhf.sattool.R
import com.pt2vhf.sattool.core.Tracker
import com.pt2vhf.sattool.data.SatRepository
import com.pt2vhf.sattool.data.Transmitter
import com.pt2vhf.sattool.ui.components.Panel
import com.pt2vhf.sattool.ui.components.ScreenHeader
import com.pt2vhf.sattool.ui.components.categoryLabel
import com.pt2vhf.sattool.ui.MainViewModel
import com.pt2vhf.sattool.ui.theme.Amber
import com.pt2vhf.sattool.ui.theme.TextDim
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Satellite settings: operating mode choice and all known transmitters. Opened from the Satellites tab. */
@Composable
fun SatelliteDetailScreen(vm: MainViewModel, norad: Int, onBack: () -> Unit, onTrack: () -> Unit, onSstv: () -> Unit) {
    val tles by vm.repository.tles.collectAsStateWithLifecycle()
    val txMap by vm.repository.transmitters.collectAsStateWithLifecycle()
    val cats by vm.repository.categories.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val obs by vm.observer.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val tle = remember(tles, norad) { tles.firstOrNull { it.catalogNumber == norad } }
    val tracker = remember(tle) { tle?.let { Tracker(it) } }
    val rr = remember(now / 2000, tracker, obs) { tracker?.let { runCatching { it.position(obs.observer, System.currentTimeMillis()).rangeRateKmS }.getOrNull() } ?: 0.0 }
    val transmitters = txMap[norad].orEmpty()
        .sortedWith(compareByDescending<Transmitter> { it.amateurScore }.thenBy { it.downlinkLow ?: Long.MAX_VALUE })
    val fav = norad in settings.favorites
    val manualList by vm.repository.manual.collectAsStateWithLifecycle()
    val manual = manualList.firstOrNull { it.toTle()?.catalogNumber == norad }
    var editing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tle?.name ?: "#$norad", "#$norad", onBack = onBack) {
            IconButton(onClick = { vm.toggleFavorite(norad) }) {
                Icon(if (fav) Icons.Filled.Star else Icons.Filled.StarBorder, stringResource(R.string.favorite), tint = if (fav) Amber else TextDim)
            }
        }
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onTrack, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.MyLocation, null); Text(" " + stringResource(R.string.track))
                }
                if (transmitters.any { it.isSstv }) {
                    OutlinedButton(onClick = onSstv, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Image, null); Text(" SSTV")
                    }
                }
            }
            AmsatPanel(vm, norad, tle?.name ?: "#$norad", allowReport = false)
            if (transmitters.isNotEmpty()) {
                Text(stringResource(R.string.mode_choice_hint), color = TextDim, fontSize = 13.sp)
                ModeSelector(transmitters, settings.selectedTx[norad], rr, onSelect = { t ->
                    vm.updateSettings { it.copy(selectedTx = it.selectedTx + (norad to t.uuid)) }
                })
            }
            FrequencyPanel(transmitters, rr)
            if (manual != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = { editing = true }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.manual_edit)) }
                    OutlinedButton(onClick = { scope.launch { vm.repository.deleteManual(norad) }; onBack() }, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.delete))
                    }
                }
            }
            if (tle != null) {
                Panel {
                    Text(stringResource(R.string.orbit), style = MaterialTheme.typography.titleMedium)
                    val c = cats[norad].orEmpty().sortedBy { SatRepository.TLE_GROUPS.indexOf(it) }.map { stringResource(categoryLabel(it)) }
                    if (c.isNotEmpty()) Text(c.joinToString(", "), color = TextDim, fontSize = 13.sp)
                    Text(
                        String.format(Locale.ROOT, "i %.2f° · e %.5f · %.2f min", tle.inclinationDeg, tle.eccentricity, tracker?.periodMinutes ?: 0.0),
                        fontSize = 13.sp,
                    )
                    Text("TLE: " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(tle.epochMillis)), color = TextDim, fontSize = 12.sp)
                }
            }
        }
    }
    if (editing && manual != null) {
        ManualSatDialog(manual, onDismiss = { editing = false }, onSave = { m ->
            editing = false
            scope.launch {
                if (m.toTle()?.catalogNumber != norad) vm.repository.deleteManual(norad)
                vm.repository.saveManual(m)
            }
        })
    }
}
