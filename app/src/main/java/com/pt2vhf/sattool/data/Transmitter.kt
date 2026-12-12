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
