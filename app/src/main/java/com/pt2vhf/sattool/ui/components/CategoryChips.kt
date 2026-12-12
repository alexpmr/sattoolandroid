package com.pt2vhf.sattool.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pt2vhf.sattool.R
import com.pt2vhf.sattool.data.SatRepository
import com.pt2vhf.sattool.ui.FILTER_ALL
import com.pt2vhf.sattool.ui.FILTER_FAVORITES
import com.pt2vhf.sattool.ui.FILTER_SSTV

@StringRes
fun categoryLabel(group: String): Int = when (group) {
    "amateur" -> R.string.cat_amateur
    "stations" -> R.string.cat_stations
    "visual" -> R.string.cat_visual
    "weather" -> R.string.cat_weather
    "cubesat" -> R.string.cat_cubesat
    "science" -> R.string.cat_science
    "manual" -> R.string.cat_manual
    FILTER_FAVORITES -> R.string.favorites
    FILTER_SSTV -> R.string.cat_sstv
    else -> R.string.all_sats
}

/** Horizontally scrolling chips: Favorites, All, then each CelesTrak category. */
@Composable
fun CategoryChips(selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val options = listOf(FILTER_FAVORITES, FILTER_ALL, FILTER_SSTV) + SatRepository.TLE_GROUPS + SatRepository.MANUAL_GROUP
    Row(
        modifier.horizontalScroll(rememberScrollState()).padding(PaddingValues(horizontal = 16.dp)),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { opt ->
            val star: (@Composable () -> Unit)? =
                if (opt == FILTER_FAVORITES) ({ Icon(Icons.Filled.Star, null, Modifier.padding(0.dp)) }) else null
            FilterChip(
                selected = selected == opt,
                onClick = { onSelect(opt) },
                label = { Text(stringResource(categoryLabel(opt))) },
                leadingIcon = star,
            )
        }
    }
}
