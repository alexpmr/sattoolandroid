package com.pt2vhf.sattool.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pt2vhf.sattool.R
import com.pt2vhf.sattool.core.AmsatBadge
import com.pt2vhf.sattool.core.AmsatState
import com.pt2vhf.sattool.ui.theme.Alert
import com.pt2vhf.sattool.ui.theme.Amber
import com.pt2vhf.sattool.ui.theme.Signal
import com.pt2vhf.sattool.ui.theme.Sky
import com.pt2vhf.sattool.ui.theme.TextDim

fun amsatColor(state: AmsatState?): Color = when (state) {
    AmsatState.HEARD -> Signal
    AmsatState.TELEMETRY_ONLY -> Amber
    AmsatState.NOT_HEARD -> Alert
    AmsatState.CREW_ACTIVE -> Sky
    null -> TextDim
}

@Composable
fun amsatLabel(state: AmsatState?): String = stringResource(
    when (state) {
        AmsatState.HEARD -> R.string.amsat_heard
        AmsatState.TELEMETRY_ONLY -> R.string.amsat_telemetry
        AmsatState.NOT_HEARD -> R.string.amsat_not_heard
        AmsatState.CREW_ACTIVE -> R.string.amsat_crew
        null -> R.string.amsat_no_reports
    },
)

/** AMSAT status of a satellite: coloured dot, status and age of the last report ("Heard · 2 h ago"). */
@Composable
fun AmsatBadgeChip(badge: AmsatBadge, now: Long, showMode: Boolean = false) {
    val color = amsatColor(badge.state)
    val label = amsatLabel(badge.state)
    val age = badge.lastMillis?.let { stringResource(R.string.amsat_ago, Fmt.ago(now - it)) }
    val mode = if (showMode && badge.entry.mode.isNotEmpty()) " [${badge.entry.mode}]" else ""
    val text = "AMSAT$mode: $label" + (age?.let { " · $it" } ?: "")
    Row(
        Modifier
            .background(color.copy(alpha = 0.15f), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .semantics { contentDescription = text },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.size(7.dp).background(color, CircleShape))
        Text(text, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
    }
}

/** "In use · 3 d ago": AMSAT confirmed the satellite heard (or ISS crew active) in the last 30 days. */
@Composable
fun AmsatInUseChip(lastInUse: Long, now: Long) {
    val text = stringResource(R.string.amsat_in_use, Fmt.ago(now - lastInUse))
    Row(
        Modifier
            .background(Signal.copy(alpha = 0.12f), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .semantics { contentDescription = text },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(Icons.Filled.CheckCircle, null, tint = Signal, modifier = Modifier.size(12.dp))
        Text(text, style = MaterialTheme.typography.labelSmall, color = Signal, maxLines = 1)
    }
}
