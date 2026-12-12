package com.pt2vhf.sattool.core

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Ground station location. Latitude/longitude in degrees (east positive), altitude in metres. */
data class Observer(val latDeg: Double, val lonDeg: Double, val altM: Double = 0.0) {
    /** ECEF position in km (WGS-84). */
    fun ecef(): DoubleArray {
        val lat = Math.toRadians(latDeg)
        val lon = Math.toRadians(lonDeg)
        val a = Geometry.WGS84_A
        val e2 = Geometry.WGS84_E2
        val n = a / sqrt(1.0 - e2 * sin(lat) * sin(lat))
        val h = altM / 1000.0
        return doubleArrayOf(
            (n + h) * cos(lat) * cos(lon),
            (n + h) * cos(lat) * sin(lon),
            (n * (1 - e2) + h) * sin(lat),
        )
    }
}

/** Topocentric look angles plus sub-satellite point at one instant. */
data class SatPosition(
    val timeMillis: Long,
    val azimuthDeg: Double,
    val elevationDeg: Double,
    val rangeKm: Double,
    /** Positive when the satellite moves away from the observer. */
    val rangeRateKmS: Double,
    val latDeg: Double,
    val lonDeg: Double,
    val altKm: Double,
    val velocityKmS: Double,
    val sunlit: Boolean,
) {
    val aboveHorizon: Boolean get() = elevationDeg > 0.0
}

object Geometry {
    const val WGS84_A = 6378.137
    const val WGS84_F = 1.0 / 298.257223563
    const val WGS84_E2 = WGS84_F * (2 - WGS84_F)
    const val EARTH_ROT_RAD_S = 7.292115146706979e-5
    const val AU_KM = 149_597_870.7

    /** Rotates TEME position/velocity to ECEF (polar motion ignored). Returns [x,y,z,vx,vy,vz]. */
    fun temeToEcef(sv: StateVector, jd: Double): DoubleArray {
        val g = TimeUtil.gmst(jd)
        val c = cos(g)
        val s = sin(g)
        val x = c * sv.x + s * sv.y
        val y = -s * sv.x + c * sv.y
        val z = sv.z
        val vx = c * sv.vx + s * sv.vy + EARTH_ROT_RAD_S * y
        val vy = -s * sv.vx + c * sv.vy - EARTH_ROT_RAD_S * x
        return doubleArrayOf(x, y, z, vx, vy, sv.vz)
    }

    /** ECEF (km) to geodetic [latDeg, lonDeg, altKm] (WGS-84, iterative). */
    fun ecefToGeodetic(x: Double, y: Double, z: Double): DoubleArray {
        val lon = atan2(y, x)
        val p = sqrt(x * x + y * y)
        var lat = atan2(z, p * (1 - WGS84_E2))
        var n = WGS84_A
        repeat(6) {
            val sl = sin(lat)
            n = WGS84_A / sqrt(1 - WGS84_E2 * sl * sl)
            lat = atan2(z + n * WGS84_E2 * sl, p)
        }
        val alt = if (cos(lat) > 1e-6) p / cos(lat) - n else z / sin(lat) - n * (1 - WGS84_E2)
        return doubleArrayOf(Math.toDegrees(lat), Math.toDegrees(lon), alt)
    }

    /** Topocentric azimuth/elevation (deg), range (km) and range-rate (km/s). */
    fun lookAngles(obs: Observer, satEcef: DoubleArray): DoubleArray {
        val o = obs.ecef()
        val rx = satEcef[0] - o[0]
        val ry = satEcef[1] - o[1]
        val rz = satEcef[2] - o[2]
        val lat = Math.toRadians(obs.latDeg)
        val lon = Math.toRadians(obs.lonDeg)
        val sLat = sin(lat); val cLat = cos(lat); val sLon = sin(lon); val cLon = cos(lon)
        val south = sLat * cLon * rx + sLat * sLon * ry - cLat * rz
        val east = -sLon * rx + cLon * ry
        val zen = cLat * cLon * rx + cLat * sLon * ry + sLat * rz
        val range = sqrt(rx * rx + ry * ry + rz * rz)
        val el = asin(zen / range)
        var az = atan2(east, -south)
        if (az < 0) az += 2 * PI
        val rr = (rx * satEcef[3] + ry * satEcef[4] + rz * satEcef[5]) / range
        return doubleArrayOf(Math.toDegrees(az), Math.toDegrees(el), range, rr)
    }

    /** Approximate geocentric sun vector (km) in an equatorial frame of date (good to ~0.01 deg). */
    fun sunEci(jd: Double): DoubleArray {
        val n = jd - 2451545.0
        val l = Math.toRadians((280.460 + 0.9856474 * n) % 360.0)
        val g = Math.toRadians((357.528 + 0.9856003 * n) % 360.0)
        val lambda = l + Math.toRadians(1.915) * sin(g) + Math.toRadians(0.020) * sin(2 * g)
        val eps = Math.toRadians(23.439 - 0.0000004 * n)
        val r = (1.00014 - 0.01671 * cos(g) - 0.00014 * cos(2 * g)) * AU_KM
        return doubleArrayOf(r * cos(lambda), r * cos(eps) * sin(lambda), r * sin(eps) * sin(lambda))
    }

    /** True if a satellite at TEME position [sv] is in sunlight (cylindrical-conical umbra test). */
    fun isSunlit(sv: StateVector, jd: Double): Boolean {
        val sun = sunEci(jd)
        val sunDist = sqrt(sun[0] * sun[0] + sun[1] * sun[1] + sun[2] * sun[2])
        val dot = (sv.x * sun[0] + sv.y * sun[1] + sv.z * sun[2]) / sunDist
        if (dot > 0) return true // on the sunward side
        val r2 = sv.x * sv.x + sv.y * sv.y + sv.z * sv.z
        val perp = sqrt((r2 - dot * dot).coerceAtLeast(0.0))
        return perp > WGS84_A
    }

    /** Sun elevation in degrees at the observer. */
    fun sunElevationDeg(obs: Observer, jd: Double): Double {
        val s = sunEci(jd)
        val sv = StateVector(s[0], s[1], s[2], 0.0, 0.0, 0.0)
        val e = temeToEcef(sv, jd)
        return lookAngles(obs, e)[1]
    }

    /** Footprint (visibility circle) radius on the ground, in km, for a satellite at altitude [altKm]. */
    fun footprintRadiusKm(altKm: Double): Double {
        val r = WGS84_A
        return r * kotlin.math.acos(r / (r + altKm))
    }
}
