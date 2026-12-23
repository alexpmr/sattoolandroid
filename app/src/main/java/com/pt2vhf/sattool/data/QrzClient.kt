package com.pt2vhf.sattool.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Minimal QRZ.com Logbook API client (https://logbook.qrz.com/api).
 * Needs the logbook's API key, found in QRZ.com > Logbook > Settings.
 */
object QrzClient {
    private const val ENDPOINT = "https://logbook.qrz.com/api"

    /** Inserts one ADIF record. Returns null on success, or the error message. */
    suspend fun insert(apiKey: String, adifRecord: String): String? = withContext(Dispatchers.IO) {
        try {
            val body = "KEY=" + enc(apiKey) + "&ACTION=INSERT&ADIF=" + enc(adifRecord)
            val conn = URL(ENDPOINT).openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            conn.setRequestProperty("User-Agent", "PT2VHF-SatTool-Android/1.0")
            conn.outputStream.use { it.write(body.toByteArray()) }
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            val fields = text.split('&').mapNotNull {
                val i = it.indexOf('=')
                if (i > 0) it.substring(0, i) to URLDecoder.decode(it.substring(i + 1), "UTF-8") else null
            }.toMap()
            when (fields["RESULT"]) {
                "OK", "REPLACE" -> null
                else -> fields["REASON"] ?: text.take(200)
            }
        } catch (e: Exception) {
            e.message ?: e.javaClass.simpleName
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}
