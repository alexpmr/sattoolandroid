package com.pt2vhf.sattool.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

/** Where the RTL-SDR receiver gets its IQ. */
enum class SdrSource { USB, RTL_TCP, DEMO }

/** Pointing reference axis for the az/el aiming aid. */
enum class AimAxis { CAMERA_BACK, PHONE_TOP }

data class AppSettings(
    val callsign: String = "",
    /** Operator's e-mail, asked on first launch and sent with the callsign to www.pt2vhf.com (never public). */
    val email: String = "",
    val useGps: Boolean = true,
    val latDeg: Double = -15.7939,   // Brasília (PT2) as a sensible default
    val lonDeg: Double = -47.8828,
    val altM: Double = 1100.0,
    val minElevationDeg: Double = 5.0,
    val alarmsEnabled: Boolean = true,
    val alarmMinutesBefore: Int = 5,
    val alarmMinElevationDeg: Double = 15.0,
    val favorites: Set<Int> = DEFAULT_FAVORITES,
    val aimAxis: AimAxis = AimAxis.CAMERA_BACK,
    val qrzApiKey: String = "",
    /** Chosen transmitter (SatNOGS uuid) per NORAD id. */
    val selectedTx: Map<Int, String> = emptyMap(),
    /** Hide passes (and skip alarms) of satellites AMSAT lists only as "Not Heard" in the last 24 h. Off by default. */
    val hideNotHeard: Boolean = false,
    val sdrSource: SdrSource = SdrSource.USB,
    val sdrHost: String = "",
    val sdrPort: Int = 1234,
    /** Tuner gain in tenths of a dB; null = tuner AGC. */
    val sdrGainTenthsDb: Int? = null,
    val sdrPpm: Int = 0,
    val sdrBiasTee: Boolean = false,
    val sdrVolume: Float = 0.7f,
) {
    companion object {
        /** ISS, SO-50, AO-7, RS-44, AO-27, IO-117 (GreenCube), PO-101 (Diwata-2) */
        val DEFAULT_FAVORITES = setOf(25544, 27607, 7530, 44909, 22825, 53106, 43678)
    }
}

class SettingsStore(private val context: Context) {
    private object K {
        val callsign = stringPreferencesKey("callsign")
        val email = stringPreferencesKey("email")
        val siteRegistered = stringPreferencesKey("site_registered")
        val siteSeenDay = stringPreferencesKey("site_seen_day")
        val useGps = booleanPreferencesKey("use_gps")
        val lat = doublePreferencesKey("lat")
        val lon = doublePreferencesKey("lon")
        val alt = doublePreferencesKey("alt")
        val minEl = doublePreferencesKey("min_el")
        val alarms = booleanPreferencesKey("alarms")
        val alarmMin = intPreferencesKey("alarm_min")
        val alarmMinEl = doublePreferencesKey("alarm_min_el")
        val favorites = stringSetPreferencesKey("favorites")
        val aimAxis = stringPreferencesKey("aim_axis")
        val qrzKey = stringPreferencesKey("qrz_key")
        val selectedTx = stringSetPreferencesKey("selected_tx")
        val lastTleUpdate = longPreferencesKey("last_tle_update")
        val hideNotHeard = booleanPreferencesKey("hide_not_heard")
        val sdrSource = stringPreferencesKey("sdr_source")
        val sdrHost = stringPreferencesKey("sdr_host")
        val sdrPort = intPreferencesKey("sdr_port")
        val sdrGain = intPreferencesKey("sdr_gain")
        val sdrPpm = intPreferencesKey("sdr_ppm")
        val sdrBiasTee = booleanPreferencesKey("sdr_bias_tee")
        val sdrVolume = doublePreferencesKey("sdr_volume")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { read(it) }
    val lastTleUpdate: Flow<Long> = context.dataStore.data.map { it[K.lastTleUpdate] ?: 0L }

