package com.pt2vhf.sattool.ui.components

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import com.pt2vhf.sattool.BuildConfig
import java.text.DateFormat
import java.util.Calendar

/** Build date (yyyy-MM-dd from BuildConfig) in the device's short date format, or "" if missing. */
fun buildDateText(iso: String = BuildConfig.BUILD_DATE): String {
    val parts = iso.split("-").mapNotNull { it.toIntOrNull() }
    if (parts.size != 3) return ""
    val cal = Calendar.getInstance().apply { clear(); set(parts[0], parts[1] - 1, parts[2], 12, 0) }
    return DateFormat.getDateInstance(DateFormat.SHORT).format(cal.time)
}

/** "<prefix><version> (date)" with the date in parentheses at [dateSize]. */
fun versionWithDate(prefix: String, dateSize: TextUnit, version: String = BuildConfig.VERSION_NAME): AnnotatedString =
    buildAnnotatedString {
        append(prefix)
        append(version)
        val date = buildDateText()
        if (date.isNotEmpty()) withStyle(SpanStyle(fontSize = dateSize)) { append(" ($date)") }
    }
