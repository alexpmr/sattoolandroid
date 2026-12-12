package com.pt2vhf.sattool.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pt2vhf.sattool.R
import com.pt2vhf.sattool.core.Doppler
import com.pt2vhf.sattool.data.Transmitter
import com.pt2vhf.sattool.data.selectFor
import com.pt2vhf.sattool.ui.components.Chip
import com.pt2vhf.sattool.ui.components.Panel
import com.pt2vhf.sattool.ui.theme.Amber
import com.pt2vhf.sattool.ui.theme.Mono
import com.pt2vhf.sattool.ui.theme.Signal
import com.pt2vhf.sattool.ui.theme.Sky
import com.pt2vhf.sattool.ui.theme.TextDim

/**
 * The operating mode chosen for this satellite, with live Doppler-corrected RX and TX.
 * Tap to pick another transmitter; the choice is remembered per satellite.
 */
@Composable
fun ModeSelector(
    transmitters: List<Transmitter>,
    selectedUuid: String?,
    rangeRateKmS: Double,
    onSelect: ((Transmitter) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val sorted = remember(transmitters) { transmitters.sortedByDescending { it.amateurScore } }
    val current = sorted.selectFor(selectedUuid) ?: return
    var open by remember { mutableStateOf(false) }
    Panel(modifier) {
        Box {
            val rowMod = if (onSelect != null) Modifier.fillMaxWidth().clickable { open = true } else Modifier.fillMaxWidth()
            Row(rowMod, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.operating_mode).uppercase(), style = MaterialTheme.typography.labelSmall, color = TextDim)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(current.description, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false))
                        current.mode?.let { Chip(it, Sky) }
                        if (current.invert) Chip("INV", Amber)
                    }
                }
                if (onSelect != null) Icon(Icons.Filled.ArrowDropDown, stringResource(R.string.choose_mode))
            }
            DropdownMenu(open, onDismissRequest = { open = false }) {
                sorted.forEach { t ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(t.description, maxLines = 2)
                                Text(
                                    listOfNotNull(t.mode, t.downlinkLow?.let { "↓" + Doppler.formatMHz(it) }, t.uplinkLow?.let { "↑" + Doppler.formatMHz(it) })
                                        .joinToString("  "),
                                    fontFamily = Mono, fontSize = 11.sp, color = TextDim,
                                )
                            }
                        },
                        leadingIcon = { if (t.uuid == current.uuid) Icon(Icons.Filled.Check, null, tint = Signal) },
                        onClick = { onSelect?.invoke(t); open = false },
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            current.downlinkLow?.let { dl ->
                Column(Modifier.weight(1f)) {
                    Text("RX ↓", style = MaterialTheme.typography.labelSmall, color = TextDim)
                    Text(Doppler.formatMHz(Doppler.downlinkHz(dl, rangeRateKmS)), fontFamily = Mono, fontSize = 20.sp, color = Signal)
                }
            }
            current.uplinkLow?.let { ul ->
                Column(Modifier.weight(1f)) {
                    Text("TX ↑", style = MaterialTheme.typography.labelSmall, color = TextDim)
                    Text(Doppler.formatMHz(Doppler.uplinkHz(ul, rangeRateKmS)), fontFamily = Mono, fontSize = 20.sp, color = Amber)
                }
            }
        }
    }
}
