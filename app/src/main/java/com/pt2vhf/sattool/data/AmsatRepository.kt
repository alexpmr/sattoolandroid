package com.pt2vhf.sattool.data

import android.content.Context
import com.pt2vhf.sattool.BuildConfig
import com.pt2vhf.sattool.core.Amsat
import com.pt2vhf.sattool.core.AmsatEntry
import com.pt2vhf.sattool.core.AmsatReport
import com.pt2vhf.sattool.core.AmsatReportClient
import com.pt2vhf.sattool.core.AmsatState
import com.pt2vhf.sattool.core.AmsatSubmitResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** AMSAT status as last downloaded: entries plus when the site last read AMSAT. */
data class AmsatSnapshot(val entries: List<AmsatEntry>, val updatedMillis: Long, val fetchedMillis: Long, val has30Days: Boolean = false)

/**
 * Satellite status from AMSAT, read from the cached copy on www.pt2vhf.com (AMSAT asks apps with many
 * users not to call its API from every device). Kept on disk so the last status shows offline.
 */
class AmsatRepository(context: Context) {
    private val file = File(context.filesDir, "amsat_status.json")
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val _snapshot = MutableStateFlow<AmsatSnapshot?>(null)
    val snapshot: StateFlow<AmsatSnapshot?> = _snapshot.asStateFlow()

    @Serializable private data class Doc(val updated: String = "", @kotlinx.serialization.SerialName("hours_long") val hoursLong: Int? = null, val satellites: List<Sat> = emptyList())
    @Serializable private data class Sat(
        val name: String = "", val display: String = "", val norad: Int? = null, val keys: List<String> = emptyList(),
        val mode: String = "", val status: String? = null, val last: String? = null, val counts: Map<String, Int> = emptyMap(),
        val active30: String? = null,
    )

    private fun parse(text: String, fetched: Long): AmsatSnapshot? = runCatching {
        val d = json.decodeFromString<Doc>(text)
        val entries = d.satellites.filter { it.name.isNotEmpty() }.map { s ->
            AmsatEntry(
                s.name, s.display.ifEmpty { s.name }, s.norad, s.keys, s.mode, AmsatState.fromApi(s.status), Amsat.parseTime(s.last),
                s.counts.mapNotNull { (k, v) -> AmsatState.fromApi(k)?.let { it to v } }.toMap(),
                Amsat.parseTime(s.active30),
            )
        }
        AmsatSnapshot(entries, Amsat.parseTime(d.updated) ?: fetched, fetched, has30Days = (d.hoursLong ?: 0) >= 720)
    }.getOrNull()

    suspend fun loadCache() = withContext(Dispatchers.IO) {
        if (_snapshot.value == null && file.exists()) _snapshot.value = parse(file.readText(), file.lastModified())
    }

    /** Downloads a new copy when the one we have is older than [maxAgeMillis]. Failures keep the old copy. */
    suspend fun refreshIfOlder(maxAgeMillis: Long = 10 * 60_000L) = withContext(Dispatchers.IO) {
        loadCache()
        val now = System.currentTimeMillis()
        val cur = _snapshot.value
        if (cur != null && now - cur.fetchedMillis < maxAgeMillis) return@withContext
        runCatching {
            val conn = URL(STATUS_URL).openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("User-Agent", USER_AGENT)
            try {
                if (conn.responseCode == 200) {
                    val text = conn.inputStream.bufferedReader().use { it.readText() }
                    parse(text, now)?.let { file.writeText(text); _snapshot.value = it }
                }
            } finally { conn.disconnect() }
        }
    }

    /** Sends the operator's own report straight to AMSAT. Only after the operator taps send. */
    suspend fun submit(r: AmsatReport): AmsatSubmitResult = withContext(Dispatchers.IO) {
        AmsatReportClient(userAgent = USER_AGENT).submit(r)
    }

    companion object {
        const val STATUS_URL = "https://www.pt2vhf.com/amsat-status.php"
        val USER_AGENT = "PT2VHF-SatTool-Android/${BuildConfig.VERSION_NAME} (+https://www.pt2vhf.com/sat)"
    }
}

/** Shared rules for the pass list and the alarms. */
object AmsatRules {
    /** Older than this, the 24 h AMSAT window no longer describes "now": nothing is hidden or silenced. */
    const val MAX_AGE_FOR_HIDING = 6 * 3_600_000L

    fun entries(snap: AmsatSnapshot?, norad: Int, name: String): List<AmsatEntry> =
        snap?.let { Amsat.entriesFor(norad, name, it.entries) }.orEmpty()

    /** True when the "hide Not Heard" option should drop this satellite. */
    fun hide(enabled: Boolean, snap: AmsatSnapshot?, norad: Int, name: String, now: Long = System.currentTimeMillis()): Boolean =
        enabled && snap != null && now - snap.updatedMillis < MAX_AGE_FOR_HIDING && Amsat.onlyNotHeard(entries(snap, norad, name))

    /** Confirmed in use (Heard or Crew Active) in the last 30 days, per AMSAT. */
    fun inUse30(snap: AmsatSnapshot?, norad: Int, name: String, now: Long = System.currentTimeMillis()): Boolean =
        Amsat.lastInUse(entries(snap, norad, name))?.let { now - it <= Amsat.IN_USE_WINDOW_MILLIS } == true

    /** Text of the chosen transmitter, to match the AMSAT mode. */
    fun txText(tx: List<Transmitter>?, selectedUuid: String?): String? =
        tx?.selectFor(selectedUuid)?.let { it.description + " " + (it.mode ?: "") }
}
