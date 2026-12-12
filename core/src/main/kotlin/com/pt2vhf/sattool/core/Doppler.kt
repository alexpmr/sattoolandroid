package com.pt2vhf.sattool.core

object Doppler {
    const val C_KM_S = 299_792.458

    /** Frequency heard on the ground for a satellite transmitting [freqHz]. */
    fun downlinkHz(freqHz: Long, rangeRateKmS: Double): Long =
        Math.round(freqHz * (1.0 - rangeRateKmS / C_KM_S))

    /** Frequency to transmit on the ground so the satellite receives [freqHz]. */
    fun uplinkHz(freqHz: Long, rangeRateKmS: Double): Long =
        Math.round(freqHz / (1.0 - rangeRateKmS / C_KM_S))

    /** Doppler shift in Hz (received minus nominal) for a downlink. */
    fun shiftHz(freqHz: Long, rangeRateKmS: Double): Long = downlinkHz(freqHz, rangeRateKmS) - freqHz

    /**
     * For a linear (inverting or not) transponder: given the downlink frequency the operator wants to hear,
     * returns the uplink frequency to transmit, both Doppler corrected.
     */
    fun linearUplinkFor(
        desiredDownlinkOnSatHz: Long,
        downLowHz: Long, downHighHz: Long,
        upLowHz: Long, upHighHz: Long,
        inverting: Boolean,
    ): Long {
        val offset = desiredDownlinkOnSatHz - downLowHz
        return if (inverting) upHighHz - offset else upLowHz + offset
    }

    fun formatMHz(hz: Long): String {
        val mhz = hz / 1_000_000
        val rest = hz % 1_000_000
        val s = String.format(java.util.Locale.ROOT, "%d.%06d", mhz, rest)
        return s.substring(0, s.length - 3) + "." + s.substring(s.length - 3)
    }
}
