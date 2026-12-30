package com.pt2vhf.sattool.core

/** Where the operator is in a pass, for the big "elevation now / time left" banner. */
enum class PassPhase { BEFORE, DURING, AFTER }

data class PassStatus(
    val phase: PassPhase,
    /** Elevation right now, degrees (negative below the horizon). */
    val elevationDeg: Double,
    /** True while the satellite is still climbing (before the TCA). */
    val rising: Boolean,
    /** Milliseconds to AOS (BEFORE) or to LOS (DURING); 0 after the pass. */
    val remainingMillis: Long,
    /** 0 at AOS, 1 at LOS. */
    val progress: Float,
    val maxElevationDeg: Double,
) {
    /** The last seconds before AOS, when the app beeps. */
    val aosImminent: Boolean get() = phase == PassPhase.BEFORE && remainingMillis in 1..10_000
}

/** Status of [pass] at [nowMillis], with the elevation computed for the same instant. */
fun Pass.statusAt(nowMillis: Long, elevationNowDeg: Double): PassStatus {
    val phase = when {
        nowMillis < aosMillis -> PassPhase.BEFORE
        nowMillis < losMillis -> PassPhase.DURING
        else -> PassPhase.AFTER
    }
    val remaining = when (phase) {
        PassPhase.BEFORE -> aosMillis - nowMillis
        PassPhase.DURING -> losMillis - nowMillis
        PassPhase.AFTER -> 0L
    }
    val progress = if (durationMillis <= 0) 0f else ((nowMillis - aosMillis).toFloat() / durationMillis).coerceIn(0f, 1f)
    return PassStatus(phase, elevationNowDeg, nowMillis < tcaMillis, remaining, progress, maxElevationDeg)
}

/** Elevation at [millis] from the pass track (sampled every ~10 s), or null outside the pass. */
fun Pass.elevationAt(millis: Long): Double? {
    if (millis < aosMillis || millis > losMillis || track.isEmpty()) return null
    val i = track.indexOfFirst { it.timeMillis >= millis }
    if (i <= 0) return track.first().elevationDeg.coerceAtLeast(0.0)
    val a = track[i - 1]
    val b = track[i]
    val f = if (b.timeMillis == a.timeMillis) 0.0 else (millis - a.timeMillis).toDouble() / (b.timeMillis - a.timeMillis)
    return (a.elevationDeg + (b.elevationDeg - a.elevationDeg) * f).coerceAtLeast(0.0)
}
