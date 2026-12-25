package com.pt2vhf.sattool.core

import kotlin.math.max

data class PassPoint(val timeMillis: Long, val azimuthDeg: Double, val elevationDeg: Double)

data class Pass(
    val catalogNumber: Int,
    val satName: String,
    val aosMillis: Long,
    val losMillis: Long,
    val tcaMillis: Long,
    val aosAzimuthDeg: Double,
    val losAzimuthDeg: Double,
    val maxElevationDeg: Double,
    val maxElevationAzimuthDeg: Double,
    /** Satellite sunlit while the observer is in darkness at some point of the pass. */
    val visible: Boolean,
    /** Sky track for the polar plot. */
    val track: List<PassPoint>,
) {
    val durationMillis: Long get() = losMillis - aosMillis

    /**
     * Pass quality, 1 to 5 stars, driven by maximum elevation (which sets range, signal strength and
     * time above obstacles), with half a star more for long passes.
     */
    val stars: Int get() {
        var s = when {
            maxElevationDeg >= 60 -> 5.0
            maxElevationDeg >= 40 -> 4.0
            maxElevationDeg >= 25 -> 3.0
            maxElevationDeg >= 12 -> 2.0
            else -> 1.0
        }
        if (durationMillis >= 9 * 60_000L) s += 0.5
        return s.toInt().coerceIn(1, 5)
    }
}

/** Passes not over yet at [nowMillis]: a pass leaves the list as soon as its LOS is reached. */
fun List<Pass>.notEnded(nowMillis: Long): List<Pass> = filter { it.losMillis > nowMillis }

/**
 * Finds passes above a minimum elevation by coarse stepping and bisection refinement.
 */
class PassPredictor(private val tracker: Tracker, private val observer: Observer) {

    fun nextPasses(
        fromMillis: Long,
        hours: Double = 48.0,
        minElevationDeg: Double = 0.0,
        maxPasses: Int = 50,
    ): List<Pass> {
        val end = fromMillis + (hours * 3_600_000).toLong()
        val period = tracker.periodMinutes
        // Geostationary-ish objects never rise/set; skip them for pass lists.
        if (period > 1300) return emptyList()
        val passes = ArrayList<Pass>()
        val coarse = 60_000L
        var t = fromMillis
        var prevEl = safeEl(t)
        // If already in a pass, rewind to find its AOS.
        if (prevEl > 0) {
            var back = t
            var guard = 0
            while (safeEl(back) > 0 && guard < 240) { back -= coarse; guard++ }
            t = back
            prevEl = safeEl(t)
        }
        while (t < end && passes.size < maxPasses) {
            val next = t + stepFor(prevEl)
            val el = safeEl(next)
            if (prevEl <= 0 && el > 0) {
                val aos = refine(t, next, rising = true)
                var u = next
                var uel = el
                while (uel > 0) {
                    u += 20_000L
                    uel = safeEl(u)
                }
                val los = refine(u - 20_000L, u, rising = false)
                val pass = buildPass(aos, los)
                if (pass != null && pass.maxElevationDeg >= minElevationDeg) passes += pass
                t = los + 60_000L
                prevEl = safeEl(t)
                continue
            }
            t = next
            prevEl = el
        }
        return passes
    }

    private fun stepFor(el: Double): Long = when {
        el < -40 -> 300_000L
        el < -15 -> 150_000L
        el < -5 -> 60_000L
        else -> 30_000L
    }

    private fun safeEl(t: Long): Double = try { tracker.elevation(observer, t) } catch (e: Sgp4Exception) { -90.0 }

    private fun refine(a0: Long, b0: Long, rising: Boolean): Long {
        var a = a0
        var b = b0
        while (b - a > 1000) {
            val m = (a + b) / 2
            val up = safeEl(m) > 0
            if (up == rising) b = m else a = m
        }
        return (a + b) / 2
    }

    private fun buildPass(aos: Long, los: Long): Pass? {
        if (los <= aos) return null
        val n = max(20, ((los - aos) / 10_000L).toInt())
        val step = (los - aos).toDouble() / n
        val track = ArrayList<PassPoint>(n + 1)
        var maxEl = -90.0
        var tca = aos
        var maxAz = 0.0
        var visible = false
        for (i in 0..n) {
            val tm = aos + (i * step).toLong()
            val p = try { tracker.position(observer, tm) } catch (e: Sgp4Exception) { return null }
            track += PassPoint(tm, p.azimuthDeg, p.elevationDeg)
            if (p.elevationDeg > maxEl) { maxEl = p.elevationDeg; tca = tm; maxAz = p.azimuthDeg }
            if (!visible && p.sunlit && i % 3 == 0) {
                visible = Geometry.sunElevationDeg(observer, TimeUtil.millisToJd(tm)) < -6.0
            }
        }
        return Pass(
            catalogNumber = tracker.catalogNumber,
            satName = tracker.name,
            aosMillis = aos,
            losMillis = los,
            tcaMillis = tca,
            aosAzimuthDeg = track.first().azimuthDeg,
            losAzimuthDeg = track.last().azimuthDeg,
            maxElevationDeg = maxEl,
            maxElevationAzimuthDeg = maxAz,
            visible = visible,
            track = track,
        )
    }
}
