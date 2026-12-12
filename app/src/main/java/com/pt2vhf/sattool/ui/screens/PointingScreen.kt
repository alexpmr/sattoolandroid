package com.pt2vhf.sattool.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material3.Icon
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.core.content.ContextCompat
import com.pt2vhf.sattool.ui.components.ArSkyView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pt2vhf.sattool.R
import com.pt2vhf.sattool.core.Pass
import com.pt2vhf.sattool.core.PassPredictor
import com.pt2vhf.sattool.core.Tracker
import com.pt2vhf.sattool.data.AimAxis
import com.pt2vhf.sattool.sensors.magneticDeclination
import com.pt2vhf.sattool.sensors.rememberDeviceAttitude
import com.pt2vhf.sattool.ui.MainViewModel
import com.pt2vhf.sattool.ui.components.Fmt
import com.pt2vhf.sattool.ui.components.Panel
import com.pt2vhf.sattool.ui.components.PolarPlot
import com.pt2vhf.sattool.ui.components.Readout
import com.pt2vhf.sattool.ui.components.ScreenHeader
import com.pt2vhf.sattool.ui.theme.Alert
import com.pt2vhf.sattool.ui.theme.Amber
import com.pt2vhf.sattool.ui.theme.Mono
import com.pt2vhf.sattool.ui.theme.Signal
import com.pt2vhf.sattool.ui.theme.Sky
import com.pt2vhf.sattool.ui.theme.TextDim
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

private const val ON_TARGET_DEG = 5.0

/** Signed shortest azimuth difference target - current, in (-180, 180]. */
private fun azDelta(target: Double, current: Double): Double {
    var d = (target - current) % 360.0
    if (d > 180) d -= 360
    if (d <= -180) d += 360
    return d
}

@Composable
fun PointingScreen(vm: MainViewModel, norad: Int, onBack: () -> Unit) {
    val tles by vm.repository.tles.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val obs by vm.observer.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val tle = remember(tles, norad) { tles.firstOrNull { it.catalogNumber == norad } } ?: run {
        ScreenHeader("#$norad", onBack = onBack); return
    }
    KeepScreenOn()
    val context = LocalContext.current
    val txMap by vm.repository.transmitters.collectAsStateWithLifecycle()
    val transmitters = txMap[norad].orEmpty()
        .sortedWith(compareByDescending<com.pt2vhf.sattool.data.Transmitter> { it.uplinkLow != null }.thenBy { it.downlinkLow ?: Long.MAX_VALUE })
    var arOn by rememberSaveable { mutableStateOf(false) }
    val camLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) { arOn = true; vm.updateSettings { it.copy(aimAxis = AimAxis.CAMERA_BACK) } }
    }
    if (arOn) LockPortrait()
    val tracker = remember(tle) { Tracker(tle) }
    val declination = remember(obs) { magneticDeclination(obs.observer.latDeg, obs.observer.lonDeg, obs.observer.altM) }
    val attitude by rememberDeviceAttitude(declination)
    val pos = remember(now, tracker, obs) { runCatching { tracker.position(obs.observer, now) }.getOrNull() }
    val pass: Pass? by produceState<Pass?>(null, tle, obs, now / 60_000) {
        value = withContext(Dispatchers.Default) {
            runCatching { PassPredictor(Tracker(tle), obs.observer).nextPasses(System.currentTimeMillis(), 48.0, 0.0, 1).firstOrNull() }.getOrNull()
        }
    }

    // Target: the satellite if above the horizon, otherwise its AOS point.
    val waiting = pos == null || pos.elevationDeg < 0
    val targetAz = if (!waiting) pos!!.azimuthDeg else pass?.aosAzimuthDeg ?: pos?.azimuthDeg ?: 0.0
    val targetEl = if (!waiting) pos!!.elevationDeg else 0.0

    val att = attitude
    val axis = settings.aimAxis
    val curAz = att?.let { if (axis == AimAxis.CAMERA_BACK) it.cameraAzDeg else it.topAzDeg }
    val curEl = att?.let { if (axis == AimAxis.CAMERA_BACK) it.cameraElDeg else it.topElDeg }
    val dAz = curAz?.let { azDelta(targetAz, it) } ?: 0.0
    val dEl = curEl?.let { targetEl - it } ?: 0.0
    val onTarget = curAz != null && hypot(dAz * Math.cos(Math.toRadians(targetEl)), dEl) < ON_TARGET_DEG

    val haptics = LocalHapticFeedback.current
    var wasOnTarget by remember { mutableStateOf(false) }
    LaunchedEffect(onTarget) {
        if (onTarget && !wasOnTarget) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        wasOnTarget = onTarget
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(stringResource(R.string.point_antenna), tle.name, onBack = onBack)
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(arOn, onClick = {
                    if (arOn) arOn = false
                    else if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                        arOn = true
                        vm.updateSettings { it.copy(aimAxis = AimAxis.CAMERA_BACK) }
                    } else camLauncher.launch(Manifest.permission.CAMERA)
                }, label = { Text(stringResource(R.string.ar_camera)) }, leadingIcon = { Icon(Icons.Filled.CameraAlt, null) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(axis == AimAxis.CAMERA_BACK, onClick = { vm.updateSettings { it.copy(aimAxis = AimAxis.CAMERA_BACK) } },
                    label = { Text(stringResource(R.string.axis_camera)) })
                FilterChip(axis == AimAxis.PHONE_TOP, onClick = { vm.updateSettings { it.copy(aimAxis = AimAxis.PHONE_TOP) } },
                    label = { Text(stringResource(R.string.axis_top)) })
            }
            if (att != null && !att.available) {
                Text(stringResource(R.string.no_sensor), color = Alert)
            } else if (att != null && att.accuracy < 2) {
                Text(stringResource(R.string.calibrate_compass), color = Amber)
            }
            if (waiting) {
                Text(
                    stringResource(R.string.waiting_aos) + (pass?.let { " · AOS −" + Fmt.countdown(it.aosMillis - now) } ?: ""),
                    color = Amber,
                )
            }
            if (arOn && att != null && att.available) {
                ArSkyView(
                    rotation = att.rotation,
                    declinationDeg = declination,
                    satAzEl = pos?.let { it.azimuthDeg to it.elevationDeg },
                    satLabel = tle.name,
                    track = pass?.track.orEmpty(),
                    modifier = Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(RoundedCornerShape(16.dp)),
                )
                pos?.let { p ->
                    Text(
                        "Az ${Fmt.deg(p.azimuthDeg)}  El ${Fmt.deg(p.elevationDeg)}",
                        fontFamily = Mono, color = if (p.elevationDeg > 0) Signal else Amber,
                    )
                }
            }
            if (transmitters.isNotEmpty()) {
                ModeSelector(transmitters, settings.selectedTx[norad], pos?.rangeRateKmS ?: 0.0, onSelect = { t ->
                    vm.updateSettings { it.copy(selectedTx = it.selectedTx + (norad to t.uuid)) }
                })
            }
            Panel {
                Steering(dAz, dEl, onTarget, enabled = curAz != null)
                val hint = when {
                    curAz == null -> ""
                    onTarget -> stringResource(R.string.on_target)
                    else -> buildString {
                        if (abs(dAz) >= 2) append(stringResource(if (dAz > 0) R.string.turn_right else R.string.turn_left, abs(dAz).roundToInt()))
                        if (abs(dEl) >= 2) {
                            if (isNotEmpty()) append(" · ")
                            append(stringResource(if (dEl > 0) R.string.tilt_up else R.string.tilt_down, abs(dEl).roundToInt()))
                        }
                    }
                }
                Text(hint, style = MaterialTheme.typography.titleMedium, color = if (onTarget) Signal else Amber,
                    modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
            Panel {
                Row(Modifier.fillMaxWidth()) {
                    Readout(stringResource(R.string.target) + " Az", Fmt.deg(targetAz), Modifier.weight(1f), valueColor = Amber)
                    Readout(stringResource(R.string.target) + " El", Fmt.deg(targetEl), Modifier.weight(1f), valueColor = Amber)
                }
                Row(Modifier.fillMaxWidth()) {
                    Readout(stringResource(R.string.antenna) + " Az", curAz?.let { Fmt.deg(it) } ?: "—", Modifier.weight(1f), valueColor = Sky)
                    Readout(stringResource(R.string.antenna) + " El", curEl?.let { Fmt.deg(it) } ?: "—", Modifier.weight(1f), valueColor = Sky)
                }
                Text(stringResource(R.string.declination_note, String.format(java.util.Locale.ROOT, "%.1f", declination)), color = TextDim, fontSize = 11.sp)
            }
            Panel {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    PolarPlot(
                        pass?.track.orEmpty(),
                        pos?.let { it.azimuthDeg to it.elevationDeg },
                        Modifier.fillMaxWidth(0.8f),
                        pointer = if (curAz != null && curEl != null) curAz to curEl else null,
                    )
                }
                Text(stringResource(R.string.pointer_legend), color = TextDim, fontSize = 11.sp)
            }
        }
    }
}

