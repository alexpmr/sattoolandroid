package com.pt2vhf.sattool.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pt2vhf.sattool.R
import com.pt2vhf.sattool.container
import com.pt2vhf.sattool.record.RecordingController
import com.pt2vhf.sattool.ui.components.Panel
import com.pt2vhf.sattool.ui.components.ScreenHeader
import com.pt2vhf.sattool.ui.theme.Alert
import com.pt2vhf.sattool.ui.theme.Mono
import com.pt2vhf.sattool.ui.theme.TextDim
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.delay

/** Gravar / Gravar vídeo / Parar, for the receiver and the satellite screens. Only while the RTL-SDR is on. */
@Composable
fun RecordControls(receiving: Boolean, onOpenList: () -> Unit) {
    val rec = LocalContext.current.container.recorder
    val state by rec.state.collectAsStateWithLifecycle()
    var tick by remember { mutableStateOf(0L) }
    LaunchedEffect(state.active) {
        while (state.active) { tick = System.currentTimeMillis(); delay(1_000) }
    }
    if (state.active) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.FiberManualRecord, null, tint = Alert)
            Text(
                stringResource(if (state.video) R.string.rec_recording_video else R.string.rec_recording) + " " +
                    RecordingController.mmss(maxOf(tick, state.startedAt) - state.startedAt),
                fontFamily = Mono, color = Alert, modifier = Modifier.weight(1f),
            )
            if (state.auto) Text(stringResource(R.string.rec_auto_short), color = TextDim, fontSize = 12.sp)
        }
        Button(onClick = { rec.stopAsync() }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Alert)) {
            Icon(Icons.Filled.Stop, null)
            Text(" " + stringResource(R.string.rec_stop))
        }
    } else if (receiving) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { rec.start(withVideo = false) }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.FiberManualRecord, null, tint = Alert)
                Text(" " + stringResource(R.string.rec_audio))
            }
            OutlinedButton(onClick = { rec.start(withVideo = true) }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.Videocam, null, tint = Alert)
                Text(" " + stringResource(R.string.rec_video))
            }
        }
    }
    if (state.failed) Text(stringResource(R.string.rec_failed), color = Alert, fontSize = 12.sp)
    TextButton(onClick = onOpenList) { Text(stringResource(R.string.rec_list)) }
}

/** The recordings made with the RTL-SDR: play, save to a folder, share (WhatsApp…) or delete. */
@Composable
fun RecordingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val rec = context.container.recorder
    val files by rec.files.collectAsStateWithLifecycle()
    val state by rec.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.active) { rec.refreshFiles() }
    var toSave by remember { mutableStateOf<File?>(null) }
    var toDelete by remember { mutableStateOf<File?>(null) }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri: Uri? ->
        val f = toSave
        toSave = null
        if (uri != null && f != null) runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out -> f.inputStream().use { it.copyTo(out) } }
        }
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(stringResource(R.string.rec_title), stringResource(R.string.rec_subtitle), onBack = onBack)
        if (files.isEmpty()) {
            Text(stringResource(R.string.rec_empty), Modifier.padding(16.dp), color = TextDim)
            return@Column
        }
        LazyColumn(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(files, key = { it.name }) { f ->
                val isVideo = f.name.endsWith(".mp4")
                val current = state.active && state.file == f
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(if (isVideo) Icons.Filled.Movie else Icons.Filled.MusicNote, null, tint = TextDim)
                        Column(Modifier.weight(1f)) {
                            Text(title(f), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                            Text(
                                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(f.lastModified())) +
                                    " · " + size(f.length()) + if (current) " · " + context.getString(R.string.rec_recording) else "",
                                color = TextDim, fontSize = 12.sp,
                            )
                        }
                    }
                    if (!current) Row {
                        IconButton({ open(context, f) }) { Icon(Icons.Filled.PlayArrow, stringResource(R.string.rec_play)) }
                        IconButton({ share(context, f) }) { Icon(Icons.Filled.Share, stringResource(R.string.rec_share)) }
                        IconButton({ toSave = f; saver.launch(f.name) }) { Icon(Icons.Filled.Save, stringResource(R.string.rec_save)) }
                        IconButton({ toDelete = f }) { Icon(Icons.Filled.Delete, stringResource(R.string.rec_delete)) }
                    }
                }
            }
        }
    }
    toDelete?.let { f ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text(stringResource(R.string.rec_delete_title)) },
            text = { Text(title(f)) },
            confirmButton = { TextButton({ rec.delete(f); toDelete = null }) { Text(stringResource(R.string.rec_delete)) } },
            dismissButton = { TextButton({ toDelete = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** "20261230-214500UTC_25544_ISS.m4a" → "ISS · 30/12 21:45 UTC". */
private fun title(f: File): String {
    val parts = f.nameWithoutExtension.split('_', limit = 3)
    if (parts.size < 3) return f.name
    val stamp = parts[0]
    val time = if (stamp.length >= 13) "${stamp.substring(6, 8)}/${stamp.substring(4, 6)} ${stamp.substring(9, 11)}:${stamp.substring(11, 13)} UTC" else stamp
    return parts[2].replace('-', ' ') + " · " + time
}

private fun size(bytes: Long): String = if (bytes >= 1_000_000) "%.1f MB".format(bytes / 1e6) else "${bytes / 1_000} kB"

private fun uri(context: Context, f: File) = FileProvider.getUriForFile(context, context.packageName + ".files", f)
private fun mime(f: File) = if (f.name.endsWith(".mp4")) "video/mp4" else "audio/mp4"

private fun open(context: Context, f: File) {
    val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri(context, f), mime(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(view)
    } catch (_: ActivityNotFoundException) {
        share(context, f)
    }
}

private fun share(context: Context, f: File) {
    val send = Intent(Intent.ACTION_SEND).setType(mime(f)).putExtra(Intent.EXTRA_STREAM, uri(context, f))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, context.getString(R.string.rec_share)))
}
