package com.pt2vhf.sattool.ui.screens

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pt2vhf.sattool.R
import com.pt2vhf.sattool.container
import com.pt2vhf.sattool.core.Maidenhead
import com.pt2vhf.sattool.ui.MainViewModel
import com.pt2vhf.sattool.ui.components.Fmt
import com.pt2vhf.sattool.ui.components.Panel
import com.pt2vhf.sattool.ui.components.ScreenHeader
import com.pt2vhf.sattool.ui.components.versionWithDate
import com.pt2vhf.sattool.ui.theme.TextDim
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val s by vm.settings.collectAsStateWithLifecycle()
    val obs by vm.observer.collectAsStateWithLifecycle()
    val last by vm.lastTleUpdate.collectAsStateWithLifecycle()
    val refreshing by vm.repository.refreshing.collectAsStateWithLifecycle()
    val tles by vm.repository.tles.collectAsStateWithLifecycle()

    var call by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var lat by remember { mutableStateOf("") }
    var lon by remember { mutableStateOf("") }
    var alt by remember { mutableStateOf("") }
    var qrz by remember { mutableStateOf("") }
    var grid by remember { mutableStateOf("") }
    var rig by remember { mutableStateOf("") }
    var rotor by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val st = context.container.settings.current()
        if (!loaded) {
            val s = st
            call = s.callsign
            email = s.email
            lat = s.latDeg.toString(); lon = s.lonDeg.toString(); alt = s.altM.roundToInt().toString()
            qrz = s.qrzApiKey
            rig = s.rigAddress
            rotor = s.rotorAddress
            loaded = true
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(stringResource(R.string.tab_settings))
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Panel {
                Text(stringResource(R.string.station), style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    call, {
                        call = it.uppercase().trim()
                        if (isValidCallsign(call)) vm.updateSettings { st -> st.copy(callsign = call) }
                    },
                    label = { Text(stringResource(R.string.my_callsign)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    isError = !isValidCallsign(call),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                )
                OutlinedTextField(
                    email, {
                        email = it.trim()
                        if (isValidEmail(email)) vm.updateSettings { st -> st.copy(email = email.lowercase()) }
                    },
                    label = { Text(stringResource(R.string.my_email)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    isError = !isValidEmail(email),
                    supportingText = { Text(stringResource(if (isValidEmail(email)) R.string.email_help else R.string.email_invalid)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                )
                SwitchRow(stringResource(R.string.use_gps), s.useGps) { v -> vm.updateSettings { it.copy(useGps = v) } }
                Text(
                    stringResource(R.string.current_qth) + ": " + Fmt.latLon(obs.observer.latDeg, obs.observer.lonDeg) +
                        " · " + Maidenhead.fromLatLon(obs.observer.latDeg, obs.observer.lonDeg),
                    color = TextDim, fontSize = 13.sp,
                )
                if (!s.useGps) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumField(stringResource(R.string.latitude), lat, Modifier.weight(1f)) { lat = it }
                        NumField(stringResource(R.string.longitude), lon, Modifier.weight(1f)) { lon = it }
                        NumField(stringResource(R.string.altitude_m), alt, Modifier.weight(0.7f)) { alt = it }
                    }
                    Button(onClick = {
                        val la = lat.replace(',', '.').toDoubleOrNull()
                        val lo = lon.replace(',', '.').toDoubleOrNull()
                        val al = alt.replace(',', '.').toDoubleOrNull() ?: 0.0
                        if (la != null && lo != null && la in -90.0..90.0 && lo in -180.0..180.0) {
                            vm.updateSettings { it.copy(latDeg = la, lonDeg = lo, altM = al) }
                        }
                    }) { Text(stringResource(R.string.save_location)) }
                    // Station by Maidenhead locator, as in the Windows app (centre of the square)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            grid, { grid = it.trim().take(6) }, label = { Text(stringResource(R.string.locator)) }, singleLine = true,
                            modifier = Modifier.weight(1f), isError = grid.isNotEmpty() && Maidenhead.toLatLon(grid) == null,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        )
                        Button(onClick = {
                            Maidenhead.toLatLon(grid)?.let { (la, lo) ->
                                lat = "%.5f".format(java.util.Locale.ROOT, la); lon = "%.5f".format(java.util.Locale.ROOT, lo)
                                vm.updateSettings { it.copy(latDeg = la, lonDeg = lo) }
                            }
                        }, enabled = Maidenhead.toLatLon(grid) != null) { Text(stringResource(R.string.use_locator)) }
                    }
                }
            }
            Panel {
                Text(stringResource(R.string.rec_settings), style = MaterialTheme.typography.titleMedium)
                SwitchRow(stringResource(R.string.rec_each_pass), s.recordEachPass) { v -> vm.updateSettings { it.copy(recordEachPass = v) } }
                SwitchRow(stringResource(R.string.rec_with_video), s.recordVideo) { v -> vm.updateSettings { it.copy(recordVideo = v) } }
                Text(stringResource(R.string.rec_settings_help), color = TextDim, fontSize = 12.sp)
            }
            Panel {
                Text(stringResource(R.string.station_title), style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    rig, { rig = it.trim(); vm.updateSettings { st -> st.copy(rigAddress = rig) } },
                    label = { Text(stringResource(R.string.station_rig_address)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("192.168.0.10:4532") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                OutlinedTextField(
                    rotor, { rotor = it.trim(); vm.updateSettings { st -> st.copy(rotorAddress = rotor) } },
                    label = { Text(stringResource(R.string.station_rotor_address)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("192.168.0.10:4533") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                Text(stringResource(R.string.station_settings_help), color = TextDim, fontSize = 12.sp)
            }
            Panel {
                Text(stringResource(R.string.passes_settings), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.min_elevation, s.minElevationDeg.roundToInt()))
                Slider(s.minElevationDeg.toFloat(), { v -> vm.updateSettings { it.copy(minElevationDeg = v.roundToInt().toDouble()) } }, valueRange = 0f..45f)
                SwitchRow(stringResource(R.string.hide_not_heard), s.hideNotHeard) { v -> vm.updateSettings { it.copy(hideNotHeard = v) } }
                Text(stringResource(R.string.hide_not_heard_help), color = TextDim, fontSize = 12.sp)
            }
            Panel {
                Text(stringResource(R.string.alarms), style = MaterialTheme.typography.titleMedium)
                SwitchRow(stringResource(R.string.alarms_enabled), s.alarmsEnabled) { v -> vm.updateSettings { it.copy(alarmsEnabled = v) } }
                Text(stringResource(R.string.alarm_minutes, s.alarmMinutesBefore))
                Slider(s.alarmMinutesBefore.toFloat(), { v -> vm.updateSettings { it.copy(alarmMinutesBefore = v.roundToInt()) } }, valueRange = 1f..30f)
                Text(stringResource(R.string.alarm_min_el, s.alarmMinElevationDeg.roundToInt()))
                Slider(s.alarmMinElevationDeg.toFloat(), { v -> vm.updateSettings { it.copy(alarmMinElevationDeg = v.roundToInt().toDouble()) } }, valueRange = 0f..60f)
                if (Build.VERSION.SDK_INT >= 31) {
                    val am = context.getSystemService(android.app.AlarmManager::class.java)
                    if (!am.canScheduleExactAlarms()) {
                        Text(stringResource(R.string.exact_alarm_hint), color = TextDim, fontSize = 13.sp)
                        OutlinedButton(onClick = {
                            context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:" + context.packageName)))
                        }) { Text(stringResource(R.string.allow_exact_alarms)) }
                    }
                }
            }
            Panel {
                Text(stringResource(R.string.logbooks), style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    qrz, { qrz = it.trim(); vm.updateSettings { st -> st.copy(qrzApiKey = qrz) } },
                    label = { Text(stringResource(R.string.qrz_api_key)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = PasswordVisualTransformation(),
                )
                Text(stringResource(R.string.qrz_key_help), color = TextDim, fontSize = 12.sp)
            }
            Panel {
                Text(stringResource(R.string.data), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.data_status, tles.size,
                        if (last > 0) DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(last)) else "—"),
                    color = TextDim, fontSize = 13.sp,
                )
                Button(onClick = { vm.refresh() }, enabled = !refreshing) { Text(stringResource(R.string.update_data)) }
                Text(stringResource(R.string.data_sources), color = TextDim, fontSize = 12.sp)
            }
            Panel {
                Text(stringResource(R.string.about), style = MaterialTheme.typography.titleMedium)
                Text(versionWithDate("PT2VHF Sat Tool for Android ", 11.sp), fontSize = 13.sp)
                Text(stringResource(R.string.about_text), color = TextDim, fontSize = 12.sp)
                Text(stringResource(R.string.amsat_credit), color = TextDim, fontSize = 12.sp)
                OutlinedButton(onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://status.amsat.org")))
                }) { Text("status.amsat.org") }
                OutlinedButton(onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(WEBSITE_URL)))
                }) { Text(WEBSITE_LABEL) }
                if (Build.VERSION.SDK_INT >= 33) {
                    OutlinedButton(onClick = {
                        context.startActivity(Intent(Settings.ACTION_APP_LOCALE_SETTINGS, android.net.Uri.parse("package:" + context.packageName)))
                    }) { Text(stringResource(R.string.language)) }
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, onChange)
    }
}

@Composable
private fun NumField(label: String, value: String, modifier: Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, onChange, label = { Text(label) }, singleLine = true, modifier = modifier,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}
