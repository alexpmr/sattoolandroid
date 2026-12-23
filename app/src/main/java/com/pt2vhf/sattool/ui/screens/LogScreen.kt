package com.pt2vhf.sattool.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pt2vhf.sattool.BuildConfig
import com.pt2vhf.sattool.R
import com.pt2vhf.sattool.core.Adif
import com.pt2vhf.sattool.core.Doppler
import com.pt2vhf.sattool.core.Maidenhead
import com.pt2vhf.sattool.core.Qso
import com.pt2vhf.sattool.data.QrzClient
import com.pt2vhf.sattool.ui.MainViewModel
import com.pt2vhf.sattool.ui.components.Panel
import com.pt2vhf.sattool.ui.components.ScreenHeader
import com.pt2vhf.sattool.ui.theme.Amber
import com.pt2vhf.sattool.ui.theme.Mono
import com.pt2vhf.sattool.ui.theme.TextDim
import kotlinx.coroutines.launch
import java.io.File
import java.text.DateFormat
import java.util.Date

@Composable
fun LogScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val qsos by vm.qsoLog.qsos.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val obs by vm.observer.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf<String?>(null) }
    var showLotw by remember { mutableStateOf(false) }
    val qrzOk = stringResource(R.string.qrz_sent)
    val qrzNeedKey = stringResource(R.string.qrz_need_key)

    fun exportAdif(list: List<Qso>) {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val f = File(dir, "pt2vhf-sattool.adi")
        f.writeText(Adif.export(list.sortedBy { it.timeMillis }, settings.callsign, BuildConfig.VERSION_NAME))
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", f)
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, context.getString(R.string.export_adif)))
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            ScreenHeader(stringResource(R.string.tab_log), stringResource(R.string.qso_count, qsos.size)) {
                TextButton(onClick = { showLotw = true }) { Text("LoTW") }
                IconButton(onClick = { exportAdif(qsos) }, enabled = qsos.isNotEmpty()) {
                    Icon(Icons.Filled.Share, stringResource(R.string.export_adif))
                }
            }
            if (qsos.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.log_empty), color = TextDim)
                }
            } else {
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(qsos, key = { it.id }) { q ->
                        Panel {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(q.callsign, style = MaterialTheme.typography.titleMedium, fontFamily = Mono)
                                    Text(
                                        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(q.timeMillis)) +
                                            " · ${q.satName} · ${q.mode}" + (if (q.gridsquare.isNotBlank()) " · ${q.gridsquare}" else ""),
                                        color = TextDim, fontSize = 12.sp,
                                    )
                                    q.bandRxFreqHz?.let { Text("RX ${Doppler.formatMHz(it)}", fontFamily = Mono, fontSize = 12.sp, color = Amber) }
                                }
                                IconButton(onClick = {
                                    if (settings.qrzApiKey.isBlank()) { info = qrzNeedKey; return@IconButton }
                                    scope.launch {
                                        val err = QrzClient.insert(settings.qrzApiKey, Adif.record(q, settings.callsign))
                                        info = err?.let { "QRZ: $it" } ?: qrzOk
                                    }
                                }) { Icon(Icons.Filled.CloudUpload, stringResource(R.string.send_qrz)) }
                                IconButton(onClick = { vm.deleteQso(q.id) }) { Icon(Icons.Filled.Delete, stringResource(R.string.delete), tint = TextDim) }
                            }
                        }
                    }
                }
            }
        }
        FloatingActionButton(onClick = { adding = true }, modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
            Icon(Icons.Filled.Add, stringResource(R.string.log_qso))
        }
    }
    if (adding) {
        QsoDialog(
            satName = "", defaultTxHz = null, defaultRxHz = null, defaultMode = "FM",
            myGrid = Maidenhead.fromLatLon(obs.observer.latDeg, obs.observer.lonDeg),
            onDismiss = { adding = false },
            onSave = { vm.addQso(it); adding = false },
        )
    }
    info?.let {
        AlertDialog(onDismissRequest = { info = null }, confirmButton = { TextButton({ info = null }) { Text("OK") } }, text = { Text(it) })
    }
    if (showLotw) {
        AlertDialog(
            onDismissRequest = { showLotw = false },
            title = { Text("LoTW") },
            text = { Text(stringResource(R.string.lotw_help)) },
            confirmButton = {
                TextButton({ showLotw = false; exportAdif(qsos) }, enabled = qsos.isNotEmpty()) { Text(stringResource(R.string.export_adif)) }
            },
            dismissButton = {
                TextButton({
                    showLotw = false
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://lotw.arrl.org/lotwuser/default")))
                }) { Text(stringResource(R.string.open_lotw)) }
            },
        )
    }
}
