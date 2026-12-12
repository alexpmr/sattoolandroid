package com.pt2vhf.sattool.data

import android.content.Context
import com.pt2vhf.sattool.core.Tle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Orbital elements (CelesTrak) and transmitter data (SatNOGS DB), cached on disk.
 */
class SatRepository(private val context: Context, private val settings: SettingsStore) {
    private val tleFile = File(context.filesDir, "tle.txt")
    private val txFile = File(context.filesDir, "transmitters.json")
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    private val _tles = MutableStateFlow<List<Tle>>(emptyList())
    val tles: StateFlow<List<Tle>> = _tles.asStateFlow()

    private val _transmitters = MutableStateFlow<Map<Int, List<Transmitter>>>(emptyMap())
    val transmitters: StateFlow<Map<Int, List<Transmitter>>> = _transmitters.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    suspend fun loadCache() = withContext(Dispatchers.IO) {
        if (tleFile.exists()) _tles.value = parseTles(tleFile.readText())
        if (txFile.exists()) runCatching { _transmitters.value = parseTransmitters(txFile.readText()) }
    }

    val hasData: Boolean get() = _tles.value.isNotEmpty()

    /** Downloads fresh data. Returns null on success or an error message. */
    suspend fun refresh(): String? = withContext(Dispatchers.IO) {
        _refreshing.value = true
        try {
            val sb = StringBuilder()
            var lastError: String? = null
            for (group in TLE_GROUPS) {
                try {
                    sb.append(httpGet("https://celestrak.org/NORAD/elements/gp.php?GROUP=$group&FORMAT=tle")).append('\n')
                } catch (e: Exception) {
                    lastError = e.message ?: e.javaClass.simpleName
                }
            }
            val parsed = parseTles(sb.toString())
            if (parsed.isNotEmpty()) {
                tleFile.writeText(sb.toString())
                _tles.value = parsed
                settings.setLastTleUpdate(System.currentTimeMillis())
            }
            try {
                val tx = httpGet("https://db.satnogs.org/api/transmitters/?format=json")
                val map = parseTransmitters(tx)
                if (map.isNotEmpty()) {
                    txFile.writeText(tx)
                    _transmitters.value = map
                }
            } catch (e: Exception) {
                lastError = lastError ?: (e.message ?: e.javaClass.simpleName)
            }
            if (parsed.isEmpty()) lastError ?: "No data" else null
        } finally {
            _refreshing.value = false
        }
    }

    private fun parseTles(text: String): List<Tle> =
        Tle.parseMany(text).distinctBy { it.catalogNumber }.sortedBy { it.name }

    private fun parseTransmitters(text: String): Map<Int, List<Transmitter>> =
        json.decodeFromString<List<Transmitter>>(text)
            .filter { it.noradCatId != null && it.alive && it.status != "invalid" }
            .groupBy { it.noradCatId!! }

    private fun httpGet(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.setRequestProperty("User-Agent", "PT2VHF-SatTool-Android/1.0")
        try {
            val code = conn.responseCode
            if (code != 200) throw RuntimeException("HTTP $code")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        val TLE_GROUPS = listOf("amateur", "stations", "weather", "cubesat")
    }
}
