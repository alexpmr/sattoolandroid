package com.pt2vhf.sattool.core

import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10

/**
 * CelesTrak OMM in CSV form (gp.php?FORMAT=csv) turned into [Tle] objects.
 *
 * CelesTrak leaves objects with six-digit NORAD ids (above 99999, e.g. SO-131 = 101101) out of FORMAT=tle, because
 * the TLE line has only five columns for the id. The CSV carries them; here they get the Alpha-5 id that Space-Track
 * uses in its TLEs (101101 -> "A1101"), which [Tle] already decodes back.
 */
object Omm {
    private const val ALPHA5 = "ABCDEFGHJKLMNPQRSTUVWXYZ"

    /** Five-column catalog field: plain up to 99999, Alpha-5 up to 339999. Null if it does not fit. */
    fun encodeCatalog(norad: Int): String? = when {
        norad in 0..99999 -> "%05d".format(norad)
        norad in 100000..339999 -> ALPHA5[norad / 10000 - 10] + "%04d".format(norad % 10000)
        else -> null
    }

    /** Parses a CelesTrak CSV (header line first). Rows that cannot be turned into a TLE are skipped. */
    fun parseCsv(text: String): List<Tle> {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.isEmpty()) return emptyList()
        val header = splitCsv(lines[0]).map { it.trim().uppercase(Locale.ROOT) }
        if ("NORAD_CAT_ID" !in header || "EPOCH" !in header) return emptyList()
        return lines.drop(1).mapNotNull { line ->
            val cols = splitCsv(line)
            runCatching { fromFields(header.zip(cols).toMap()) }.getOrNull()
        }
    }

    /** Converts one OMM record (CelesTrak field names) to a [Tle]. */
    fun fromFields(f: Map<String, String>): Tle? {
        fun d(k: String) = f[k]?.trim()?.takeIf { it.isNotEmpty() }?.toDouble() ?: 0.0
        val norad = f["NORAD_CAT_ID"]?.trim()?.toIntOrNull() ?: return null
        val cat = encodeCatalog(norad) ?: return null
        val cls = f["CLASSIFICATION_TYPE"]?.trim()?.firstOrNull() ?: 'U'
        val intl = intlDesignator(f["OBJECT_ID"].orEmpty())
        val epoch = tleEpoch(f["EPOCH"] ?: return null) ?: return null
        val ndot = d("MEAN_MOTION_DOT")
        val ndotStr = (if (ndot < 0) "-" else " ") + String.format(Locale.ROOT, "%.8f", abs(ndot)).removePrefix("0")
        val elset = (f["ELEMENT_SET_NO"]?.trim()?.toIntOrNull() ?: 999) % 10000
        val eph = f["EPHEMERIS_TYPE"]?.trim()?.toIntOrNull() ?: 0
        val l1 = "1 " + cat + cls + " " + intl.padEnd(8) + " " + epoch + " " + ndotStr + " " +
            impliedExp(d("MEAN_MOTION_DDOT")) + " " + impliedExp(d("BSTAR")) + " " + eph + " " + "%4d".format(elset)
        // Truncated, not rounded, to seven digits: matches CelesTrak's own FORMAT=tle output.
        val ecc = "%07d".format(floor(d("ECCENTRICITY") * 1e7 + 1e-6).toLong().coerceIn(0, 9_999_999))
        val rev = (f["REV_AT_EPOCH"]?.trim()?.toIntOrNull() ?: 0) % 100000
        val l2 = "2 " + cat + " " + deg(d("INCLINATION")) + " " + deg(d("RA_OF_ASC_NODE")) + " " + ecc + " " +
            deg(d("ARG_OF_PERICENTER")) + " " + deg(d("MEAN_ANOMALY")) + " " +
            String.format(Locale.ROOT, "%11.8f", d("MEAN_MOTION")) + "%5d".format(rev)
        val name = f["OBJECT_NAME"]?.trim().orEmpty().ifEmpty { "SAT $norad" }
        return Tle(name, l1 + checksum(l1), l2 + checksum(l2))
    }

    /** Standard TLE checksum: sum of digits, '-' counts 1, modulo 10. */
    fun checksum(line: String): Int {
        var sum = 0
        for (c in line.take(68)) if (c.isDigit()) sum += c - '0' else if (c == '-') sum += 1
        return sum % 10
    }

    private fun deg(v: Double) = String.format(Locale.ROOT, "%8.4f", v)

    /** "2026-227CP" -> "26227CP". */
    private fun intlDesignator(id: String): String {
        val m = Regex("""^\d{2}(\d{2})-(\d{3})([A-Z]{0,3})""").find(id.trim()) ?: return ""
        return m.groupValues[1] + m.groupValues[2] + m.groupValues[3]
    }

    /** ISO "2026-12-31T15:41:02.697216" -> "26365.65350344" (14 columns). */
    internal fun tleEpoch(iso: String): String? {
        val m = Regex("""^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2}):(\d{2}(?:\.\d+)?)""").find(iso.trim()) ?: return null
        val (y, mo, da, h, mi, s) = m.destructured
        val year = y.toInt()
        val leap = (year % 4 == 0 && year % 100 != 0) || year % 400 == 0
        val cum = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
        val doy = cum[mo.toInt() - 1] + da.toInt() + if (leap && mo.toInt() > 2) 1 else 0
        val day = doy + (h.toInt() * 3600 + mi.toInt() * 60 + s.toDouble()) / 86400.0
        return "%02d".format(year % 100) + String.format(Locale.ROOT, "%012.8f", day)
    }

    /** 0.00069300943 -> " 69301-3" (implied leading decimal point, 8 columns). */
    internal fun impliedExp(v: Double): String {
        if (v == 0.0) return " 00000+0"
        var exp = floor(log10(abs(v))).toInt() + 1
        var mant = Math.round(abs(v) / Math.pow(10.0, exp.toDouble()) * 100000)
        if (mant >= 100000) { mant /= 10; exp += 1 }
        val sign = if (v < 0) "-" else " "
        val e = if (exp < 0) "-" else "+"
        return sign + "%05d".format(mant) + e + abs(exp).coerceAtMost(9)
    }

    private fun splitCsv(line: String): List<String> {
        if ('"' !in line) return line.split(',')
        val out = ArrayList<String>(); val sb = StringBuilder(); var q = false
        for (c in line) when {
            c == '"' -> q = !q
            c == ',' && !q -> { out += sb.toString(); sb.setLength(0) }
            else -> sb.append(c)
        }
        out += sb.toString()
        return out
    }
}
