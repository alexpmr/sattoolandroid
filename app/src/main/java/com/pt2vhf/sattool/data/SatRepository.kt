package com.pt2vhf.sattool.data

import android.content.Context
import com.pt2vhf.sattool.core.Omm
import com.pt2vhf.sattool.core.Tle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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

    /** NORAD id -> CelesTrak groups it was listed in (see [TLE_GROUPS]). */
    private val _categories = MutableStateFlow<Map<Int, Set<String>>>(emptyMap())
    val categories: StateFlow<Map<Int, Set<String>>> = _categories.asStateFlow()

    private val _transmitters = MutableStateFlow<Map<Int, List<Transmitter>>>(emptyMap())
    val transmitters: StateFlow<Map<Int, List<Transmitter>>> = _transmitters.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    suspend fun loadCache() = withContext(Dispatchers.IO) {
        if (tleFile.exists()) applyTles(tleFile.readText())
        if (txFile.exists()) runCatching { downloadedTx = parseTransmitters(txFile.readText()) }
        loadManual()
        publish()
    }

    val hasData: Boolean get() = downloadedTles.isNotEmpty()

    // ---- downloaded data and manual entries, merged into the public flows by publish()
    private var downloadedTles: List<Tle> = emptyList()
    private var downloadedCats: Map<Int, Set<String>> = emptyMap()
    private var downloadedTx: Map<Int, List<Transmitter>> = emptyMap()
    private val manualFile = File(context.filesDir, "manual_sats.json")
    private val _manual = MutableStateFlow<List<ManualSat>>(emptyList())
    val manual: StateFlow<List<ManualSat>> = _manual.asStateFlow()

    private fun loadManual() {
        if (manualFile.exists()) runCatching { _manual.value = json.decodeFromString<List<ManualSat>>(manualFile.readText()) }
    }

    @Synchronized
    private fun publish() {
        val man = _manual.value.mapNotNull { m -> m.toTle()?.let { m to it } }
        val manIds = man.map { it.second.catalogNumber }.toSet()
        _tles.value = (downloadedTles.filter { it.catalogNumber !in manIds } + man.map { it.second }).sortedBy { it.name }
        val cats = downloadedCats.toMutableMap()
        man.forEach { (_, t) -> cats[t.catalogNumber] = (cats[t.catalogNumber].orEmpty() + MANUAL_GROUP) }
        _categories.value = cats
        val tx = downloadedTx.toMutableMap()
        man.forEach { (m, t) -> m.transmitter(t.catalogNumber)?.let { tx[t.catalogNumber] = listOf(it) + tx[t.catalogNumber].orEmpty() } }
        _transmitters.value = tx
    }

    /** Adds or replaces (same NORAD id) a manually entered satellite. */
    suspend fun saveManual(m: ManualSat) = withContext(Dispatchers.IO) {
        val id = m.toTle()?.catalogNumber ?: return@withContext
        _manual.value = _manual.value.filter { it.toTle()?.catalogNumber != id } + m
        manualFile.writeText(json.encodeToString(kotlinx.serialization.builtins.ListSerializer(ManualSat.serializer()), _manual.value))
        publish()
    }

    suspend fun deleteManual(norad: Int) = withContext(Dispatchers.IO) {
        _manual.value = _manual.value.filter { it.toTle()?.catalogNumber != norad }
        manualFile.writeText(json.encodeToString(kotlinx.serialization.builtins.ListSerializer(ManualSat.serializer()), _manual.value))
        publish()
    }

    /** Downloads fresh data. Returns null on success or an error message. */
    suspend fun refresh(): String? = withContext(Dispatchers.IO) {
        _refreshing.value = true
        try {
            val sb = StringBuilder()
            var lastError: String? = null
            val seen = HashSet<Int>()
            val groups = StringBuilder()
            for (group in TLE_GROUPS) {
                try {
                    // CSV (OMM), not FORMAT=tle: CelesTrak leaves six-digit NORAD ids (SO-131 = 101101) out of the TLE format.
                    val sats = Omm.parseCsv(httpGet("$CELESTRAK?GROUP=$group&FORMAT=csv"))
                    groups.append(GROUP_MARKER).append(group).append('\n').append(toTleText(sats))
                    sats.forEach { seen += it.catalogNumber }
                } catch (e: Exception) {
                    lastError = e.message ?: e.javaClass.simpleName
                }
            }
            // Favorites outside the groups (SO-131 is not in "amateur"): by NORAD id, before the first group marker so they
            // get no category. CelesTrak first, then the SatNOGS DB copy of the Space-Track TLE.
            if (seen.isNotEmpty()) {
                val missing = (settings.current().favorites - seen).filter { it > 0 }.sorted().take(MAX_EXTRA)
                for (norad in missing) {
                    val t = runCatching { Omm.parseCsv(httpGet("$CELESTRAK?CATNR=$norad&FORMAT=csv")).firstOrNull() }.getOrNull()
                        ?: runCatching { satnogsTle(norad) }.getOrNull()
                    if (t != null && t.catalogNumber == norad) sb.append(toTleText(listOf(t)))
                }
            }
            sb.append(groups)
            val parsed = parseTles(sb.toString())
            if (parsed.isNotEmpty()) {
                tleFile.writeText(sb.toString())
                applyTles(sb.toString())
                settings.setLastTleUpdate(System.currentTimeMillis())
            }
            try {
                val tx = httpGet("https://db.satnogs.org/api/transmitters/?format=json")
                val map = parseTransmitters(tx)
                if (map.isNotEmpty()) {
                    txFile.writeText(tx)
                    downloadedTx = map
                    publish()
                }
            } catch (e: Exception) {
                lastError = lastError ?: (e.message ?: e.javaClass.simpleName)
            }
            if (parsed.isEmpty()) lastError ?: "No data" else null
        } finally {
            _refreshing.value = false
        }
    }

    /** Parses a cache file whose sections start with [GROUP_MARKER] lines. */
    private fun applyTles(text: String) {
        val cats = HashMap<Int, MutableSet<String>>()
        var group: String? = null
        val section = StringBuilder()
        fun flush() {
            val g = group
            if (g != null) Tle.parseMany(section.toString()).forEach { cats.getOrPut(it.catalogNumber) { mutableSetOf() }.add(g) }
            section.setLength(0)
        }
        for (line in text.lineSequence()) {
            if (line.startsWith(GROUP_MARKER)) {
                flush()
                group = line.removePrefix(GROUP_MARKER).trim()
            } else section.append(line).append('\n')
        }
        flush()
        downloadedCats = cats
        downloadedTles = parseTles(text)
        publish()
    }

    private fun parseTles(text: String): List<Tle> =
        Tle.parseMany(text).distinctBy { it.catalogNumber }.sortedBy { it.name }

    private fun toTleText(sats: List<Tle>): String =
        sats.joinToString("") { "${it.name}\n${it.line1}\n${it.line2}\n" }

    /** Latest TLE of one NORAD id in the SatNOGS DB (copied from Space-Track, Alpha-5 ids included). */
    private fun satnogsTle(norad: Int): Tle? {
        val rows = json.parseToJsonElement(httpGet("https://db.satnogs.org/api/tle/?format=json&norad_cat_id=$norad")).jsonArray
        return rows.firstNotNullOfOrNull { row ->
            val o = row.jsonObject
            fun f(k: String) = o[k]?.jsonPrimitive?.contentOrNull.orEmpty()
            Tle.parseMany(f("tle0") + "\n" + f("tle1") + "\n" + f("tle2")).firstOrNull()
        }
    }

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
        /** CelesTrak groups downloaded, in the order shown as categories. */
        val TLE_GROUPS = listOf("amateur", "stations", "visual", "weather", "cubesat", "science")
        private const val GROUP_MARKER = "# GROUP "
        private const val CELESTRAK = "https://celestrak.org/NORAD/elements/gp.php"
        /** Cap on per-NORAD requests for favorites outside the groups, to stay polite with CelesTrak. */
        private const val MAX_EXTRA = 20
        const val MANUAL_GROUP = "manual"
    }
}
