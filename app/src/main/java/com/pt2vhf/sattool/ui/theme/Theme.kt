package com.pt2vhf.sattool.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Night = Color(0xFF0B1220)
val Panel = Color(0xFF131C2E)
val PanelHigh = Color(0xFF1B2740)
val Amber = Color(0xFFFFB547)
val Sky = Color(0xFF5EC8FF)
val Signal = Color(0xFF4BE08A)
val Alert = Color(0xFFFF6B6B)
val TextMain = Color(0xFFE8EEF8)
val TextDim = Color(0xFF8C9AB3)

private val scheme = darkColorScheme(
    primary = Amber,
    onPrimary = Night,
    secondary = Sky,
    onSecondary = Night,
    tertiary = Signal,
    background = Night,
    onBackground = TextMain,
    surface = Panel,
    onSurface = TextMain,
    surfaceVariant = PanelHigh,
    onSurfaceVariant = TextDim,
    surfaceContainer = Panel,
    surfaceContainerHigh = PanelHigh,
    surfaceContainerHighest = PanelHigh,
    surfaceContainerLow = Panel,
    error = Alert,
    outline = Color(0xFF2C3A57),
)

/** Monospace for frequencies, angles and times: digits must not jump while they tick. */
val Mono = FontFamily.Monospace

private val typography = Typography().let { t ->
    t.copy(
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelSmall = t.labelSmall.copy(letterSpacing = 0.8.sp),
    )
}

val Readout = TextStyle(fontFamily = Mono, fontWeight = FontWeight.Medium, fontSize = 22.sp)

@Composable
fun SatToolTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = typography, content = content)
}
