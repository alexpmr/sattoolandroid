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

// PT2VHF family identity, same tokens as the PT2VHF Repetidoras app (ui/Tema.kt there):
// near-black blue ground, blue-grey cards and the PT2VHF gold accent.
val Night = Color(0xFF0B131C)
val Bar = Color(0xFF111C28)
val Panel = Color(0xFF16222F)
val PanelHigh = Color(0xFF1E2C3B)
val Line = Color(0xFF26323C)
val Amber = Color(0xFFF5C400)
val Sky = Color(0xFF5EC8FF)
val Signal = Color(0xFF4BE08A)
val Alert = Color(0xFFFF6B6B)
val TextMain = Color(0xFFE8EDF1)
val TextDim = Color(0xFF9AA8B8)

private val scheme = darkColorScheme(
    primary = Amber,
    onPrimary = Color(0xFF1A1400),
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
    outline = Line,
    outlineVariant = Line,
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
