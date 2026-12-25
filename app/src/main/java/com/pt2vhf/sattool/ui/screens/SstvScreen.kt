package com.pt2vhf.sattool.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pt2vhf.sattool.R
import com.pt2vhf.sattool.container
import com.pt2vhf.sattool.core.sstv.SstvMode
import com.pt2vhf.sattool.ui.MainViewModel
import com.pt2vhf.sattool.ui.components.Panel
import com.pt2vhf.sattool.ui.components.ScreenHeader
import com.pt2vhf.sattool.ui.theme.Amber
import com.pt2vhf.sattool.ui.theme.Mono
import com.pt2vhf.sattool.ui.theme.Signal
import com.pt2vhf.sattool.ui.theme.Sky
import com.pt2vhf.sattool.ui.theme.TextDim
import java.io.File
import java.util.Locale

@Composable
fun SstvScreen(vm: MainViewModel, norad: Int, onBack: () -> Unit) {
    val context = LocalContext.current
    val rx = context.container.sstv
    val status by rx.status.collectAsStateWithLifecycle()
    val frame by rx.frame.collectAsStateWithLifecycle()
    val images by rx.images.collectAsStateWithLifecycle()
    val tle = remember(norad) { vm.tle(norad) }
    val tx = vm.repository.transmitters.collectAsStateWithLifecycle().value[norad].orEmpty()
        .filter { (it.mode ?: "").contains("SSTV", true) || it.description.contains("SSTV", true) }
    var modeMenu by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<File?>(null) }

    rx.label = tle?.name ?: "SSTV"
    val sdrState by context.container.sdr.state.collectAsStateWithLifecycle()
    val sdrOn = sdrState.norad == norad && sdrState.status == com.pt2vhf.sattool.sdr.SdrStatus.ON
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) rx.start() }
    fun startListening() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) rx.start()
        else permLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }
    // stop recording and release the screen-on flag when leaving
    DisposableEffect(Unit) {
        val window = (context as? android.app.Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            rx.stop()
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(stringResource(R.string.sstv_title), tle?.name, onBack = onBack)
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (tx.isNotEmpty()) {
                Panel {
                    tx.forEach { t ->
                        Text("${t.description} · ${t.mode ?: "SSTV"}", style = MaterialTheme.typography.bodyMedium)
                        t.downlinkLow?.let {
                            Text("↓ " + com.pt2vhf.sattool.core.Doppler.formatMHz(it) + " MHz", fontFamily = Mono, color = Amber)
                        }
                    }
                    Text(stringResource(R.string.sstv_tune_hint), color = TextDim, fontSize = 12.sp)
                }
            }
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (status.running) {
                        Button(onClick = { rx.stop() }) { Icon(Icons.Filled.Stop, null); Text(" " + stringResource(R.string.sstv_stop)) }
                    } else if (sdrOn) {
                        Button(onClick = { rx.startSdr(context.container.sdr) }) { Icon(Icons.Filled.Radio, null); Text(" " + stringResource(R.string.sstv_from_sdr)) }
                        OutlinedButton(onClick = { startListening() }) { Icon(Icons.Filled.Mic, null) }
                    } else {
                        Button(onClick = { startListening() }) { Icon(Icons.Filled.Mic, null); Text(" " + stringResource(R.string.sstv_start)) }
                    }
                    Box {
                        OutlinedButton(onClick = { modeMenu = true }, enabled = status.running) { Text(stringResource(R.string.sstv_force_mode)) }
                        DropdownMenu(modeMenu, onDismissRequest = { modeMenu = false }) {
                            SstvMode.ALL.forEach { m ->
                                DropdownMenuItem(text = { Text(m.name) }, onClick = { rx.forceMode(m); modeMenu = false })
                            }
                        }
                    }
                }
                val statusText = when {
                    !status.running -> stringResource(R.string.sstv_idle)
                    status.mode == null -> stringResource(R.string.sstv_waiting)
                    else -> stringResource(R.string.sstv_receiving, status.mode!!, (status.progress * 100).toInt())
                }
                Text(statusText, color = if (status.mode != null) Signal else TextDim)
                if (status.mode != null) LinearProgressIndicator(progress = { status.progress.toFloat() }, modifier = Modifier.fillMaxWidth())
                if (status.running) ToneMeter(status.frequency, status.level)
            }
            frame?.let { f ->
                val bmp = remember(f.version) { Bitmap.createBitmap(f.pixels, f.width, f.height, Bitmap.Config.ARGB_8888).asImageBitmap() }
                Image(
                    bmp, contentDescription = null, filterQuality = FilterQuality.Low,
                    modifier = Modifier.fillMaxWidth().aspectRatio(f.width.toFloat() / f.height).background(Color.Black, RoundedCornerShape(8.dp)),
                    contentScale = ContentScale.FillBounds,
                )
            }
            if (images.isNotEmpty()) {
                Text(stringResource(R.string.sstv_received), style = MaterialTheme.typography.titleMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    images.take(30).forEach { file ->
                        val thumb = remember(file.path) { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }
                        thumb?.let {
                            Image(it, file.name, Modifier.size(width = 128.dp, height = 100.dp).clickable { viewing = file }, contentScale = ContentScale.Crop)
                        }
                    }
                }
            }
            Text(stringResource(R.string.sstv_help), color = TextDim, fontSize = 12.sp, modifier = Modifier.padding(bottom = 16.dp))
        }
    }

    viewing?.let { file ->
        val img = remember(file.path) { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }
        AlertDialog(
            onDismissRequest = { viewing = null },
            text = { img?.let { Image(it, null, Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth) } ?: Text(file.name) },
            confirmButton = {
                TextButton(onClick = {
                    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
                    val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(Intent.createChooser(send, file.name))
                }) { Icon(Icons.Filled.Share, null); Text(" " + stringResource(R.string.share)) }
            },
            dismissButton = {
                IconButton(onClick = { rx.delete(file); viewing = null }) { Icon(Icons.Filled.Delete, stringResource(R.string.delete)) }
            },
        )
    }
}

/** Shows the received tone on the 1100–2300 Hz SSTV scale (sync 1200, black 1500, white 2300). */
@Composable
private fun ToneMeter(freq: Double, level: Double) {
    Column {
        Canvas(Modifier.fillMaxWidth().height(28.dp)) {
            val lo = 1000.0; val hi = 2400.0
            fun x(f: Double) = ((f - lo) / (hi - lo)).toFloat().coerceIn(0f, 1f) * size.width
            drawRect(Color(0xFF1B2740), size = size)
            drawRect(Color(0xFF2C3A57), topLeft = Offset(x(1150.0), 0f), size = androidx.compose.ui.geometry.Size(x(1250.0) - x(1150.0), size.height))
            drawRect(Color(0x33FFFFFF), topLeft = Offset(x(1500.0), 0f), size = androidx.compose.ui.geometry.Size(x(2300.0) - x(1500.0), size.height))
            val px = x(freq)
            drawLine(Amber, Offset(px, 0f), Offset(px, size.height), strokeWidth = 4f)
            drawRect(Sky, topLeft = Offset(0f, size.height - 4f), size = androidx.compose.ui.geometry.Size(size.width * level.toFloat(), 4f))
        }
        Text(String.format(Locale.ROOT, "%.0f Hz", freq), fontFamily = Mono, fontSize = 12.sp, color = TextDim)
    }
}
