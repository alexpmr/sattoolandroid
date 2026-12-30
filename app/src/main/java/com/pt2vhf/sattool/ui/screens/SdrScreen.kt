package com.pt2vhf.sattool.ui.screens

import android.app.Activity
import android.graphics.Bitmap
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pt2vhf.sattool.R
import com.pt2vhf.sattool.container
import com.pt2vhf.sattool.core.Doppler
import com.pt2vhf.sattool.core.Tracker
import com.pt2vhf.sattool.core.sdr.AUDIO_RATE
import com.pt2vhf.sattool.core.sdr.R820T_GAINS
import com.pt2vhf.sattool.core.sdr.ReceiverControls
import com.pt2vhf.sattool.core.sdr.ReceiverFrame
import com.pt2vhf.sattool.core.sdr.RtlTcpSource
import com.pt2vhf.sattool.core.sdr.SdrError
import com.pt2vhf.sattool.core.sdr.SdrMode
import com.pt2vhf.sattool.core.sdr.TunerSettings
import com.pt2vhf.sattool.core.sdr.UsbDriver
import com.pt2vhf.sattool.core.sdr.UsbDriverSource
import com.pt2vhf.sattool.data.SdrSource
import com.pt2vhf.sattool.data.Transmitter
import com.pt2vhf.sattool.data.selectFor
import com.pt2vhf.sattool.sdr.SdrController
import com.pt2vhf.sattool.sdr.SdrStatus
import com.pt2vhf.sattool.sdr.UsbDriverAccess
import com.pt2vhf.sattool.ui.MainViewModel
import com.pt2vhf.sattool.ui.components.Chip
import com.pt2vhf.sattool.ui.components.Fmt
import com.pt2vhf.sattool.ui.components.Panel
import com.pt2vhf.sattool.ui.components.PassBanner
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.pt2vhf.sattool.ui.components.Readout
import com.pt2vhf.sattool.ui.components.ScreenHeader
import com.pt2vhf.sattool.ui.theme.Alert
import com.pt2vhf.sattool.ui.theme.Amber
import com.pt2vhf.sattool.ui.theme.Mono
import com.pt2vhf.sattool.ui.theme.Night
import com.pt2vhf.sattool.ui.theme.Signal
import com.pt2vhf.sattool.ui.theme.Sky
import com.pt2vhf.sattool.ui.theme.TextDim
import kotlin.math.roundToInt

