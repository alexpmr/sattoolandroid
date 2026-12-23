package com.pt2vhf.sattool.core

import kotlin.math.floor
import kotlin.math.pow

/**
 * A NORAD two-line element set.
 *
 * Angles are stored in degrees, mean motion in revolutions per day, as published.
 */
data class Tle(
    val name: String,
    val line1: String,
    val line2: String,
) {
    /** NORAD catalog number (Alpha-5 ids are decoded to their numeric form). */
    val catalogNumber: Int = decodeCatalog(line1.substring(2, 7))
    val epochYear: Int
    val epochDay: Double
    val bstar: Double = parseImpliedExp(line1.substring(53, 61))
    val inclinationDeg: Double = line2.substring(8, 16).trim().toDouble()
    val raanDeg: Double = line2.substring(17, 25).trim().toDouble()
    val eccentricity: Double = ("0." + line2.substring(26, 33).trim()).toDouble()
    val argPerigeeDeg: Double = line2.substring(34, 42).trim().toDouble()
    val meanAnomalyDeg: Double = line2.substring(43, 51).trim().toDouble()
    val meanMotionRevPerDay: Double = line2.substring(52, 63).trim().toDouble()

    init {
        require(line1.length >= 63 && line1[0] == '1') { "Invalid TLE line 1" }
        require(line2.length >= 63 && line2[0] == '2') { "Invalid TLE line 2" }
        val yy = line1.substring(18, 20).trim().toInt()
        epochYear = if (yy < 57) 2000 + yy else 1900 + yy
        epochDay = line1.substring(20, 32).trim().toDouble()
    }

    /** Julian date (UTC) of the element epoch. */
    val epochJd: Double get() = julianDateOfJan0(epochYear) + epochDay

    /** Epoch in milliseconds since the Unix epoch. */
    val epochMillis: Long get() = TimeUtil.jdToMillis(epochJd)

    companion object {
        /** Parses a block of text with 2- or 3-line sets. Unparseable sets are skipped. */
        fun parseMany(text: String): List<Tle> {
            val lines = text.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
            val out = ArrayList<Tle>()
            var i = 0
            while (i < lines.size) {
                val l = lines[i]
                if (l.startsWith("1 ") && i + 1 < lines.size && lines[i + 1].startsWith("2 ")) {
                    runCatching { Tle("SAT " + l.substring(2, 7).trim(), l, lines[i + 1]) }.getOrNull()?.let(out::add)
                    i += 2
                } else if (i + 2 < lines.size && lines[i + 1].startsWith("1 ") && lines[i + 2].startsWith("2 ")) {
                    runCatching { Tle(l.removePrefix("0 ").trim(), lines[i + 1], lines[i + 2]) }.getOrNull()?.let(out::add)
                    i += 3
                } else {
                    i++
                }
            }
            return out
        }

        private fun decodeCatalog(s: String): Int {
            val t = s.trim()
            val c = t.firstOrNull() ?: return 0
            if (c.isLetter()) {
                // Alpha-5: A=10 ... Z=33, skipping I and O
                val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ"
                val idx = alphabet.indexOf(c.uppercaseChar())
                return (idx + 10) * 10000 + t.substring(1).toInt()
            }
            return t.toInt()
        }

        /** Parses fields like " 28098-4" or "-11606-4" meaning 0.28098e-4. */
        internal fun parseImpliedExp(field: String): Double {
            val f = field.trim()
            if (f.isEmpty()) return 0.0
            var sign = 1.0
            var body = f
            if (body[0] == '-') { sign = -1.0; body = body.substring(1) } else if (body[0] == '+') body = body.substring(1)
            val expPos = body.indexOfLast { it == '-' || it == '+' }
            if (expPos <= 0) return sign * ("0.$body").toDouble()
            val mant = ("0." + body.substring(0, expPos)).toDouble()
            val exp = body.substring(expPos).toInt()
            return sign * mant * 10.0.pow(exp)
        }

        /** Julian date of 0h UTC, January 0 (i.e. Dec 31 of previous year) of [year]. */
        fun julianDateOfJan0(year: Int): Double {
            val y = year - 1
            val a = floor(y / 100.0)
            val b = 2 - a + floor(a / 4.0)
            // Jan 1, 0h of `year` via the standard algorithm with month = 13 of previous year
            val jdJan1 = floor(365.25 * (y + 4716)) + floor(30.6001 * (13 + 1)) + 1 + b - 1524.5
            return jdJan1 - 1.0
        }
    }
}
