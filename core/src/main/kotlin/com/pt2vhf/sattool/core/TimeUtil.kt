package com.pt2vhf.sattool.core

import kotlin.math.PI

object TimeUtil {
    const val JD_UNIX_EPOCH = 2440587.5
    const val MILLIS_PER_DAY = 86_400_000.0
    const val TWO_PI = 2.0 * PI

    fun millisToJd(millis: Long): Double = millis / MILLIS_PER_DAY + JD_UNIX_EPOCH
    fun jdToMillis(jd: Double): Long = Math.round((jd - JD_UNIX_EPOCH) * MILLIS_PER_DAY)

    /** Greenwich mean sidereal time (radians), IAU-82, for a UT1 Julian date. */
    fun gmst(jdUt1: Double): Double {
        val tut1 = (jdUt1 - 2451545.0) / 36525.0
        var temp = -6.2e-6 * tut1 * tut1 * tut1 + 0.093104 * tut1 * tut1 +
            (876600.0 * 3600 + 8640184.812866) * tut1 + 67310.54841
        temp = (temp * (PI / 180.0) / 240.0) % TWO_PI
        if (temp < 0.0) temp += TWO_PI
        return temp
    }
}
