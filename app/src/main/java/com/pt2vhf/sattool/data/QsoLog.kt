package com.pt2vhf.sattool.data

import android.content.Context
import com.pt2vhf.sattool.core.Qso
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
private data class QsoJson(
    val id: Long,
    val timeMillis: Long,
    val callsign: String,
    val mode: String,
    val satName: String,
    val txFreqHz: Long? = null,
    val rxFreqHz: Long? = null,
    val rstSent: String = "59",
    val rstRcvd: String = "59",
    val gridsquare: String = "",
    val myGridsquare: String = "",
    val comment: String = "",
)

/** Local contact log persisted as JSON in app storage. */
class QsoLog(context: Context) {
    private val file = File(context.filesDir, "qso_log.json")
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }
    private val _qsos = MutableStateFlow<List<Qso>>(emptyList())
    val qsos: StateFlow<List<Qso>> = _qsos.asStateFlow()

    suspend fun load() = withContext(Dispatchers.IO) {
        if (file.exists()) {
            runCatching {
                val list = json.decodeFromString<List<QsoJson>>(file.readText())
                _qsos.value = list.map { it.toQso() }.sortedByDescending { it.timeMillis }
            }
        }
    }

    suspend fun add(q: Qso) = save((_qsos.value + q).sortedByDescending { it.timeMillis })

    suspend fun delete(id: Long) = save(_qsos.value.filterNot { it.id == id })

    private suspend fun save(list: List<Qso>) = withContext(Dispatchers.IO) {
        _qsos.value = list
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.encodeToString(list.map { it.toJson() }))
        tmp.renameTo(file)
    }

    private fun QsoJson.toQso() = Qso(id, timeMillis, callsign, mode, satName, txFreqHz, rxFreqHz, rstSent, rstRcvd, gridsquare, myGridsquare, comment)
    private fun Qso.toJson() = QsoJson(id, timeMillis, callsign, mode, satName, bandFreqHz, bandRxFreqHz, rstSent, rstRcvd, gridsquare, myGridsquare, comment)
}
