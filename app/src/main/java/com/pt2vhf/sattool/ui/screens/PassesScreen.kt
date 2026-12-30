package com.pt2vhf.sattool.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pt2vhf.sattool.R
import com.pt2vhf.sattool.core.AmsatBadge
import com.pt2vhf.sattool.core.Pass
import com.pt2vhf.sattool.core.elevationAt
import com.pt2vhf.sattool.ui.components.AmsatBadgeChip
import com.pt2vhf.sattool.ui.MainViewModel
import com.pt2vhf.sattool.ui.components.CategoryChips
import com.pt2vhf.sattool.ui.components.Chip
import com.pt2vhf.sattool.ui.components.Fmt
import com.pt2vhf.sattool.ui.components.Panel
import com.pt2vhf.sattool.ui.components.ScreenHeader
import com.pt2vhf.sattool.ui.theme.Amber
import com.pt2vhf.sattool.ui.theme.Mono
import com.pt2vhf.sattool.ui.theme.Signal
import com.pt2vhf.sattool.ui.theme.Sky
import com.pt2vhf.sattool.ui.theme.TextDim

@Composable
fun PassesScreen(vm: MainViewModel, onOpen: (Int) -> Unit, onSearch: () -> Unit) {
    val passes by vm.passes.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val filter by vm.passFilter.collectAsStateWithLifecycle()
    val mode by vm.passMode.collectAsStateWithLifecycle()
    val refreshing by vm.repository.refreshing.collectAsStateWithLifecycle()
    val tles by vm.repository.tles.collectAsStateWithLifecycle()
    val obs by vm.observer.collectAsStateWithLifecycle()
    val amsat by vm.amsat.snapshot.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val badge: (Pass) -> AmsatBadge? = { p -> vm.amsatBadge(amsat, p.catalogNumber, p.satName, settings) }
    val inUse: (Pass) -> Long? = { p -> vm.amsatLastInUse(amsat, p.catalogNumber, p.satName) }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            title = stringResource(R.string.app_name),
            subtitle = (if (obs.fromGps) "GPS · " else "") + Fmt.latLon(obs.observer.latDeg, obs.observer.lonDeg),
        ) {
            if (refreshing) CircularProgressIndicator(Modifier.size(22.dp).padding(end = 4.dp), strokeWidth = 2.dp)
            IconButton(onClick = onSearch) {
                Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.search_sats))
            }
            IconButton(onClick = { vm.refresh() }, enabled = !refreshing) {
                Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.update_data))
            }
        }
        CategoryChips(filter, { vm.setPassFilter(it) })
        com.pt2vhf.sattool.ui.components.ModeChips(mode, { vm.setPassMode(it) }, Modifier.padding(top = 4.dp))
        val list = passes
        when {
            tles.isEmpty() && !refreshing -> EmptyState(stringResource(R.string.no_data_hint))
            list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            list.isEmpty() -> EmptyState(stringResource(R.string.no_passes))
            else -> LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val next = list.first()
                item(key = "hero") { NextPassHero(next, now, badge(next), inUse(next)) { onOpen(next.catalogNumber) } }
                items(list.drop(1), key = { "${it.catalogNumber}-${it.aosMillis}" }) { p ->
                    PassRow(p, now, badge(p), inUse(p)) { onOpen(p.catalogNumber) }
                }
            }
        }
    }
}

