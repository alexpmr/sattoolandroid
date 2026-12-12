package com.pt2vhf.sattool.data

import com.pt2vhf.sattool.core.Tle
import kotlinx.serialization.Serializable

/** A satellite typed in by the user (e.g. freshly launched, not yet on CelesTrak). */
@Serializable
data class ManualSat(
    val name: String,
    val line1: String,
    val line2: String,
    val downlinkHz: Long? = null,
    val uplinkHz: Long? = null,
    val mode: String? = null,
) {
    fun toTle(): Tle? = runCatching { Tle(name.trim(), line1.trim(), line2.trim()) }.getOrNull()

    fun transmitter(norad: Int): Transmitter? =
        if (downlinkHz == null && uplinkHz == null) null
        else Transmitter(
            uuid = "manual-$norad",
            description = "Manual",
            alive = true,
            type = if (uplinkHz != null) "Transceiver" else "Transmitter",
            uplinkLow = uplinkHz,
            downlinkLow = downlinkHz,
            mode = mode?.ifBlank { null },
            noradCatId = norad,
            status = "active",
        )

    companion object {
        /** Validates the two lines: format, line numbers, matching catalog numbers and checksums. Returns an error key or null. */
        fun validate(line1: String, line2: String): String? {
            val l1 = line1.trim(); val l2 = line2.trim()
            if (l1.length < 69 || l2.length < 69 || !l1.startsWith("1 ") || !l2.startsWith("2 ")) return "format"
            if (l1.substring(2, 7) != l2.substring(2, 7)) return "catalog"
            if (!checksumOk(l1) || !checksumOk(l2)) return "checksum"
            return if (runCatching { Tle("x", l1, l2) }.isSuccess) null else "format"
        }

        private fun checksumOk(line: String): Boolean {
            var sum = 0
            for (c in line.substring(0, 68)) {
                if (c.isDigit()) sum += c - '0' else if (c == '-') sum += 1
            }
            return line[68].isDigit() && (sum % 10) == (line[68] - '0')
        }
    }
}
