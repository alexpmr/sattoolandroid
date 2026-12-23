package com.pt2vhf.sattool.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

/**
 * Registers the station with www.pt2vhf.com, as the other PT2VHF apps do:
 * - callsign: `update.php?product=sat-android&call=…` once a day (public map of stations by country);
 * - callsign + e-mail: `POST register.php`, private on the site, sent again only when either one changes.
 * Every failure is silent and retried on the next launch; the app never depends on the site.
 */
object SiteRegistry {
    private const val BASE = "https://www.pt2vhf.com"
    private const val PRODUCT = "sat-android"
    private const val USER_AGENT = "PT2VHF-SatTool-Android/1.0"

    suspend fun sync(store: SettingsStore, s: AppSettings) = withContext(Dispatchers.IO) {
        val call = s.callsign.trim().uppercase()
        if (call.isEmpty()) return@withContext
        val today = LocalDate.now(ZoneOffset.UTC).toString()
        val seen = "$call|$today"
        if (store.siteSeenDay() != seen && checkIn(call)) store.setSiteSeenDay(seen)

        val email = s.email.trim().lowercase()
        if (email.isEmpty()) return@withContext
        val key = "$call|$email"
        if (store.siteRegistered() != key && register(call, email)) store.setSiteRegistered(key)
    }

    /** Any HTTP answer counts: the site records the callsign before choosing the reply. */
    private fun checkIn(call: String): Boolean = try {
        val conn = URL("$BASE/update.php?product=$PRODUCT&call=${enc(call)}").openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 20_000
        conn.setRequestProperty("User-Agent", USER_AGENT)
        val code = conn.responseCode
        conn.disconnect()
        code in 200..499
    } catch (e: Exception) {
        false
    }

    private fun register(call: String, email: String): Boolean = try {
        val body = "product=$PRODUCT&call=${enc(call)}&email=${enc(email)}&lang=${enc(Locale.getDefault().language)}"
        val conn = URL("$BASE/register.php").openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.connectTimeout = 15_000
        conn.readTimeout = 20_000
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        conn.setRequestProperty("Accept", "application/json")
        conn.setRequestProperty("User-Agent", USER_AGENT)
        conn.outputStream.use { it.write(body.toByteArray()) }
        val code = conn.responseCode
        conn.disconnect()
        // 400 = the site refused these values; retrying the same pair would never succeed.
        code == 200 || code == 400
    } catch (e: Exception) {
        false
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}