    suspend fun current(): AppSettings = settings.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { p ->
            val n = transform(read(p))
            p[K.callsign] = n.callsign
            p[K.email] = n.email
            p[K.useGps] = n.useGps
            p[K.lat] = n.latDeg
            p[K.lon] = n.lonDeg
            p[K.alt] = n.altM
            p[K.minEl] = n.minElevationDeg
            p[K.alarms] = n.alarmsEnabled
            p[K.alarmMin] = n.alarmMinutesBefore
            p[K.alarmMinEl] = n.alarmMinElevationDeg
            p[K.favorites] = n.favorites.map { it.toString() }.toSet()
            p[K.aimAxis] = n.aimAxis.name
            p[K.qrzKey] = n.qrzApiKey
            p[K.selectedTx] = n.selectedTx.map { (k, v) -> "$k=$v" }.toSet()
            p[K.hideNotHeard] = n.hideNotHeard
            p[K.sdrSource] = n.sdrSource.name
            p[K.sdrHost] = n.sdrHost
            p[K.sdrPort] = n.sdrPort
            p[K.sdrGain] = n.sdrGainTenthsDb ?: -1
            p[K.sdrPpm] = n.sdrPpm
            p[K.sdrBiasTee] = n.sdrBiasTee
            p[K.sdrVolume] = n.sdrVolume.toDouble()
        }
    }

    /** "CALL|email" last accepted by the site's register.php; resent only when it changes. */
    suspend fun siteRegistered(): String = context.dataStore.data.first()[K.siteRegistered] ?: ""
    suspend fun setSiteRegistered(v: String) { context.dataStore.edit { it[K.siteRegistered] = v } }
    /** "CALL|yyyy-mm-dd" of the last callsign check-in with update.php (once a day). */
    suspend fun siteSeenDay(): String = context.dataStore.data.first()[K.siteSeenDay] ?: ""
    suspend fun setSiteSeenDay(v: String) { context.dataStore.edit { it[K.siteSeenDay] = v } }

    suspend fun setLastTleUpdate(millis: Long) {
        context.dataStore.edit { it[K.lastTleUpdate] = millis }
    }

    private fun read(p: Preferences): AppSettings {
        val d = AppSettings()
        return AppSettings(
            callsign = p[K.callsign] ?: d.callsign,
            email = p[K.email] ?: d.email,
            useGps = p[K.useGps] ?: d.useGps,
            latDeg = p[K.lat] ?: d.latDeg,
            lonDeg = p[K.lon] ?: d.lonDeg,
            altM = p[K.alt] ?: d.altM,
            minElevationDeg = p[K.minEl] ?: d.minElevationDeg,
            alarmsEnabled = p[K.alarms] ?: d.alarmsEnabled,
            alarmMinutesBefore = p[K.alarmMin] ?: d.alarmMinutesBefore,
            alarmMinElevationDeg = p[K.alarmMinEl] ?: d.alarmMinElevationDeg,
            favorites = p[K.favorites]?.mapNotNull { it.toIntOrNull() }?.toSet() ?: d.favorites,
            aimAxis = p[K.aimAxis]?.let { runCatching { AimAxis.valueOf(it) }.getOrNull() } ?: d.aimAxis,
            qrzApiKey = p[K.qrzKey] ?: d.qrzApiKey,
            selectedTx = p[K.selectedTx]?.mapNotNull {
                val i = it.indexOf('=')
                if (i > 0) it.substring(0, i).toIntOrNull()?.let { k -> k to it.substring(i + 1) } else null
            }?.toMap() ?: d.selectedTx,
            hideNotHeard = p[K.hideNotHeard] ?: d.hideNotHeard,
            sdrSource = p[K.sdrSource]?.let { runCatching { SdrSource.valueOf(it) }.getOrNull() } ?: d.sdrSource,
            sdrHost = p[K.sdrHost] ?: d.sdrHost,
            sdrPort = p[K.sdrPort] ?: d.sdrPort,
            sdrGainTenthsDb = (p[K.sdrGain] ?: -1).takeIf { it >= 0 },
            sdrPpm = p[K.sdrPpm] ?: d.sdrPpm,
            sdrBiasTee = p[K.sdrBiasTee] ?: d.sdrBiasTee,
            sdrVolume = (p[K.sdrVolume] ?: d.sdrVolume.toDouble()).toFloat(),
        )
    }
}
