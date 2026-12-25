package com.pt2vhf.sattool.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pt2vhf.sattool.R
import com.pt2vhf.sattool.core.Amsat
import com.pt2vhf.sattool.core.AmsatEntry
import com.pt2vhf.sattool.core.AmsatReport
import com.pt2vhf.sattool.core.AmsatState
import com.pt2vhf.sattool.core.AmsatSubmitResult
import com.pt2vhf.sattool.core.Maidenhead
import com.pt2vhf.sattool.data.AmsatRules
import com.pt2vhf.sattool.ui.MainViewModel
import com.pt2vhf.sattool.ui.components.AmsatBadgeChip
import com.pt2vhf.sattool.ui.components.Fmt
import com.pt2vhf.sattool.ui.components.Panel
import com.pt2vhf.sattool.ui.components.amsatColor
import com.pt2vhf.sattool.ui.components.amsatLabel
import com.pt2vhf.sattool.ui.theme.Alert
import com.pt2vhf.sattool.ui.theme.Mono
import com.pt2vhf.sattool.ui.theme.Signal
import com.pt2vhf.sattool.ui.theme.TextDim
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * AMSAT status of one satellite (every mode AMSAT lists, with the age of its last report) and, when
 * [allowReport], the button to send the operator's own report. Nothing shows if AMSAT does not list it.
 */
@Composable
fun AmsatPanel(vm: MainViewModel, norad: Int, satName: String, allowReport: Boolean) {
    val snap by vm.amsat.snapshot.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val obs by vm.observer.collectAsStateWithLifecycle()
    val entries = AmsatRules.entries(snap, norad, satName)
    if (entries.isEmpty()) return
    var reporting by remember { mutableStateOf(false) }
    Panel {
        Text(stringResource(R.string.amsat_status_title), style = MaterialTheme.typography.titleMedium)
        vm.amsatBadge(snap, norad, satName, settings)?.let { AmsatBadgeChip(it, now, showMode = true) }
        entries.forEach { e ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(e.mode.ifEmpty { e.display }, fontFamily = Mono, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Text(
                    amsatLabel(e.status) + (e.lastMillis?.let { " · " + stringResource(R.string.amsat_ago, Fmt.ago(now - it)) } ?: ""),
                    color = amsatColor(e.status), fontSize = 13.sp,
                )
            }
        }
        if (snap?.has30Days == true) {
            val inUse = Amsat.lastInUse(entries)
            Text(
                if (inUse != null) stringResource(R.string.amsat_in_use_long, Fmt.ago(now - inUse)) else stringResource(R.string.amsat_not_in_use_30),
                color = if (inUse != null) Signal else TextDim, fontSize = 13.sp,
            )
        }
        snap?.let { Text(stringResource(R.string.amsat_updated, Fmt.ago(now - it.updatedMillis)), color = TextDim, fontSize = 11.sp) }
        Text(Amsat.ATTRIBUTION, color = TextDim, fontSize = 11.sp)
        if (allowReport) {
            OutlinedButton(onClick = { reporting = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Campaign, null)
                Text(" " + stringResource(R.string.amsat_report_button))
            }
        }
    }
    if (reporting) {
        val badge = vm.amsatBadge(snap, norad, satName, settings)
        AmsatReportDialog(
            entries = entries,
            initial = badge?.entry ?: entries.first(),
            callsign = settings.callsign,
            grid = Maidenhead.fromLatLon(obs.observer.latDeg, obs.observer.lonDeg, 4),
            onDismiss = { reporting = false },
            onSubmit = { vm.amsat.submit(it) },
        )
    }
}

/** Confirmation screen: the operator sees exactly what goes public on status.amsat.org before sending. */
@Composable
private fun AmsatReportDialog(
    entries: List<AmsatEntry>,
    initial: AmsatEntry,
    callsign: String,
    grid: String,
    onDismiss: () -> Unit,
    onSubmit: suspend (AmsatReport) -> AmsatSubmitResult,
) {
    var entry by remember { mutableStateOf(initial) }
    var state by remember { mutableStateOf(AmsatState.HEARD) }
    var call by remember { mutableStateOf(callsign) }
    var loc by remember { mutableStateOf(grid) }
    var sending by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<AmsatSubmitResult?>(null) }
    val time = remember { System.currentTimeMillis() }
    val scope = rememberCoroutineScope()
    val utc = remember(time) { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(time)) + " UTC" }
    val states = if (entry.mode.equals("Crew", true)) listOf(AmsatState.CREW_ACTIVE, AmsatState.NOT_HEARD)
    else listOf(AmsatState.HEARD, AmsatState.TELEMETRY_ONLY, AmsatState.NOT_HEARD)
    val chosen = if (state in states) state else states.first()
    val validCall = isValidCallsign(call) && call.isNotBlank()
    val validGrid = Regex("^[A-Ra-r]{2}[0-9]{2}([A-Xa-x]{2})?$").matches(loc)
    val done = result?.ok == true

    AlertDialog(
        onDismissRequest = { if (!sending) onDismiss() },
        title = { Text(stringResource(R.string.amsat_report_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!done) {
                    if (entries.size > 1) {
                        Text(stringResource(R.string.amsat_report_mode), style = MaterialTheme.typography.labelMedium)
                        entries.forEach { e ->
                            Row(Modifier.fillMaxWidth().selectable(e == entry, onClick = { entry = e }), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(e == entry, onClick = { entry = e })
                                Text(e.display)
                            }
                        }
                    } else Text(entry.display, fontFamily = Mono)
                    Text(stringResource(R.string.amsat_report_what), style = MaterialTheme.typography.labelMedium)
                    states.forEach { s ->
                        Row(Modifier.fillMaxWidth().selectable(s == chosen, onClick = { state = s }), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(s == chosen, onClick = { state = s })
                            Text(amsatLabel(s), color = amsatColor(s))
                        }
                    }
                    OutlinedTextField(call, { call = it.uppercase().trim() }, label = { Text(stringResource(R.string.my_callsign)) },
                        singleLine = true, isError = !validCall, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters))
                    OutlinedTextField(loc, { loc = it.trim() }, label = { Text(stringResource(R.string.amsat_report_grid)) },
                        singleLine = true, isError = !validGrid, modifier = Modifier.fillMaxWidth())
                    Text(stringResource(R.string.amsat_report_time, utc), fontSize = 13.sp)
                    Text(stringResource(R.string.amsat_report_public), color = TextDim, fontSize = 12.sp)
                }
                result?.let { r ->
                    when {
                        r.ok && r.correction -> Text(stringResource(R.string.amsat_report_corrected), color = Signal)
                        r.ok -> Text(stringResource(R.string.amsat_report_sent), color = Signal)
                        else -> Text(stringResource(R.string.amsat_report_failed, r.message ?: (if (r.httpCode > 0) "HTTP ${r.httpCode}" else "—")), color = Alert)
                    }
                }
            }
        },
        confirmButton = {
            if (done) TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
            else Button(
                enabled = validCall && validGrid && !sending,
                onClick = {
                    sending = true
                    scope.launch {
                        result = onSubmit(AmsatReport(entry.name, chosen, call, loc.uppercase().take(4) + loc.drop(4).lowercase(), time))
                        sending = false
                    }
                },
            ) { Text(stringResource(if (sending) R.string.amsat_report_sending else R.string.amsat_report_send)) }
        },
        dismissButton = { if (!done) TextButton(onClick = onDismiss, enabled = !sending) { Text(stringResource(R.string.cancel)) } },
    )
}