/** Listens to the selected satellite with an RTL-SDR dongle, following the Doppler shift during the pass. */
@Composable
fun SdrScreen(vm: MainViewModel, norad: Int, onBack: () -> Unit, onSstv: () -> Unit = {}, onRecordings: () -> Unit = {}) {
    val context = LocalContext.current
    val sdr = context.container.sdr
    val tles by vm.repository.tles.collectAsStateWithLifecycle()
    val txMap by vm.repository.transmitters.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val obs by vm.observer.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val state by sdr.state.collectAsStateWithLifecycle()
    val tle = remember(tles, norad) { tles.firstOrNull { it.catalogNumber == norad } }
    if (tle == null) {
        Column(Modifier.fillMaxSize()) {
            ScreenHeader("#$norad", onBack = onBack)
            Text(stringResource(R.string.sat_not_found), Modifier.padding(16.dp), color = TextDim)
        }
        return
    }
    val downlinks = remember(txMap, norad) {
        txMap[norad].orEmpty().filter { it.downlinkLow != null && it.alive }.sortedByDescending { it.amateurScore }
    }
    var txUuid by rememberSaveable(norad) { mutableStateOf(downlinks.selectFor(settings.selectedTx[norad])?.uuid) }
    val tx: Transmitter? = downlinks.firstOrNull { it.uuid == txUuid } ?: downlinks.selectFor(settings.selectedTx[norad])

    // Receiver controls of this session. Tuner, volume and source are remembered between sessions.
    var mode by rememberSaveable(norad, tx?.uuid) { mutableStateOf(SdrMode.forTransmitter(tx?.mode, tx?.isTransponder == true)) }
    var fineOffset by rememberSaveable(norad, tx?.uuid) { mutableIntStateOf(tx?.let { defaultOffset(it) } ?: 0) }
    var dopplerOn by rememberSaveable { mutableStateOf(true) }
    var autoSquelch by rememberSaveable(mode) { mutableStateOf(!mode.linear) }
    var squelchDb by rememberSaveable(mode) { mutableStateOf<Float?>(null) }
    var volume by remember { mutableStateOf(settings.sdrVolume) }
    var gainIndex by remember { mutableIntStateOf(gainToIndex(settings.sdrGainTenthsDb)) }
    var ppm by remember { mutableIntStateOf(settings.sdrPpm) }
    var biasTee by remember { mutableStateOf(settings.sdrBiasTee) }
    var source by remember { mutableStateOf(settings.sdrSource) }
    var host by remember { mutableStateOf(settings.sdrHost) }
    var port by remember { mutableStateOf(settings.sdrPort.toString()) }
    var showDriverDialog by remember { mutableStateOf(false) }
    var hostError by remember { mutableStateOf(false) }

    fun saveSdr() = vm.updateSettings {
        it.copy(
            sdrVolume = volume, sdrGainTenthsDb = indexToGain(gainIndex), sdrPpm = ppm, sdrBiasTee = biasTee,
            sdrSource = source, sdrHost = host.trim(), sdrPort = port.toIntOrNull() ?: 1234,
        )
    }

    val controls = ReceiverControls(
        nominalHz = tx?.downlinkLow ?: 0L,
        mode = mode,
        fineOffsetHz = fineOffset,
        dopplerOn = dopplerOn,
        volume = volume,
        autoSquelch = autoSquelch,
        squelchDb = squelchDb,
        tuner = TunerSettings(indexToGain(gainIndex), ppm, biasTee),
    )
    LaunchedEffect(controls) { sdr.update(controls) }

    val running = state.norad == norad && (state.status == SdrStatus.ON || state.status == SdrStatus.STARTING)
    val tracker = remember(tle) { Tracker(tle) }
    val pos = remember(now, tracker, obs) { runCatching { tracker.position(obs.observer, now) }.getOrNull() }
    val pass by produceState<com.pt2vhf.sattool.core.Pass?>(null, tle, obs, now / 60_000) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                com.pt2vhf.sattool.core.PassPredictor(Tracker(tle), obs.observer).nextPasses(System.currentTimeMillis(), 48.0, 0.0, 1).firstOrNull()
            }.getOrNull()
        }
    }
    val observer = { vm.observer.value.observer }

    var usbPort by rememberSaveable { mutableIntStateOf(0) }
    val usbLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val (session, error) = UsbDriverAccess.result(context, usbPort, r.resultCode, r.data)
        usbPort = 0
        if (session != null) sdr.start(norad, tle, observer, UsbDriverSource(session), controls, session.device)
        else sdr.fail(norad, error ?: SdrError.DRIVER_CLOSED)
    }

    fun start() {
        saveSdr()
        when (source) {
            SdrSource.DEMO -> sdr.start(norad, tle, observer, SdrController.demoSource(tle, observer, controls), controls, null)
            SdrSource.RTL_TCP -> {
                val p = port.toIntOrNull()
                if (host.isBlank() || p == null) { hostError = true; return }
                sdr.start(norad, tle, observer, RtlTcpSource(host.trim(), p), controls, "${host.trim()}:$p")
            }
            SdrSource.USB -> {
                val drivers = UsbDriverAccess.drivers(context)
                if (drivers.isEmpty()) { showDriverDialog = true; return }
                val driver = drivers.firstOrNull { it.second.packageName == UsbDriver.PACKAGE }?.second ?: drivers.first().second
                val center = runCatching {
                    Doppler.downlinkHz(controls.nominalHz + fineOffset, tracker.position(obs.observer, System.currentTimeMillis()).rangeRateKmS)
                }.getOrDefault(controls.nominalHz) - UsbDriver.RATE / 8
                try {
                    usbPort = UsbDriver.freeLoopbackPort()
                    sdr.starting(norad)
                    usbLauncher.launch(UsbDriverAccess.request(driver, usbPort, center))
                } catch (e: Exception) {
                    sdr.fail(norad, SdrError.DRIVER_FAILED)
                }
            }
        }
    }

    // Screen stays on while this screen is open; with the screen off, the foreground service keeps the receiver going.
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tle.name, stringResource(R.string.sdr_title), onBack = onBack)
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (tx == null) {
                Panel { Text(stringResource(R.string.sdr_no_downlink), color = TextDim) }
                return@Column
            }
            // Elevation now and time left, big
            PassBanner(pass, pos?.elevationDeg, now)
            // Status and pass
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val (label, color) = when {
                        state.norad != norad || state.status == SdrStatus.OFF -> stringResource(R.string.sdr_off) to TextDim
                        state.status == SdrStatus.STARTING -> stringResource(R.string.sdr_starting) to Amber
                        state.status == SdrStatus.ON -> stringResource(R.string.sdr_on) to Signal
                        else -> stringResource(R.string.sdr_error) to Alert
                    }
                    Chip(label, color)
                    if (running) state.device?.let { Text(it, color = TextDim, fontSize = 12.sp, maxLines = 1) }
                    Box(Modifier.weight(1f))
                    if (pos != null) Text("Az ${Fmt.roundDeg(pos.azimuthDeg)} El ${Fmt.roundDeg(pos.elevationDeg)}", fontFamily = Mono, fontSize = 13.sp, color = if (pos.aboveHorizon) Signal else TextDim)
                }
                if (state.norad == norad && state.status == SdrStatus.ERROR) {
                    Text(errorText(state.error), color = Alert, fontSize = 13.sp)
                }
                if (pos != null && !pos.aboveHorizon) Text(stringResource(R.string.sdr_below), color = TextDim, fontSize = 12.sp)
                Button(
                    onClick = { if (running) sdr.stop() else start() },
                    modifier = Modifier.fillMaxWidth(),
                    colors = if (running) ButtonDefaults.buttonColors(containerColor = Alert) else ButtonDefaults.buttonColors(),
                ) {
                    Icon(if (running) Icons.Filled.Stop else Icons.Filled.PlayArrow, null)
                    Text(" " + stringResource(if (running) R.string.sdr_stop else R.string.sdr_start))
                }
                if (running) {
                    OutlinedButton(onClick = onSstv, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.Image, null)
                        Text(" " + stringResource(R.string.sdr_sstv))
                    }
                    Text(stringResource(R.string.sdr_background), color = TextDim, fontSize = 12.sp)
                }
                RecordControls(receiving = running && state.status == SdrStatus.ON, onOpenList = onRecordings)
            }

            // Frequency
            val frame = state.frame.takeIf { state.norad == norad && state.status == SdrStatus.ON }
            val rr = pos?.rangeRateKmS ?: 0.0
            val onSat = controls.nominalHz + fineOffset
            val tuned = frame?.tunedHz ?: if (dopplerOn) Doppler.downlinkHz(onSat, rr) else onSat
            Panel {
                TransmitterPicker(downlinks, tx) { t ->
                    txUuid = t.uuid
                    vm.updateSettings { it.copy(selectedTx = it.selectedTx + (norad to t.uuid)) }
                }
                Text(Doppler.formatMHz(tuned) + " MHz", fontFamily = Mono, fontSize = 28.sp, color = Amber)
                Text(
                    stringResource(R.string.sdr_nominal, Doppler.formatMHz(onSat), signed(tuned - onSat)),
                    fontFamily = Mono, fontSize = 12.sp, color = TextDim,
                )
            }

            // Spectrum and waterfall around the channel
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.sdr_spectrum), style = MaterialTheme.typography.labelSmall, color = TextDim, modifier = Modifier.weight(1f))
                    frame?.let {
                        Text("%.0f dBFS".format(it.levelDb), fontFamily = Mono, fontSize = 12.sp, color = if (it.squelchOpen) Signal else TextDim)
                        Text(" ")
                        Chip(stringResource(if (it.squelchOpen) R.string.sdr_audio_open else R.string.sdr_audio_muted), if (it.squelchOpen) Signal else TextDim)
                    }
                }
                SpectrumView(frame, mode)
            }

            // Whole linear transponder: shows where the stations are; a tap tunes to one
            val high0 = tx.downlinkHigh
            if (high0 != null && high0 > tx.downlinkLow!! && high0 - tx.downlinkLow < 2_000_000) {
                Panel {
                    Text(stringResource(R.string.sdr_transponder_view), style = MaterialTheme.typography.labelSmall, color = TextDim)
                    val shift = Doppler.downlinkHz(tx.downlinkLow, rr) - tx.downlinkLow
                    PassbandView(frame, tx.downlinkLow + shift, high0 + shift, mode) { ground ->
                        val f = frame ?: return@PassbandView
                        // A tap lands on the middle of a voice signal; the suppressed carrier is about 1.2 kHz away.
                        val carrier = when (mode) { SdrMode.USB -> ground - 1_200; SdrMode.LSB -> ground + 1_200; else -> ground }
                        fineOffset += ((carrier - f.tunedHz) / 10 * 10).toInt()
                    }
                    if (frame == null) Text(stringResource(R.string.sdr_transponder_off), color = TextDim, fontSize = 12.sp)
                }
            }

            // APRS / AX.25 decoded from the audio (AFSK 1200), as in the Windows app
            val packetTx = tx.mode.orEmpty().contains("AFSK", true) || tx.description.contains("APRS", true) ||
                tx.description.contains("digipeater", true) || tx.description.contains("packet", true)
            if (packetTx || mode == SdrMode.FM) AprsPanel(norad, state.norad == norad && state.status == SdrStatus.ON, defaultOn = packetTx)

            // Doppler correction and tuning inside the passband, below the waterfall
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.sdr_doppler), Modifier.weight(1f))
                    Switch(dopplerOn, { dopplerOn = it })
                }
                val high = tx.downlinkHigh
                if (high != null && high > tx.downlinkLow!!) {
                    val span = (high - tx.downlinkLow).toInt()
                    Text(stringResource(R.string.sdr_passband), style = MaterialTheme.typography.labelSmall, color = TextDim)
                    Slider(fineOffset.coerceIn(0, span).toFloat(), { fineOffset = (it / 100).roundToInt() * 100 }, valueRange = 0f..span.toFloat())
                }
                Text(stringResource(R.string.sdr_fine), style = MaterialTheme.typography.labelSmall, color = TextDim)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    for (step in listOf(-1_000, -100)) StepButton(signed(step.toLong())) { fineOffset += step }
                    Text(signed((fineOffset - defaultOffset(tx)).toLong()) + " Hz", fontFamily = Mono, fontSize = 13.sp,
                        modifier = Modifier.weight(1f).clickable { fineOffset = defaultOffset(tx) }, color = TextDim)
                    for (step in listOf(100, 1_000)) StepButton(signed(step.toLong())) { fineOffset += step }
                }
            }

            // Demodulator, volume and squelch
            Panel {
                Text(stringResource(R.string.sdr_mode), style = MaterialTheme.typography.labelSmall, color = TextDim)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SdrMode.entries.forEach { m -> FilterChip(mode == m, { mode = m }, { Text(m.label) }) }
                }
                Text(stringResource(R.string.sdr_volume), style = MaterialTheme.typography.labelSmall, color = TextDim)
                Slider(volume, { volume = it }, onValueChangeFinished = { saveSdr() }, valueRange = 0f..1f)
                Text(stringResource(R.string.sdr_squelch), style = MaterialTheme.typography.labelSmall, color = TextDim)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(autoSquelch, { autoSquelch = true }, { Text(stringResource(R.string.sdr_sq_auto)) })
                    FilterChip(!autoSquelch && squelchDb == null, { autoSquelch = false; squelchDb = null }, { Text(stringResource(R.string.sdr_sq_off)) })
                    FilterChip(!autoSquelch && squelchDb != null, { autoSquelch = false; squelchDb = squelchDb ?: -70f }, { Text(stringResource(R.string.sdr_sq_manual)) })
                }
                squelchDb?.takeIf { !autoSquelch }?.let { sq ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Slider(sq, { squelchDb = it }, Modifier.weight(1f), valueRange = -110f..-20f)
                        Text("%.0f dB".format(sq), fontFamily = Mono, fontSize = 12.sp, color = TextDim, modifier = Modifier.width(64.dp))
                    }
                }
            }

            // Tuner
            Panel {
                Text(stringResource(R.string.sdr_gain), style = MaterialTheme.typography.labelSmall, color = TextDim)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Slider(gainIndex.toFloat(), { gainIndex = it.roundToInt() }, Modifier.weight(1f), onValueChangeFinished = { saveSdr() },
                        valueRange = 0f..R820T_GAINS.size.toFloat(), steps = R820T_GAINS.size - 1)
                    Text(indexToGain(gainIndex)?.let { "%.1f dB".format(it / 10.0) } ?: stringResource(R.string.sdr_gain_auto),
                        fontFamily = Mono, fontSize = 12.sp, color = TextDim, modifier = Modifier.width(80.dp))
                }
                Text(stringResource(R.string.sdr_ppm), style = MaterialTheme.typography.labelSmall, color = TextDim)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    StepButton("−10") { ppm = (ppm - 10).coerceIn(-200, 200); saveSdr() }
                    StepButton("−1") { ppm = (ppm - 1).coerceIn(-200, 200); saveSdr() }
                    Text("$ppm ppm", fontFamily = Mono, modifier = Modifier.weight(1f))
                    StepButton("+1") { ppm = (ppm + 1).coerceIn(-200, 200); saveSdr() }
                    StepButton("+10") { ppm = (ppm + 10).coerceIn(-200, 200); saveSdr() }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.sdr_bias), Modifier.weight(1f))
                    Switch(biasTee, { biasTee = it; saveSdr() })
                }
            }

            // Source
            Panel {
                Text(stringResource(R.string.sdr_source), style = MaterialTheme.typography.titleMedium)
                for ((s, label) in listOf(
                    SdrSource.USB to R.string.sdr_src_usb, SdrSource.RTL_TCP to R.string.sdr_src_tcp, SdrSource.DEMO to R.string.sdr_src_demo,
                )) {
                    Row(Modifier.fillMaxWidth().clickable(enabled = !running) { source = s; saveSdr() }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(source == s, { source = s; saveSdr() }, enabled = !running)
                        Text(stringResource(label))
                    }
                }
                if (source == SdrSource.RTL_TCP) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(host, { host = it; hostError = false }, Modifier.weight(2f), label = { Text(stringResource(R.string.sdr_host)) },
                            singleLine = true, isError = hostError, enabled = !running,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                        OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5); hostError = false }, Modifier.weight(1f),
                            label = { Text(stringResource(R.string.sdr_port)) }, singleLine = true, isError = hostError, enabled = !running,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                    if (hostError) Text(stringResource(R.string.sdr_err_host), color = Alert, fontSize = 12.sp)
                }
                Text(
                    stringResource(
                        when (source) {
                            SdrSource.USB -> R.string.sdr_help_usb
                            SdrSource.RTL_TCP -> R.string.sdr_help_tcp
                            SdrSource.DEMO -> R.string.sdr_help_demo
                        },
                    ),
                    color = TextDim, fontSize = 12.sp,
                )
            }
        }
    }

    if (showDriverDialog) {
        AlertDialog(
            onDismissRequest = { showDriverDialog = false },
            title = { Text(stringResource(R.string.sdr_driver_title)) },
            text = { Text(stringResource(R.string.sdr_driver_text)) },
            confirmButton = {
                TextButton({ showDriverDialog = false; UsbDriverAccess.openStore(context) }) { Text(stringResource(R.string.sdr_driver_install)) }
            },
            dismissButton = { TextButton({ showDriverDialog = false }) { Text(stringResource(R.string.sdr_not_now)) } },
        )
    }
}

