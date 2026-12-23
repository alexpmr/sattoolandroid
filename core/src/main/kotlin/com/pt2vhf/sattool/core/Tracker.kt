package com.pt2vhf.sattool.core

import kotlin.math.sqrt

/** Computes look angles and ground positions for one satellite. Not thread-safe (SGP4 keeps integrator state). */
class Tracker(val tle: Tle) {
    private val sgp4 = Sgp4(tle)

    val name: String get() = tle.name
    val catalogNumber: Int get() = tle.catalogNumber
    val periodMinutes: Double get() = sgp4.periodMinutes

    fun position(obs: Observer, millis: Long): SatPosition {
        val jd = TimeUtil.millisToJd(millis)
        val sv = sgp4.propagateAt(millis)
        val ecef = Geometry.temeToEcef(sv, jd)
        val look = Geometry.lookAngles(obs, ecef)
        val geo = Geometry.ecefToGeodetic(ecef[0], ecef[1], ecef[2])
        return SatPosition(
            timeMillis = millis,
            azimuthDeg = look[0],
            elevationDeg = look[1],
            rangeKm = look[2],
            rangeRateKmS = look[3],
            latDeg = geo[0],
            lonDeg = geo[1],
            altKm = geo[2],
            velocityKmS = sqrt(sv.vx * sv.vx + sv.vy * sv.vy + sv.vz * sv.vz),
            sunlit = Geometry.isSunlit(sv, jd),
        )
    }

    /** Elevation only (cheaper path used by the pass search). */
    fun elevation(obs: Observer, millis: Long): Double {
        val jd = TimeUtil.millisToJd(millis)
        val ecef = Geometry.temeToEcef(sgp4.propagateAt(millis), jd)
        return Geometry.lookAngles(obs, ecef)[1]
    }

    /** Sub-satellite points between [fromMillis] and [toMillis] (for drawing ground tracks). */
    fun groundTrack(fromMillis: Long, toMillis: Long, stepMillis: Long = 30_000L): List<Pair<Double, Double>> {
        val out = ArrayList<Pair<Double, Double>>()
        var t = fromMillis
        while (t <= toMillis) {
            val jd = TimeUtil.millisToJd(t)
            val e = Geometry.temeToEcef(sgp4.propagateAt(t), jd)
            val g = Geometry.ecefToGeodetic(e[0], e[1], e[2])
            out += g[0] to g[1]
            t += stepMillis
        }
        return out
    }
}
