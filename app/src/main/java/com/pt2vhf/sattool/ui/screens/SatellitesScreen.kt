package com.pt2vhf.sattool.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.FloatingActionButton
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pt2vhf.sattool.R
import com.pt2vhf.sattool.core.Tracker
import com.pt2vhf.sattool.ui.MainViewModel
import com.pt2vhf.sattool.data.SatRepository
import com.pt2vhf.sattool.ui.components.CategoryChips
import com.pt2vhf.sattool.ui.components.Fmt
import com.pt2vhf.sattool.ui.components.categoryLabel
import com.pt2vhf.sattool.ui.components.ScreenHeader
import com.pt2vhf.sattool.ui.theme.Amber
import com.pt2vhf.sattool.ui.theme.Mono
import com.pt2vhf.sattool.ui.theme.Signal
import com.pt2vhf.sattool.ui.theme.TextDim

@Composable
fun SatellitesScreen(vm: MainViewModel, onOpen: (Int) -> Unit) {
    val tles by vm.repository.tles.collectAsStateWithLifecycle()
    val tx by vm.repository.transmitters.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val obs by vm.observer.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(com.pt2vhf.sattool.ui.FILTER_ALL) }
    val cats by vm.repository.categories.collectAsStateWithLifecycle()
    val amsat by vm.amsat.snapshot.collectAsStateWithLifecycle()
    var modeName by rememberSaveable { mutableStateOf<String?>(null) }
    val mode = modeName?.let { runCatching { com.pt2vhf.sattool.data.ModeClass.valueOf(it) }.getOrNull() }

    val trackers = remember(tles) { tles.associate { it.catalogNumber to Tracker(it) } }
    // refresh elevations every 5 s, not every tick
    val bucket = now / 5000
    val elevations = remember(bucket, trackers, obs) {
        trackers.mapValues { (_, t) -> runCatching { t.elevation(obs.observer, System.currentTimeMillis()) }.getOrDefault(-90.0) }
    }

    val q = query.trim()
    // A search looks through every satellite, whatever category is selected.
    val inCategory = remember(tles, filter, settings.favorites, cats, tx, mode, amsat) {
        vm.filterByMode(vm.filterTles(tles, filter, settings.favorites), mode)
    }
    val base = if (q.isNotEmpty()) vm.filterByMode(tles, mode) else inCategory
    val filtered = base.filter {
        q.isEmpty() || it.name.contains(q, ignoreCase = true) || it.catalogNumber.toString().startsWith(q)
    }.sortedWith(compareByDescending<com.pt2vhf.sattool.core.Tle> { it.catalogNumber in settings.favorites }.thenBy { it.name })

    var adding by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(stringResource(R.string.tab_sats), stringResource(R.string.sats_count, filtered.size))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            placeholder = { Text(stringResource(R.string.search_hint)) },
            singleLine = true,
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, stringResource(R.string.clear)) }
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        CategoryChips(filter, { filter = it; query = "" }, Modifier.padding(top = 8.dp))
        com.pt2vhf.sattool.ui.components.ModeChips(mode, { modeName = it?.name }, Modifier.padding(top = 4.dp))
        LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
            items(filtered, key = { it.catalogNumber }) { tle ->
                val fav = tle.catalogNumber in settings.favorites
                val el = elevations[tle.catalogNumber] ?: -90.0
                val nTx = tx[tle.catalogNumber]?.size ?: 0
                Row(
                    Modifier.fillMaxWidth().clickable { onOpen(tle.catalogNumber) }.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { vm.toggleFavorite(tle.catalogNumber) }) {
                        Icon(
                            if (fav) Icons.Filled.Star else Icons.Filled.StarBorder,
                            contentDescription = stringResource(R.string.favorite),
                            tint = if (fav) Amber else TextDim,
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(tle.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        val catText = cats[tle.catalogNumber].orEmpty()
                            .sortedBy { SatRepository.TLE_GROUPS.indexOf(it) }
                            .map { stringResource(categoryLabel(it)) }
                            .joinToString(", ")
                        Text(
                            "#${tle.catalogNumber}" + (if (nTx > 0) " · " + stringResource(R.string.tx_count, nTx) else "") +
                                (if (catText.isNotEmpty()) " · $catText" else ""),
                            color = TextDim, fontSize = 12.sp, maxLines = 1,
                        )
                        vm.amsatLastInUse(amsat, tle.catalogNumber, tle.name)?.let {
                            com.pt2vhf.sattool.ui.components.AmsatInUseChip(it, now)
                        }
                    }
                    if (el > 0) Text(Fmt.deg(el), fontFamily = Mono, color = Signal, modifier = Modifier.padding(end = 12.dp))
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            }
        }
    }
        FloatingActionButton(onClick = { adding = true }, modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
            Icon(Icons.Filled.Add, stringResource(R.string.manual_title))
        }
    }
    if (adding) {
        ManualSatDialog(null, onDismiss = { adding = false }, onSave = { m ->
            adding = false
            scope.launch { vm.repository.saveManual(m) }
        })
    }
}
