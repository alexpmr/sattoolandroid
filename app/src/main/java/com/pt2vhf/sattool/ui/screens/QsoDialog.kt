package com.pt2vhf.sattool.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.pt2vhf.sattool.R
import com.pt2vhf.sattool.core.Qso
import java.util.Locale

private fun hzToMhzText(hz: Long?): String = hz?.let { String.format(Locale.ROOT, "%.4f", it / 1e6) } ?: ""
private fun mhzTextToHz(s: String): Long? = s.replace(',', '.').toDoubleOrNull()?.let { Math.round(it * 1e6) }

@Composable
fun QsoDialog(
    satName: String,
    defaultTxHz: Long?,
    defaultRxHz: Long?,
    defaultMode: String,
    myGrid: String,
    onDismiss: () -> Unit,
    onSave: (Qso) -> Unit,
) {
    val start = remember { System.currentTimeMillis() }
    var call by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(defaultMode) }
    var sat by remember { mutableStateOf(satName) }
    var tx by remember { mutableStateOf(hzToMhzText(defaultTxHz)) }
    var rx by remember { mutableStateOf(hzToMhzText(defaultRxHz)) }
    var sent by remember { mutableStateOf(if (defaultMode.uppercase().contains("CW")) "599" else "59") }
    var rcvd by remember { mutableStateOf(sent) }
    var grid by remember { mutableStateOf("") }
    var comment by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.log_qso)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(call, { call = it.uppercase().trim() }, label = { Text(stringResource(R.string.callsign)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters))
                OutlinedTextField(sat, { sat = it }, label = { Text(stringResource(R.string.satellite)) }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(mode, { mode = it.uppercase() }, label = { Text(stringResource(R.string.mode)) }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(grid, { grid = it.uppercase().trim() }, label = { Text(stringResource(R.string.their_grid)) }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(tx, { tx = it }, label = { Text("TX MHz") }, singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(rx, { rx = it }, label = { Text("RX MHz") }, singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(sent, { sent = it }, label = { Text("RST S") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(rcvd, { rcvd = it }, label = { Text("RST R") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(comment, { comment = it }, label = { Text(stringResource(R.string.comment)) })
            }
        },
        confirmButton = {
            TextButton(enabled = call.length >= 3, onClick = {
                onSave(
                    Qso(
                        id = System.currentTimeMillis(),
                        timeMillis = start,
                        callsign = call,
                        mode = mode.ifBlank { "FM" },
                        satName = sat,
                        bandFreqHz = mhzTextToHz(tx),
                        bandRxFreqHz = mhzTextToHz(rx),
                        rstSent = sent,
                        rstRcvd = rcvd,
                        gridsquare = grid,
                        myGridsquare = myGrid,
                        comment = comment,
                    ),
                )
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
