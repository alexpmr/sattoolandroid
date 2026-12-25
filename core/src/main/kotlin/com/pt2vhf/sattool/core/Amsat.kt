package com.pt2vhf.sattool.core

import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.format.DateTimeFormatter

/**
 * AMSAT satellite status (https://status.amsat.org), as served from the cached copy at
 * www.pt2vhf.com/amsat-status.php. One entry per AMSAT satellite+mode ("RS-44_[V/u]").
 * Data: CC BY 4.0, "Satellite status data: AMSAT, https://status.amsat.org".
 */
data class AmsatEntry(
    /** AMSAT API name, e.g. "AO-7_[U/v]"; also the name used to submit a report. */
    val name: String,
    val display: String,
    val norad: Int?,
    /** Normalized name keys (see [Amsat.key]), used when [norad] is unknown. */
    val keys: List<String>,
    /** Mode inside the brackets, e.g. "U/v", "FM", "UHF Digi". */
    val mode: String,
    /** Status of the most recent report in the window, or null when there were no reports. */
    val status: AmsatState?,
    val lastMillis: Long?,
    val counts: Map<AmsatState, Int> = emptyMap(),
    /** Last "Heard" or "Crew Active" report in the last 30 days (null = none, or the site has no 30-day data). */
    val lastInUseMillis: Long? = null,
)

enum class AmsatState(val apiValue: String) {
    HEARD("Heard"),
    TELEMETRY_ONLY("Telemetry Only"),
    NOT_HEARD("Not Heard"),
    CREW_ACTIVE("Crew Active");

    companion object {
        fun fromApi(v: String?): AmsatState? = values().firstOrNull { it.apiValue.equals(v, ignoreCase = true) }
    }
}

/** What a pass shows: the chosen status (null = in AMSAT's list, but no reports) and its age. */
data class AmsatBadge(val state: AmsatState?, val lastMillis: Long?, val entry: AmsatEntry)

object Amsat {
    const val ATTRIBUTION = "Satellite status data: AMSAT, https://status.amsat.org"
    const val IN_USE_WINDOW_MILLIS = 30L * 24 * 3_600_000L

    /** Most recent "Heard"/"Crew Active" report among the satellite's modes in the last 30 days. */
    fun lastInUse(entries: List<AmsatEntry>): Long? = entries.mapNotNull { it.lastInUseMillis }.maxOrNull()

    /** Same normalization AMSAT uses to match names: no punctuation/spaces, no leading zeros, upper case. */
    fun key(name: String): String =
        name.uppercase().replace(Regex("[^A-Z0-9]"), "")
            .replace(Regex("[0-9]+")) { m -> m.value.trimStart('0').ifEmpty { "0" } }

    /** Keys of a CelesTrak/TLE name: "ISS (ZARYA)" -> ISSZARYA, ISS, ZARYA; "RS-44 & BREEZE-KM R/B" -> ..., RS44. */
    fun tleKeys(name: String): Set<String> {
        val out = linkedSetOf(key(name))
        Regex("\\(([^)]*)\\)").findAll(name).forEach { out += key(it.groupValues[1]) }
        out += key(name.substringBefore('(').substringBefore('&').substringBefore('/'))
        return out.filter { it.isNotEmpty() }.toSet()
    }

    /** AMSAT entries for one satellite: by NORAD, or by name when AMSAT has no NORAD for that entry. */
    fun entriesFor(norad: Int, tleName: String, all: List<AmsatEntry>): List<AmsatEntry> {
        val byId = all.filter { it.norad == norad }
        if (byId.isNotEmpty()) return byId
        val keys = tleKeys(tleName)
        return all.filter { it.norad == null && it.keys.any { k -> k in keys } }
    }

