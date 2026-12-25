package com.pt2vhf.sattool.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import com.pt2vhf.sattool.core.PassPoint
import com.pt2vhf.sattool.ui.theme.Amber
import com.pt2vhf.sattool.ui.theme.Alert
import com.pt2vhf.sattool.ui.theme.Line
import com.pt2vhf.sattool.ui.theme.Signal
import com.pt2vhf.sattool.ui.theme.Sky
import com.pt2vhf.sattool.ui.theme.TextDim
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Converts az/el to a point on a polar sky plot (north up, east right, zenith in the centre). */
fun polarPoint(center: Offset, radius: Float, azDeg: Double, elDeg: Double, rotationDeg: Double = 0.0): Offset {
    val r = radius * ((90.0 - elDeg.coerceIn(0.0, 90.0)) / 90.0).toFloat()
    val a = Math.toRadians(azDeg - rotationDeg)
    return Offset(center.x + r * sin(a).toFloat(), center.y - r * cos(a).toFloat())
}

fun DrawScope.drawSkyGrid(center: Offset, radius: Float, rotationDeg: Double = 0.0) {
    val grid = Line
    for (el in listOf(0, 30, 60)) {
        drawCircle(grid, radius * (90 - el) / 90f, center, style = Stroke(width = if (el == 0) 3f else 1.5f))
    }
    for (az in 0 until 360 step 45) {
        drawLine(grid, center, polarPoint(center, radius, az.toDouble(), 0.0, rotationDeg), strokeWidth = 1f)
    }
    val paint = android.graphics.Paint().apply {
        color = TextDim.toArgb(); textSize = radius * 0.09f; isAntiAlias = true
        textAlign = android.graphics.Paint.Align.CENTER
    }
    val labels = listOf("N" to 0.0, "E" to 90.0, "S" to 180.0, "W" to 270.0)
    for ((t, az) in labels) {
        val p = polarPoint(center, radius * 1.09f, az, 0.0, rotationDeg)
        if (t == "N") paint.color = Amber.toArgb() else paint.color = TextDim.toArgb()
        drawContext.canvas.nativeCanvas.drawText(t, p.x, p.y + paint.textSize / 3, paint)
    }
}

/**
 * Sky plot with a pass track and the satellite's current position.
 */
@Composable
fun PolarPlot(
    track: List<PassPoint>,
    current: Pair<Double, Double>?,
    modifier: Modifier = Modifier,
    pointer: Pair<Double, Double>? = null,
) {
    Canvas(modifier.aspectRatio(1f)) {
        val radius = min(size.width, size.height) / 2f * 0.86f
        val c = Offset(size.width / 2f, size.height / 2f)
        drawSkyGrid(c, radius)
        if (track.size > 1) {
            val path = Path()
            track.forEachIndexed { i, p ->
                val o = polarPoint(c, radius, p.azimuthDeg, p.elevationDeg)
                if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
            }
            drawPath(path, Sky, style = Stroke(width = 4f))
            drawCircle(Signal, 7f, polarPoint(c, radius, track.first().azimuthDeg, 0.0))
            drawCircle(Alert, 7f, polarPoint(c, radius, track.last().azimuthDeg, 0.0))
        }
        pointer?.let { (az, el) ->
            val p = polarPoint(c, radius, az, el.coerceAtLeast(0.0))
            drawCircle(Color.White, 14f, p, style = Stroke(width = 2.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))))
        }
        current?.let { (az, el) ->
            if (el >= 0) {
                val p = polarPoint(c, radius, az, el)
                drawCircle(Amber.copy(alpha = 0.3f), 22f, p)
                drawCircle(Amber, 10f, p)
            }
        }
    }
}