/** Starting point inside a transmitter: the middle of a linear transponder, the listed frequency otherwise. */
private fun defaultOffset(t: Transmitter): Int {
    val low = t.downlinkLow ?: return 0
    val high = t.downlinkHigh ?: return 0
    return if (high > low && high - low < 2_000_000) ((high - low) / 2 / 100 * 100).toInt() else 0
}

/** Gain slider position: 0 = tuner AGC, then each R820T step. */
private fun gainToIndex(g: Int?): Int = if (g == null) 0 else R820T_GAINS.indexOfFirst { it >= g }.let { if (it < 0) R820T_GAINS.size else it + 1 }
private fun indexToGain(i: Int): Int? = if (i <= 0) null else R820T_GAINS[(i - 1).coerceAtMost(R820T_GAINS.size - 1)]

private fun signed(v: Long): String = (if (v > 0) "+" else if (v < 0) "−" else "") + String.format(java.util.Locale.ROOT, "%,d", kotlin.math.abs(v))

@Composable
private fun StepButton(label: String, onClick: () -> Unit) {
    OutlinedButton(onClick, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
        Text(label, fontFamily = Mono, fontSize = 12.sp)
    }
}

@Composable
private fun TransmitterPicker(list: List<Transmitter>, current: Transmitter, onPick: (Transmitter) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.fillMaxWidth().clickable(enabled = list.size > 1) { open = true }, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.sdr_downlink).uppercase(), style = MaterialTheme.typography.labelSmall, color = TextDim)
                Text(current.description, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
            }
            current.mode?.let { Chip(it, Sky) }
            if (list.size > 1) Icon(Icons.Filled.ArrowDropDown, null, tint = TextDim)
        }
        DropdownMenu(open, { open = false }) {
            list.forEach { t ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(t.description, maxLines = 1)
                            Text(Doppler.formatMHz(t.downlinkLow ?: 0) + " · " + (t.mode ?: "?"), fontFamily = Mono, fontSize = 11.sp, color = TextDim)
                        }
                    },
                    onClick = { open = false; onPick(t) },
                )
            }
        }
    }
}

