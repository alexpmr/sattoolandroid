package com.pt2vhf.sattool.ui.components

import android.text.format.DateUtils
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object Fmt {
    private val dirs = arrayOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")

    fun compass(az: Double): String = dirs[(((az % 360 + 360) % 360) / 22.5 + 0.5).toInt() % 16]

    fun deg(v: Double, decimals: Int = 1): String = String.format(Locale.ROOT, "%.${decimals}f°", v)

    fun time(millis: Long): String = DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(millis))
    fun shortTime(millis: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(millis))

    fun dayLabel(millis: Long): String =
        if (DateUtils.isToday(millis)) "" else DateFormat.getDateInstance(DateFormat.SHORT).format(Date(millis))

    /** "mm:ss" or "h:mm:ss" */
    fun countdown(ms: Long): String {
        val s = abs(ms) / 1000
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, sec) else String.format(Locale.ROOT, "%02d:%02d", m, sec)
    }

    fun duration(ms: Long): String {
        val s = ms / 1000
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
    }

    fun km(v: Double): String = String.format(Locale.ROOT, "%,.0f km", v)
    fun kmS(v: Double): String = String.format(Locale.ROOT, "%+.3f km/s", v)
    fun latLon(lat: Double, lon: Double): String =
        String.format(Locale.ROOT, "%.3f°%s %.3f°%s", abs(lat), if (lat >= 0) "N" else "S", abs(lon), if (lon >= 0) "E" else "W")

    fun roundDeg(v: Double): String = "${v.roundToInt()}°"

    /** Short age: "5 min", "2 h", "3 d" (under a minute shows "1 min"). */
    fun ago(ms: Long): String {
        val m = (ms.coerceAtLeast(0) / 60_000).coerceAtLeast(1)
        return when {
            m < 60 -> "$m min"
            m < 48 * 60 -> "${m / 60} h"
            else -> "${m / 1440} d"
        }
    }
}