    /** Words that tie an AMSAT mode to the app's selected transmitter (description + mode). */
    private fun modeMatches(amsatMode: String, txText: String): Boolean {
        val m = amsatMode.lowercase()
        val t = txText.lowercase()
        return when {
            m == "crew" -> false
            m.contains("sstv") -> t.contains("sstv")
            m.contains("ssdv") -> t.contains("ssdv")
            m.contains("digi") || m.contains("aprs") -> Regex("aprs|digi|packet|afsk").containsMatchIn(t)
            m.contains("datv") || m.contains("dvb") -> Regex("datv|dvb").containsMatchIn(t)
            m == "fm" -> Regex("\\bfm\\b|repeater|repetidor|voice|voz").containsMatchIn(t) && !t.contains("sstv")
            m.contains("/") -> Regex("linear|transponder|ssb|usb|lsb|cw").containsMatchIn(t)
            m.contains("tlm") || m.contains("telemetry") -> Regex("telemetry|beacon|tlm").containsMatchIn(t)
            else -> t.contains(m)
        }
    }

    private val PRIORITY = listOf(AmsatState.CREW_ACTIVE, AmsatState.HEARD, AmsatState.TELEMETRY_ONLY, AmsatState.NOT_HEARD)

    /**
     * Badge for a satellite. With a selected transmitter ([txText] = its description and mode), the
     * AMSAT mode that matches it wins when it has reports; otherwise the best status among the modes.
     * Null when AMSAT does not list the satellite.
     */
    fun badge(entries: List<AmsatEntry>, txText: String?): AmsatBadge? {
        if (entries.isEmpty()) return null
        val matched = if (txText.isNullOrBlank()) emptyList() else entries.filter { modeMatches(it.mode, txText) }
        val pool = matched.filter { it.status != null }.ifEmpty { entries.filter { it.status != null } }
        if (pool.isEmpty()) return AmsatBadge(null, null, matched.firstOrNull() ?: entries.first())
        val best = pool.minWith(compareBy<AmsatEntry> { PRIORITY.indexOf(it.status ?: AmsatState.NOT_HEARD) }.thenByDescending { it.lastMillis ?: 0L })
        return AmsatBadge(best.status, best.lastMillis, best)
    }

    /** True when every mode reported in the window was "Not Heard" (used by the hide/silence option). */
    fun onlyNotHeard(entries: List<AmsatEntry>): Boolean {
        val reported = entries.filter { it.status != null }
        return reported.isNotEmpty() && reported.all { e -> e.counts.keys.all { it == AmsatState.NOT_HEARD } && e.status == AmsatState.NOT_HEARD }
    }

    fun parseTime(s: String?): Long? = s?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
}

/** A report the operator chose to send after a pass (POST /reports.php). */
data class AmsatReport(
    val name: String,
    val state: AmsatState,
    val callsign: String,
    val grid: String,
    val observationMillis: Long,
) {
    fun toJson(): String {
        fun q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        val t = DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(observationMillis - observationMillis % 1000))
        return "{\"name\":${q(name)},\"report\":${q(state.apiValue)},\"callsign\":${q(callsign.trim().uppercase())}," +
            "\"grid_square\":${q(grid.trim().uppercase())},\"observation_time\":${q(t)}}"
    }
}

/** Result of a submission: ok, or the HTTP status and AMSAT's error message. */
data class AmsatSubmitResult(val ok: Boolean, val httpCode: Int, val correction: Boolean = false, val message: String? = null)

/** Sends an operator's report. Only call after the operator taps "send": AMSAT rejects background reports. */
class AmsatReportClient(
    private val baseUrl: String = "https://status.amsat.org/api/v1",
    private val userAgent: String,
) {
    fun submit(r: AmsatReport): AmsatSubmitResult {
        val conn = URL("$baseUrl/reports.php").openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", userAgent)
            conn.outputStream.use { it.write(r.toJson().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code in 200..299) AmsatSubmitResult(true, code, correction = Regex("\"correction\"\\s*:\\s*true").containsMatchIn(body))
            else AmsatSubmitResult(false, code, message = Regex("\"message\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(body)?.groupValues?.get(1))
        } catch (e: Exception) {
            AmsatSubmitResult(false, 0, message = e.message ?: e.javaClass.simpleName)
        } finally {
            conn.disconnect()
        }
    }
}
