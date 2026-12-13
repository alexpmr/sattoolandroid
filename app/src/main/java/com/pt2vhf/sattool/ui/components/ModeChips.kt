package com.pt2vhf.sattool.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SettingsInputAntenna
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pt2vhf.sattool.R
import com.pt2vhf.sattool.data.ModeClass

@StringRes
fun modeLabel(mode: ModeClass?): Int = when (mode) {
    null -> R.string.mode_any
    ModeClass.FM -> R.string.mode_fm
    ModeClass.LINEAR -> R.string.mode_linear
    ModeClass.CW -> R.string.mode_cw
    ModeClass.APRS -> R.string.mode_aprs
    ModeClass.DIGITAL -> R.string.mode_digital
    ModeClass.SSTV -> R.string.cat_sstv
}

/** Horizontally scrolling chips to filter by operating mode; null = any mode. */
@Composable
fun ModeChips(selected: ModeClass?, onSelect: (ModeClass?) -> Unit, modifier: Modifier = Modifier) {
    val options = listOf<ModeClass?>(null) + ModeClass.entries
    Row(
        modifier.horizontalScroll(rememberScrollState()).padding(PaddingValues(horizontal = 16.dp)),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { opt ->
            FilterChip(
                selected = selected == opt,
                onClick = { onSelect(opt) },
                label = { Text(stringResource(modeLabel(opt))) },
                leadingIcon = if (opt == null) ({ Icon(Icons.Filled.SettingsInputAntenna, null) }) else null,
            )
        }
    }
}
