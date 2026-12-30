package com.pt2vhf.sattool.core

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** A logged satellite contact. Frequencies in Hz. */
data class Qso(
    val id: Long,
    val timeMillis: Long,
    val callsign: String,
    val mode: String,
    val satName: String,
    val bandFreqHz: Long? = null,
    val bandRxFreqHz: Long? = null,
    val rstSent: String = "59",
    val rstRcvd: String = "59",
    val gridsquare: String = "",
    val myGridsquare: String = "",
    val comment: String = "",
)

/**
 * ADIF 3 writer. Satellite QSOs use PROP_MODE=SAT and SAT_NAME, as LoTW and QRZ.com expect.
 */
object Adif {
    private val dateFmt = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC)
    private val timeFmt = DateTimeFormatter.ofPattern("HHmmss").withZone(ZoneOffset.UTC)

    fun field(name: String, value: String): String =
        if (value.isEmpty()) "" else "<$name:${value.toByteArray(Charsets.UTF_8).size}>$value "

    fun record(q: Qso, stationCallsign: String): String {
        val t = Instant.ofEpochMilli(q.timeMillis)
        val sb = StringBuilder()
        sb.append(field("CALL", q.callsign.uppercase()))
        sb.append(field("QSO_DATE", dateFmt.format(t)))
        sb.append(field("TIME_ON", timeFmt.format(t)))
        sb.append(field("MODE", q.mode.uppercase()))
        q.bandFreqHz?.let {
            sb.append(field("FREQ", mhz(it)))
            sb.append(field("BAND", bandFor(it)))
        }
        q.bandRxFreqHz?.let {
            sb.append(field("FREQ_RX", mhz(it)))
            sb.append(field("BAND_RX", bandFor(it)))
        }
        sb.append(field("PROP_MODE", "SAT"))
        sb.append(field("SAT_NAME", q.satName.uppercase()))
        sb.append(field("RST_SENT", q.rstSent))
        sb.append(field("RST_RCVD", q.rstRcvd))
        sb.append(field("GRIDSQUARE", q.gridsquare.uppercase()))
        sb.append(field("MY_GRIDSQUARE", q.myGridsquare.uppercase()))
        sb.append(field("STATION_CALLSIGN", stationCallsign.uppercase()))
        sb.append(field("COMMENT", q.comment))
        sb.append("<EOR>\n")
        return sb.toString()
    }

    fun export(qsos: List<Qso>, stationCallsign: String, programVersion: String = "1.0"): String {
        val sb = StringBuilder()
        sb.append("PT2VHF Sat Tool for Android ADIF export\n")
        sb.append(field("ADIF_VER", "3.1.4"))
        sb.append(field("PROGRAMID", "PT2VHF Sat Tool"))
        sb.append(field("PROGRAMVERSION", programVersion))
        sb.append("<EOH>\n")
        qsos.forEach { sb.append(record(it, stationCallsign)) }
        return sb.toString()
    }

    private fun mhz(hz: Long) = String.format(java.util.Locale.ROOT, "%.6f", hz / 1e6)

    fun bandFor(hz: Long): String {
        val m = hz / 1e6
        return when {
            m in 28.0..29.7 -> "10m"
            m in 50.0..54.0 -> "6m"
            m in 144.0..148.0 -> "2m"
            m in 222.0..225.0 -> "1.25m"
            m in 420.0..450.0 -> "70cm"
            m in 902.0..928.0 -> "33cm"
            m in 1240.0..1300.0 -> "23cm"
            m in 2300.0..2450.0 -> "13cm"
            m in 3300.0..3500.0 -> "9cm"
            m in 5650.0..5925.0 -> "6cm"
            m in 10000.0..10500.0 -> "3cm"
            m in 24000.0..24250.0 -> "1.25cm"
            else -> ""
        }
    }
}

/** Maidenhead locator helpers. */
object Maidenhead {
    fun fromLatLon(lat: Double, lon: Double, precision: Int = 6): String {
        var lo = lon + 180.0
        var la = lat + 90.0
        val sb = StringBuilder()
        sb.append('A' + (lo / 20).toInt().coerceIn(0, 17))
        sb.append('A' + (la / 10).toInt().coerceIn(0, 17))
        lo %= 20.0; la %= 10.0
        sb.append('0' + (lo / 2).toInt())
        sb.append('0' + la.toInt())
        if (precision >= 6) {
            lo %= 2.0; la %= 1.0
            sb.append('a' + (lo * 12).toInt().coerceIn(0, 23))
            sb.append('a' + (la * 24).toInt().coerceIn(0, 23))
        }
        return sb.toString()
    }

    /** Centre of a 4- or 6-character locator (e.g. GH64 or GH64fe), or null when it is not one. */
    fun toLatLon(locator: String): Pair<Double, Double>? {
        val g = locator.trim().uppercase()
        if (g.length != 4 && g.length != 6) return null
        if (g[0] !in 'A'..'R' || g[1] !in 'A'..'R' || !g[2].isDigit() || !g[3].isDigit()) return null
        var lon = (g[0] - 'A') * 20.0 + (g[2] - '0') * 2.0 - 180.0
        var lat = (g[1] - 'A') * 10.0 + (g[3] - '0') * 1.0 - 90.0
        if (g.length == 6) {
            if (g[4] !in 'A'..'X' || g[5] !in 'A'..'X') return null
            lon += (g[4] - 'A') * (2.0 / 24) + 1.0 / 24
            lat += (g[5] - 'A') * (1.0 / 24) + 0.5 / 24
        } else {
            lon += 1.0
            lat += 0.5
        }
        return lat to lon
    }
}
