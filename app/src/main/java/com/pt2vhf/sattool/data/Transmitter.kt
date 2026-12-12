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
    val isSstv: Boolean get() = (mode ?: "").contains("SSTV", true) || description.contains("SSTV", true)
}