/** Spectrum line and waterfall of the 48 kHz around the channel; the receiver keeps the signal in the middle. */
@Composable
internal fun SpectrumView(frame: ReceiverFrame?, mode: SdrMode) {
    val waterfall = remember { Waterfall(COLUMNS, ROWS) }
    var version by remember { mutableIntStateOf(0) }
    var line by remember { mutableStateOf<FloatArray?>(null) }
    var floor by remember { mutableStateOf(Float.NaN) }
    LaunchedEffect(frame) {
        frame ?: return@LaunchedEffect
        val cols = columns(frame.spectrum)
        val sorted = cols.copyOf().apply { sort() }
        val measured = sorted[COLUMNS / 4]
        floor = if (floor.isNaN()) measured else floor + 0.1f * (measured - floor)
        line = cols
        waterfall.push(cols, floor - 3f, floor + 40f)
        version++
    }
    val bandColor = Sky.copy(alpha = 0.18f)
    Canvas(Modifier.fillMaxWidth().height(180.dp).background(Night, RoundedCornerShape(8.dp))) {
        if (version < 0) return@Canvas // reading the counter redraws on each new frame
        val w = size.width
        val specH = size.height * 0.4f
        val hzToX = { hz: Float -> w / 2 + hz / SPAN_HZ * w }
        // channel pass band
        drawRect(bandColor, Offset(hzToX(mode.low.toFloat()), 0f), Size(hzToX(mode.high.toFloat()) - hzToX(mode.low.toFloat()), size.height))
        drawLine(Amber.copy(alpha = 0.6f), Offset(w / 2, 0f), Offset(w / 2, size.height), strokeWidth = 1f)
        line?.let { cols ->
            val path = Path()
            cols.forEachIndexed { x, db ->
                val y = specH * (1f - ((db - (floor - 3f)) / 43f).coerceIn(0f, 1f))
                val px = x * w / (COLUMNS - 1)
                if (x == 0) path.moveTo(px, y) else path.lineTo(px, y)
            }
            drawPath(path, Amber, style = Stroke(width = 2f))
        }
        drawImage(
            waterfall.image, dstOffset = IntOffset(0, specH.toInt()),
            dstSize = IntSize(w.toInt(), (size.height - specH).toInt()),
        )
    }
    Row(Modifier.fillMaxWidth()) {
        Text("−20 kHz", fontFamily = Mono, fontSize = 10.sp, color = TextDim, modifier = Modifier.weight(1f))
        Text("0", fontFamily = Mono, fontSize = 10.sp, color = TextDim)
        Text("+20 kHz", fontFamily = Mono, fontSize = 10.sp, color = TextDim, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}

/** Waterfall of a whole linear transponder, from the full dongle capture; tap to tune. */
@Composable
private fun PassbandView(frame: ReceiverFrame?, lowHz: Long, highHz: Long, mode: SdrMode, onTap: (Long) -> Unit) {
    val margin = maxOf((highHz - lowHz) / 8, 5_000L)
    val from = lowHz - margin
    val to = highHz + margin
    val waterfall = remember { Waterfall(COLUMNS, ROWS) }
    var version by remember { mutableIntStateOf(0) }
    var floor by remember { mutableStateOf(Float.NaN) }
    LaunchedEffect(frame) {
        val wide = frame?.wideSpectrum ?: return@LaunchedEffect
        val binHz = frame.captureRate.toDouble() / wide.size
        val cols = FloatArray(COLUMNS) { c ->
            val a = ((from + (to - from) * c / COLUMNS - frame.captureHz) / binHz).toInt() + wide.size / 2
            val b = maxOf(a + 1, ((from + (to - from) * (c + 1) / COLUMNS - frame.captureHz) / binHz).toInt() + wide.size / 2)
            var m = -200f
            for (k in a until b) if (k in wide.indices && wide[k] > m) m = wide[k]
            m
        }
        val sorted = cols.filter { it > -199f }.sorted()
        if (sorted.isEmpty()) return@LaunchedEffect
        val measured = sorted[sorted.size / 4]
        floor = if (floor.isNaN()) measured else floor + 0.1f * (measured - floor)
        waterfall.push(cols, floor - 2f, floor + 25f)
        version++
    }
    val hzToX = { hz: Long, w: Float -> ((hz - from).toFloat() / (to - from)) * w }
    Canvas(
        Modifier.fillMaxWidth().height(120.dp).background(Night, RoundedCornerShape(8.dp))
            .pointerInput(from, to) {
                detectTapGestures { o -> onTap(from + ((to - from) * (o.x / size.width)).toLong()) }
            },
    ) {
        if (version < 0) return@Canvas
        val w = size.width
        drawImage(waterfall.image, dstOffset = IntOffset(0, 0), dstSize = IntSize(w.toInt(), size.height.toInt()))
        // transponder edges
        for (edge in listOf(lowHz, highHz)) drawLine(TextDim, Offset(hzToX(edge, w), 0f), Offset(hzToX(edge, w), size.height), strokeWidth = 2f)
        frame?.let { f ->
            val a = hzToX(f.tunedHz + mode.low, w)
            val b = hzToX(f.tunedHz + mode.high, w)
            drawRect(Amber.copy(alpha = 0.35f), Offset(a, 0f), Size(maxOf(b - a, 3f), size.height))
        }
    }
    Row(Modifier.fillMaxWidth()) {
        Text(Doppler.formatMHz(lowHz), fontFamily = Mono, fontSize = 10.sp, color = TextDim, modifier = Modifier.weight(1f))
        Text(Doppler.formatMHz(highHz), fontFamily = Mono, fontSize = 10.sp, color = TextDim)
    }
}

private const val COLUMNS = 256
private const val ROWS = 120
private const val SPAN_HZ = 40_000f

/** The central ±20 kHz of the FFT, reduced to [COLUMNS] by taking the peak of each group of bins. */
private fun columns(spectrum: FloatArray): FloatArray {
    val n = spectrum.size
    val first = (n / 2 - n * (SPAN_HZ / 2) / AUDIO_RATE).toInt()
    val last = (n / 2 + n * (SPAN_HZ / 2) / AUDIO_RATE).toInt()
    val per = (last - first).toFloat() / COLUMNS
    return FloatArray(COLUMNS) { c ->
        val a = first + (c * per).toInt()
        val b = maxOf(a + 1, first + ((c + 1) * per).toInt())
        var m = -200f
        for (k in a until minOf(b, n)) if (spectrum[k] > m) m = spectrum[k]
        m
    }
}

private class Waterfall(private val width: Int, private val height: Int) {
    private val pixels = IntArray(width * height) { 0xFF000000.toInt() }
    private val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val image = bitmap.asImageBitmap()

    fun push(cols: FloatArray, low: Float, high: Float) {
        System.arraycopy(pixels, 0, pixels, width, width * (height - 1))
        for (x in 0 until width) pixels[x] = color(((cols[x] - low) / (high - low)).coerceIn(0f, 1f))
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
    }

    /** Dark blue → cyan → yellow → white. */
    private fun color(v: Float): Int {
        val r: Float
        val g: Float
        val b: Float
        when {
            v < 0.33f -> { val t = v / 0.33f; r = 0f; g = 0.3f * t; b = 0.25f + 0.55f * t }
            v < 0.66f -> { val t = (v - 0.33f) / 0.33f; r = t; g = 0.3f + 0.6f * t; b = 0.8f - 0.6f * t }
            else -> { val t = (v - 0.66f) / 0.34f; r = 1f; g = 0.9f + 0.1f * t; b = 0.2f + 0.8f * t }
        }
        return android.graphics.Color.rgb((r * 255).toInt(), (g * 255).toInt(), (b * 255).toInt())
    }
}

@Composable
private fun errorText(e: SdrError?): String = stringResource(
    when (e) {
        SdrError.NO_DONGLE -> R.string.sdr_err_no_dongle
        SdrError.NOT_AUTHORIZED -> R.string.sdr_err_not_authorized
        SdrError.IN_USE -> R.string.sdr_err_in_use
        SdrError.NOT_RELEASED -> R.string.sdr_err_not_released
        SdrError.NO_POWER -> R.string.sdr_err_no_power
        SdrError.INCOMPATIBLE -> R.string.sdr_err_incompatible
        SdrError.DRIVER_CLOSED, SdrError.DRIVER_FAILED, SdrError.DRIVER_REFUSED -> R.string.sdr_err_driver
        SdrError.UNPLUGGED -> R.string.sdr_err_unplugged
        SdrError.NO_DRIVER -> R.string.sdr_driver_text
        SdrError.SERVER_UNREACHABLE -> R.string.sdr_err_server
        SdrError.SERVER_STOPPED -> R.string.sdr_err_server_stopped
        SdrError.AUDIO, SdrError.OTHER, null -> R.string.sdr_err_other
    },
)
