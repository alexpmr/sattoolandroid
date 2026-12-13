package com.pt2vhf.sattool.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A radio transmitter/transponder as published by the SatNOGS DB API. */
@Serializable
data class Transmitter(
    val uuid: String = "",
    val description: String = "",
    val alive: Boolean = true,
    val type: String = "",
    @SerialName("uplink_low") val uplinkLow: Long? = null,
    @SerialName("uplink_high") val uplinkHigh: Long? = null,
    @SerialName("downlink_low") val downlinkLow: Long? = null,
    @SerialName("downlink_high") val downlinkHigh: Long? = null,
    val mode: String? = null,
    val invert: Boolean = false,
    val baud: Double? = null,
    @SerialName("norad_cat_id") val noradCatId: Int? = null,
    val status: String = "",
) {
    val isTransponder: Boolean get() = downlinkHigh != null && uplinkLow != null
    /** Higher = more useful for a voice/amateur operator; used to pick the default mode. */
    val amateurScore: Int get() {
        val text = (description + " " + (mode ?: "")).lowercase()
        var sc = 0
        if (uplinkLow != null) sc += 10
        if (isTransponder) sc += 6
        if (Regex("repeater|repetidor|voice|voz|transponder|linear").containsMatchIn(text)) sc += 12
        val m = (mode ?: "").uppercase()
        if (m == "FM" || m == "SSB" || m == "USB" || m == "LSB" || m == "CW") sc += 5
        if (Regex("gmsk|bpsk|qpsk|gfsk|fsk|lora|telemetry|beacon|afsk|bpsk|ax\\.?25|dstar|dvb").containsMatchIn(text)) sc -= 4
        if (isSstv) sc += 1
        val dl = (downlinkLow ?: 0L) / 1e6
        if (dl in 144.0..146.0 || dl in 435.0..438.0) sc += 3
        if (type.equals("Transceiver", true) || type.equals("Transponder", true)) sc += 2
        return sc
    }

    val isSstv: Boolean get() = (mode ?: "").contains("SSTV", true) || description.contains("SSTV", true)
}

/** The transmitter chosen by the user for this satellite, or the best amateur default. */
fun List<Transmitter>.selectFor(selectedUuid: String?): Transmitter? =
    firstOrNull { it.uuid == selectedUuid } ?: maxByOrNull { it.amateurScore }

/** Operating-mode families used to filter satellites (derived from SatNOGS transmitter modes). */
enum class ModeClass { FM, LINEAR, CW, APRS, DIGITAL, SSTV }

private val APRS_RE = Regex("aprs|digipeater|digi-peater|packet", RegexOption.IGNORE_CASE)

/** Mode families of this transmitter; empty when SatNOGS gives no mode. */
val Transmitter.modeClasses: Set<ModeClass>
    get() {
        val m = (mode ?: "").trim().uppercase()
        val out = mutableSetOf<ModeClass>()
        if (isSstv) out += ModeClass.SSTV
        if (APRS_RE.containsMatchIn(description) || (m.startsWith("AFSK") && uplinkLow != null)) out += ModeClass.APRS
        when {
            m == "USB" || m == "LSB" || m == "SSB" || m.startsWith("SSB") -> out += ModeClass.LINEAR
            m == "CW" -> out += ModeClass.CW
            m == "FM" || m == "FMN" || m == "NFM" -> if (ModeClass.SSTV !in out && ModeClass.APRS !in out) out += ModeClass.FM
            m.isEmpty() || m == "AM" || m == "UNKNOWN" -> {}
            m.startsWith("AFSK") && ModeClass.APRS in out -> {}
            !isSstv -> out += ModeClass.DIGITAL
        }
        // A transponder that passes a band through is linear whatever mode its entry names.
        if (isTransponder && (type.equals("Transponder", true) || Regex("linear|transponder", RegexOption.IGNORE_CASE).containsMatchIn(description))) {
            out += ModeClass.LINEAR
        }
        return out
    }

/** True when any active transmitter in the list is in [mode]. */
fun List<Transmitter>.hasMode(mode: ModeClass): Boolean = any { it.alive && mode in it.modeClasses }
