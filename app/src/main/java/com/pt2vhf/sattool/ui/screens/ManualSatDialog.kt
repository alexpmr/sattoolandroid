package com.pt2vhf.sattool.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pt2vhf.sattool.R
import com.pt2vhf.sattool.data.ManualSat
import com.pt2vhf.sattool.ui.theme.Mono
import com.pt2vhf.sattool.ui.theme.TextDim
import java.util.Locale

private fun mhz(hz: Long?) = hz?.let { String.format(Locale.ROOT, "%.4f", it / 1e6) } ?: ""
private fun hz(s: String): Long? = s.replace(',', '.').trim().toDoubleOrNull()?.let { Math.round(it * 1e6) }

/**
 * Manual satellite entry. The TLE box accepts a pasted 2- or 3-line set; a name line in the paste fills the name.
 */
@Composable
fun ManualSatDialog(initial: ManualSat?, onDismiss: () -> Unit, onSave: (ManualSat) -> Unit) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var tle by remember { mutableStateOf(initial?.let { it.line1 + "\n" + it.line2 } ?: "") }
    var down by remember { mutableStateOf(mhz(initial?.downlinkHz)) }
    var up by remember { mutableStateOf(mhz(initial?.uplinkHz)) }
    var mode by remember { mutableStateOf(initial?.mode ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    val errFormat = stringResource(R.string.manual_err_format)
    val errChecksum = stringResource(R.string.manual_err_checksum)
    val errName = stringResource(R.string.manual_err_name)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.manual_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.manual_help), color = TextDim, fontSize = 12.sp)
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.manual_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    tle, { tle = it }, label = { Text("TLE") }, minLines = 3,
                    textStyle = TextStyle(fontFamily = Mono, fontSize = 11.sp),
                    placeholder = { Text("1 99999U 26001A   26346.50000000 ...\n2 99999  97.4000 ...", fontFamily = Mono, fontSize = 11.sp) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(down, { down = it }, label = { Text("RX ↓ MHz") }, singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(up, { up = it }, label = { Text("TX ↑ MHz") }, singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
                OutlinedTextField(mode, { mode = it.uppercase() }, label = { Text(stringResource(R.string.mode)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val lines = tle.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
                val l1 = lines.firstOrNull { it.startsWith("1 ") } ?: ""
                val l2 = lines.firstOrNull { it.startsWith("2 ") } ?: ""
                val pastedName = lines.firstOrNull { !it.startsWith("1 ") && !it.startsWith("2 ") }?.removePrefix("0 ")?.trim()
                val finalName = name.trim().ifEmpty { pastedName ?: "" }
                when (ManualSat.validate(l1, l2)) {
                    null -> if (finalName.isEmpty()) error = errName else onSave(
                        ManualSat(finalName, l1.trim(), l2.trim(), hz(down), hz(up), mode.trim().ifEmpty { null }),
                    )
                    "checksum" -> error = errChecksum
                    else -> error = errFormat
                }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
