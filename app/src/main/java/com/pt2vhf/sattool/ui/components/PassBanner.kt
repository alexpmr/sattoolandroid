package com.pt2vhf.sattool.ui.components

import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pt2vhf.sattool.R
import com.pt2vhf.sattool.core.Pass
import com.pt2vhf.sattool.core.PassPhase
import com.pt2vhf.sattool.core.statusAt
import com.pt2vhf.sattool.ui.theme.Alert
import com.pt2vhf.sattool.ui.theme.Amber
import com.pt2vhf.sattool.ui.theme.Mono
import com.pt2vhf.sattool.ui.theme.PanelHigh
import com.pt2vhf.sattool.ui.theme.Signal
import com.pt2vhf.sattool.ui.theme.TextDim

/**
 * The current elevation and the time left, big, at the top of the live screens (Alex, 29/12/2026: "informar
 * com clareza qual a elevação corrente e quanto tempo restante da passagem"). Before AOS it counts down to
 * it and beeps once a second in the last 10 s, like the AOS warning of the Windows app.
 */
@Composable
fun PassBanner(pass: Pass?, elevationDeg: Double?, now: Long, beep: Boolean = true) {
    if (pass == null || elevationDeg == null) return
    val st = pass.statusAt(now, elevationDeg)
    if (st.phase == PassPhase.AFTER) return
    if (beep) AosBeeps(st.aosImminent, (st.remainingMillis + 999) / 1000, st.phase == PassPhase.DURING && now - pass.aosMillis < 1_500)
    val during = st.phase == PassPhase.DURING
    val leftColor = when {
        !during -> Amber
        st.remainingMillis < 60_000 -> Alert
        st.remainingMillis < 180_000 -> Amber
        else -> Signal
    }
    Column(
        Modifier.fillMaxWidth().background(PanelHigh, RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.elevation_now).uppercase(), style = MaterialTheme.typography.labelSmall, color = TextDim)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        Fmt.roundDeg(st.elevationDeg), fontFamily = Mono, fontSize = 44.sp, fontWeight = FontWeight.Bold,
                        color = if (during) Signal else TextDim,
                    )
                    if (during) Text(
                        "  " + if (st.rising) "↑ " + stringResource(R.string.pass_rising) else "↓ " + stringResource(R.string.pass_falling),
                        color = TextDim, fontSize = 14.sp, modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    stringResource(if (during) R.string.time_left_los else R.string.time_to_aos).uppercase(),
                    style = MaterialTheme.typography.labelSmall, color = TextDim,
                )
                Text(Fmt.countdown(st.remainingMillis), fontFamily = Mono, fontSize = 36.sp, fontWeight = FontWeight.Bold, color = leftColor)
            }
        }
        if (during) {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(progress = { st.progress }, modifier = Modifier.fillMaxWidth(), color = leftColor, trackColor = TextDim.copy(alpha = 0.25f))
            Text(stringResource(R.string.max_elevation_of_pass, Fmt.roundDeg(st.maxElevationDeg)), color = TextDim, fontSize = 12.sp)
        }
    }
}

/** One short beep a second in the last 10 s before AOS, a long one at AOS. */
@Composable
private fun AosBeeps(imminent: Boolean, secondsLeft: Long, atAos: Boolean) {
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 60) }.getOrNull() }
    DisposableEffect(tone) { onDispose { tone?.release() } }
    LaunchedEffect(imminent, secondsLeft) {
        if (imminent) tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
    }
    LaunchedEffect(atAos) {
        if (atAos) tone?.startTone(ToneGenerator.TONE_PROP_ACK, 400)
    }
}
