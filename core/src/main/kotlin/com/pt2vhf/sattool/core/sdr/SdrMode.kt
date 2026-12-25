package com.pt2vhf.sattool.core.sdr

/** Audio rate of every demodulator and of the spectrum view around the channel. */
const val AUDIO_RATE = 48_000

/**
 * Demodulators for satellite downlinks. The pass band is relative to the tuned (Doppler-corrected) frequency;
 * USB and LSB grow away from the suppressed carrier, as on a transceiver.
 * Adapted from the PT2VHF SDR Tool (alexpmr/sdr-android), same author.
 */
enum class SdrMode(val label: String, val low: Int, val high: Int) {
    /** 25 kHz satellite FM repeaters and APRS/SSTV: wider than terrestrial 12.5 kHz NFM to hold the Doppler residue. */
    FM("FM", -8_000, 8_000),
    USB("USB", 250, 2_900),
    LSB("LSB", -2_900, -250),
    CW("CW", -350, 350),
    AM("AM", -5_000, 5_000);

    val width: Int get() = high - low

    /** Linear modes have voice pauses; the squelch is off by default there. */
    val linear: Boolean get() = this == USB || this == LSB || this == CW

    companion object {
        /**
         * Demodulator for a SatNOGS transmitter mode. Linear transponders carry USB on the downlink
         * (the usual convention, inverting or not) unless SatNOGS says LSB; digital beacons (BPSK, GMSK, FSK…)
         * are heard best in USB, except the FM-based ones (AFSK, APRS, SSTV, FMN).
         */
        fun forTransmitter(mode: String?, transponder: Boolean): SdrMode {
            val m = (mode ?: "").trim().uppercase()
            return when {
                m == "LSB" -> LSB
                m == "USB" || m == "SSB" || m.startsWith("SSB") || m == "LINEAR" -> USB
                m == "CW" || m == "MORSE" -> if (transponder) USB else CW
                m == "AM" -> AM
                m.contains("FM") || m.startsWith("AFSK") || m.contains("SSTV") || m.contains("APRS") -> FM
                transponder -> USB
                m.isEmpty() -> FM
                else -> USB
            }
        }
    }
}