@Composable
private fun EmptyState(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = TextDim, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun NextPassHero(p: Pass, now: Long, badge: AmsatBadge?, inUse: Long?, onClick: () -> Unit) {
    val inProgress = now in p.aosMillis..p.losMillis
    Panel(Modifier.clickable(onClick = onClick)) {
        Text(
            stringResource(if (inProgress) R.string.pass_in_progress else R.string.next_pass).uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = if (inProgress) Signal else Amber,
        )
        Text(p.satName, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Text(
            if (inProgress) "LOS −" + Fmt.countdown(p.losMillis - now) else "AOS −" + Fmt.countdown(p.aosMillis - now),
            fontFamily = Mono,
            fontSize = 40.sp,
            color = if (inProgress) Signal else Amber,
        )
        // During the pass: the elevation right now, as big as the countdown would deserve
        p.elevationAt(now)?.let { el ->
            Text(
                stringResource(R.string.elevation_now) + " " + Fmt.roundDeg(el) + "  " +
                    if (now < p.tcaMillis) "↑ " + stringResource(R.string.pass_rising) else "↓ " + stringResource(R.string.pass_falling),
                fontFamily = Mono, fontSize = 22.sp, color = Signal,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("${Fmt.shortTime(p.aosMillis)} → ${Fmt.shortTime(p.losMillis)}", fontFamily = Mono)
            Text("${stringResource(R.string.max_el)} ${Fmt.roundDeg(p.maxElevationDeg)}", fontFamily = Mono, color = Sky)
            Stars(p.stars)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${Fmt.compass(p.aosAzimuthDeg)} → ${Fmt.compass(p.maxElevationAzimuthDeg)} → ${Fmt.compass(p.losAzimuthDeg)}", color = TextDim)
            if (p.visible) Chip(stringResource(R.string.visible), Signal)
        }
        AmsatChips(badge, inUse, now)
    }
}

@Composable
private fun PassRow(p: Pass, now: Long, badge: AmsatBadge?, inUse: Long?, onClick: () -> Unit) {
    val inProgress = now in p.aosMillis..p.losMillis
    Panel(Modifier.clickable(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(p.satName, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    if (p.visible) Icon(Icons.Filled.Visibility, contentDescription = stringResource(R.string.visible), tint = Signal, modifier = Modifier.size(16.dp))
                }
                val day = Fmt.dayLabel(p.aosMillis)
                Text(
                    (if (day.isNotEmpty()) "$day  " else "") + "${Fmt.shortTime(p.aosMillis)}–${Fmt.shortTime(p.losMillis)} · ${Fmt.duration(p.durationMillis)}",
                    color = TextDim, fontFamily = Mono, fontSize = 13.sp,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${Fmt.compass(p.aosAzimuthDeg)} → ${Fmt.compass(p.losAzimuthDeg)}", color = TextDim, fontSize = 13.sp)
                    Stars(p.stars)
                }
                AmsatChips(badge, inUse, now)
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                val elNow = if (inProgress) p.elevationAt(now) else null
                if (elNow != null) {
                    // In progress: elevation now (not the maximum) and the time to LOS
                    Text("EL " + Fmt.roundDeg(elNow) + if (now < p.tcaMillis) "↑" else "↓", fontFamily = Mono, fontSize = 24.sp, color = Signal)
                    Text("LOS −" + Fmt.countdown(p.losMillis - now), fontFamily = Mono, fontSize = 12.sp, color = Signal)
                } else {
                    Text(Fmt.roundDeg(p.maxElevationDeg), fontFamily = Mono, fontSize = 24.sp, color = elColor(p.maxElevationDeg))
                    Text(
                        if (inProgress) stringResource(R.string.now_short) else "−" + Fmt.countdown(p.aosMillis - now),
                        fontFamily = Mono, fontSize = 12.sp, color = if (inProgress) Signal else TextDim,
                    )
                }
            }
        }
    }
}

fun elColor(el: Double) = when {
    el >= 45 -> Signal
    el >= 20 -> Sky
    else -> TextDim
}

/** 1–5 star pass quality. */
@Composable
fun Stars(n: Int) {
    Text(
        "★".repeat(n) + "☆".repeat(5 - n),
        color = Amber,
        fontSize = 14.sp,
        modifier = Modifier.semantics { contentDescription = "$n/5" },
    )
}

@Composable
private fun AmsatChips(badge: AmsatBadge?, inUse: Long?, now: Long) {
    if (badge == null && inUse == null) return
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        badge?.let { AmsatBadgeChip(it, now) }
        inUse?.let { com.pt2vhf.sattool.ui.components.AmsatInUseChip(it, now) }
    }
}
