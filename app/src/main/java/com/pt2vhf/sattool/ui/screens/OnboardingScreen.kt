package com.pt2vhf.sattool.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pt2vhf.sattool.R
import com.pt2vhf.sattool.ui.theme.Amber
import com.pt2vhf.sattool.ui.theme.Mono
import com.pt2vhf.sattool.ui.theme.TextDim

/** Amateur radio callsign, optionally with a portable prefix/suffix (e.g. PT2VHF, PY2ABC/P, CT/PT2VHF). */
private val CALLSIGN = Regex("^([A-Z0-9]{1,4}/)?[A-Z0-9]{1,3}[0-9][A-Z0-9]{0,3}[A-Z](/[A-Z0-9]{1,4})?$")

fun isValidCallsign(s: String): Boolean = CALLSIGN.matches(s.trim().uppercase())

private val EMAIL = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}$")

fun isValidEmail(s: String): Boolean = s.trim().length <= 254 && EMAIL.matches(s.trim())

/** First-launch screen: the app is only usable after the operator enters a valid callsign and e-mail. */
@Composable
fun OnboardingScreen(initialCall: String = "", onDone: (call: String, email: String) -> Unit) {
    var call by rememberSaveable { mutableStateOf(initialCall) }
    var email by rememberSaveable { mutableStateOf("") }
    var touched by rememberSaveable { mutableStateOf(false) }
    val validCall = isValidCallsign(call)
    val validEmail = isValidEmail(email)
    val submit = { touched = true; if (validCall && validEmail) onDone(call.trim().uppercase(), email.trim().lowercase()) }

    Column(
        Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Text(stringResource(R.string.app_name), fontFamily = Mono, color = Amber, fontSize = 28.sp)
        Text(WEBSITE_LABEL, color = TextDim)
        Text(stringResource(R.string.onboarding_title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.onboarding_text), color = TextDim)
        OutlinedTextField(
            value = call,
            onValueChange = { call = it.uppercase().replace(" ", "") },
            label = { Text(stringResource(R.string.my_callsign)) },
            placeholder = { Text("PY2ABC") },
            singleLine = true,
            isError = touched && !validCall,
            supportingText = { if (touched && !validCall) Text(stringResource(R.string.callsign_invalid)) },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Next),
            textStyle = MaterialTheme.typography.titleLarge.copy(fontFamily = Mono),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = email,
            onValueChange = { email = it.replace(" ", "") },
            label = { Text(stringResource(R.string.my_email)) },
            placeholder = { Text("py2abc@example.com") },
            singleLine = true,
            isError = touched && !validEmail,
            supportingText = {
                Text(stringResource(if (touched && !validEmail) R.string.email_invalid else R.string.email_help))
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = { submit() }, enabled = call.isNotBlank() && email.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.onboarding_continue))
        }
    }
}
