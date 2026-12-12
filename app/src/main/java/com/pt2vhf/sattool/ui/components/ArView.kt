package com.pt2vhf.sattool.ui.components

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.pt2vhf.sattool.core.PassPoint
import com.pt2vhf.sattool.ui.theme.Amber
import com.pt2vhf.sattool.ui.theme.Signal
import com.pt2vhf.sattool.ui.theme.Sky
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.tan

/** Field of view of the back camera in portrait: (horizontal, vertical) in radians. */
fun backCameraFov(context: Context): Pair<Double, Double> {
    val fallback = Math.toRadians(50.0) to Math.toRadians(64.0)
    return runCatching {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.first {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        }
        val ch = cm.getCameraCharacteristics(id)
        val f = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)!!.first().toDouble()
        val size = ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)!!
        // The sensor's long side runs along the phone's long side in portrait.
        val h = 2 * atan(size.height / (2 * f))
        val v = 2 * atan(size.width / (2 * f))
        h to v
    }.getOrDefault(fallback)
}

@Composable
fun CameraPreview(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    DisposableEffect(owner) {
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        future.addListener({
            provider = runCatching { future.get() }.getOrNull()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
            runCatching {
                provider?.unbindAll()
                provider?.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview)
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose { provider?.unbindAll() }
    }
    AndroidView({ view }, modifier)
}

/**
 * Camera image with the sky drawn on top: horizon, cardinal points, the pass track and the satellite.
 * [rotation] maps device to world (East, North, Up) relative to magnetic north; [declinationDeg] converts to true.
 */
@Composable
fun ArSkyView(
    rotation: FloatArray,
    declinationDeg: Float,
    satAzEl: Pair<Double, Double>?,
    satLabel: String,
    track: List<PassPoint>,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val fov = remember { backCameraFov(context) }
    Box(modifier) {
        CameraPreview(Modifier.fillMaxSize())
        Canvas(Modifier.fillMaxSize()) {
            if (rotation.size < 9) return@Canvas
            val w = size.width
            val h = size.height
            val (hf, vf) = fov
            // FILL_CENTER: the axis that fills the view decides the scale
            val imgAspect = tan(vf / 2) / tan(hf / 2)
            val fPx = if (h / w > imgAspect) (h / 2) / tan(vf / 2) else (w / 2) / tan(hf / 2)
            val cx = w / 2
            val cy = h / 2

            fun project(azTrue: Double, el: Double): Offset? {
                val az = Math.toRadians(azTrue - declinationDeg)
                val e = Math.toRadians(el)
                val E = cos(e) * sin(az); val N = cos(e) * cos(az); val U = sin(e)
                val r = rotation
                val dx = r[0] * E + r[3] * N + r[6] * U
                val dy = r[1] * E + r[4] * N + r[7] * U
                val dz = r[2] * E + r[5] * N + r[8] * U
                val fwd = -dz
                if (fwd <= 0.05) return null
                return Offset((cx + fPx * dx / fwd).toFloat(), (cy - fPx * dy / fwd).toFloat())
            }

            // horizon
            var prev: Offset? = null
            for (az in 0..360 step 3) {
                val p = project(az.toDouble(), 0.0)
                if (p != null && prev != null && hypot(p.x - prev.x, p.y - prev.y) < w) {
                    drawLine(Sky.copy(alpha = 0.8f), prev, p, strokeWidth = 3f)
                }
                prev = p
            }
            // cardinal and intercardinal labels
            val names = listOf("N" to 0, "NE" to 45, "E" to 90, "SE" to 135, "S" to 180, "SW" to 225, "W" to 270, "NW" to 315)
            for ((n, az) in names) project(az.toDouble(), 0.0)?.let { label(it, n, if (n == "N") Amber else Color.White, 40f) }
            // elevation ticks every 30 degrees straight up from the screen centre direction are implicit in the track
            if (track.size > 1) {
                val path = Path()
                var started = false
                for (pt in track) {
                    val p = project(pt.azimuthDeg, pt.elevationDeg)
                    if (p == null) { started = false; continue }
                    if (!started) { path.moveTo(p.x, p.y); started = true } else path.lineTo(p.x, p.y)
                }
                drawPath(path, Sky, style = Stroke(5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f))))
            }
            // crosshair (camera axis)
            drawCircle(Color.White.copy(alpha = 0.7f), 26f, Offset(cx, cy), style = Stroke(2.5f))
            drawLine(Color.White.copy(alpha = 0.7f), Offset(cx - 40, cy), Offset(cx + 40, cy), 2f)
            drawLine(Color.White.copy(alpha = 0.7f), Offset(cx, cy - 40), Offset(cx, cy + 40), 2f)

            satAzEl?.let { (az, el) ->
                val p = project(az, el)
                val col = if (el > 0) Signal else Amber
                if (p != null && p.x in 0f..w && p.y in 0f..h) {
                    drawCircle(col.copy(alpha = 0.3f), 44f, p)
                    drawCircle(col, 18f, p)
                    label(Offset(p.x, p.y - 56f), satLabel, col, 42f)
                } else {
                    // off-screen: arrow at the edge pointing toward the satellite
                    val dir = p?.let { atan2(it.y - cy, it.x - cx) } ?: offscreenDirection(az, el, rotation, declinationDeg)
                    val r = minOf(w, h) / 2 - 60
                    val tip = Offset(cx + r * cos(dir), cy + r * sin(dir))
                    val back = Offset(cx + (r - 70) * cos(dir), cy + (r - 70) * sin(dir))
                    drawLine(col, back, tip, 10f)
                    val a1 = dir + 2.6f; val a2 = dir - 2.6f
                    drawLine(col, tip, Offset(tip.x + 36 * cos(a1), tip.y + 36 * sin(a1)), 10f)
                    drawLine(col, tip, Offset(tip.x + 36 * cos(a2), tip.y + 36 * sin(a2)), 10f)
                    label(Offset(back.x - 60 * cos(dir), back.y - 60 * sin(dir)), satLabel, col, 36f)
                }
            }
        }
    }
}

/** Screen direction (radians) toward a point behind the camera. */
private fun offscreenDirection(azTrue: Double, el: Double, r: FloatArray, decl: Float): Float {
    val az = Math.toRadians(azTrue - decl)
    val e = Math.toRadians(el)
    val E = cos(e) * sin(az); val N = cos(e) * cos(az); val U = sin(e)
    val dx = r[0] * E + r[3] * N + r[6] * U
    val dy = r[1] * E + r[4] * N + r[7] * U
    return atan2(-dy, dx).toFloat()
}

private fun DrawScope.label(at: Offset, text: String, tint: Color, sizePx: Float) {
    val paint = android.graphics.Paint().apply {
        color = tint.toArgb(); textSize = sizePx; isAntiAlias = true; isFakeBoldText = true
        textAlign = android.graphics.Paint.Align.CENTER
        setShadowLayer(6f, 0f, 0f, android.graphics.Color.BLACK)
    }
    drawContext.canvas.nativeCanvas.drawText(text, at.x, at.y, paint)
}