/** Bullseye: the dot shows where the satellite is relative to where the antenna points. */
@Composable
private fun Steering(dAz: Double, dEl: Double, onTarget: Boolean, enabled: Boolean) {
    Canvas(Modifier.fillMaxWidth().aspectRatio(1.4f)) {
        val c = Offset(size.width / 2, size.height / 2)
        val r = min(size.width, size.height) / 2 * 0.92f
        val ring = Color(0xFF2C3A57)
        // scale: edge = 45 degrees
        val scale = r / 45f
        drawCircle(ring, r, c, style = Stroke(2f))
        drawCircle(ring, 15 * scale, c, style = Stroke(1.5f))
        drawCircle(if (onTarget) Signal.copy(alpha = 0.25f) else ring.copy(alpha = 0.4f), ON_TARGET_DEG.toFloat() * scale, c)
        drawLine(ring, Offset(c.x - r, c.y), Offset(c.x + r, c.y), 1.5f)
        drawLine(ring, Offset(c.x, c.y - r), Offset(c.x, c.y + r), 1.5f)
        if (!enabled) return@Canvas
        var x = (dAz * scale).toFloat()
        var y = (-dEl * scale).toFloat()
        val d = hypot(x, y)
        val clamped = d > r
        if (clamped) { x *= r / d; y *= r / d }
        val p = Offset(c.x + x, c.y + y)
        val col = if (onTarget) Signal else Amber
        drawLine(col.copy(alpha = 0.5f), c, p, 3f)
        drawCircle(col, if (clamped) 12f else 18f, p)
        if (!clamped) drawCircle(col.copy(alpha = 0.3f), 30f, p)
    }
}

@Composable
private fun LockPortrait() {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val activity = context as? android.app.Activity
        val prev = activity?.requestedOrientation
        activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        onDispose { if (prev != null) activity.requestedOrientation = prev }
    }
}

@Composable
private fun KeepScreenOn() {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val window = (context as? android.app.Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}
