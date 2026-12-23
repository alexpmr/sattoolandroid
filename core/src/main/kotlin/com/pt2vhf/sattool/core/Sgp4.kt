package com.pt2vhf.sattool.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Position (km) and velocity (km/s) in the TEME frame. */
data class StateVector(
    val x: Double, val y: Double, val z: Double,
    val vx: Double, val vy: Double, val vz: Double,
)

class Sgp4Exception(val code: Int, message: String) : RuntimeException(message)

/**
 * SGP4/SDP4 orbit propagator.
 *
 * Kotlin implementation of the algorithm published by Vallado, Crawford, Hujsak & Kelso,
 * "Revisiting Spacetrack Report #3" (AIAA 2006-6753), using WGS-72 constants and the
 * "improved" operation mode. Handles both near-earth and deep-space (period >= 225 min) orbits.
 */
class Sgp4(val tle: Tle) {

    private companion object {
        const val TWOPI = 2.0 * PI
        const val DEG2RAD = PI / 180.0
        const val X2O3 = 2.0 / 3.0
        const val MU = 398600.8
        const val RADIUS_EARTH_KM = 6378.135
        val XKE = 60.0 / sqrt(RADIUS_EARTH_KM * RADIUS_EARTH_KM * RADIUS_EARTH_KM / MU)
        const val J2 = 0.001082616
        const val J3 = -0.00000253881
        const val J4 = -0.00000165597
        const val J3OJ2 = J3 / J2
        const val TEMP4 = 1.5e-12
    }

    // ---- elements
    private val bstar = tle.bstar
    private val ecco = tle.eccentricity
    private val argpo = tle.argPerigeeDeg * DEG2RAD
    private val inclo = tle.inclinationDeg * DEG2RAD
    private val mo = tle.meanAnomalyDeg * DEG2RAD
    private val nodeo = tle.raanDeg * DEG2RAD
    private var no = tle.meanMotionRevPerDay * TWOPI / 1440.0 // becomes un-Kozai'd
    val epochJd: Double = tle.epochJd
    private val epoch = epochJd - 2433281.5

    // ---- near-earth
    private var isimp = 0
    private var deep = false
    private var aycof = 0.0; private var con41 = 0.0; private var cc1 = 0.0; private var cc4 = 0.0
    private var cc5 = 0.0; private var d2 = 0.0; private var d3 = 0.0; private var d4 = 0.0
    private var delmo = 0.0; private var eta = 0.0; private var argpdot = 0.0; private var omgcof = 0.0
    private var sinmao = 0.0; private var t2cof = 0.0; private var t3cof = 0.0
    private var t4cof = 0.0; private var t5cof = 0.0; private var x1mth2 = 0.0; private var x7thm1 = 0.0
    private var mdot = 0.0; private var nodedot = 0.0; private var xlcof = 0.0; private var xmcof = 0.0
    private var nodecf = 0.0; private var gsto = 0.0

    // ---- deep space
    private var irez = 0
    private var d2201 = 0.0; private var d2211 = 0.0; private var d3210 = 0.0; private var d3222 = 0.0
    private var d4410 = 0.0; private var d4422 = 0.0; private var d5220 = 0.0; private var d5232 = 0.0
    private var d5421 = 0.0; private var d5433 = 0.0; private var dedt = 0.0; private var del1 = 0.0
    private var del2 = 0.0; private var del3 = 0.0; private var didt = 0.0; private var dmdt = 0.0
    private var dnodt = 0.0; private var domdt = 0.0
    private var e3 = 0.0; private var ee2 = 0.0; private var peo = 0.0; private var pgho = 0.0
    private var pho = 0.0; private var pinco = 0.0; private var plo = 0.0
    private var se2 = 0.0; private var se3 = 0.0; private var sgh2 = 0.0; private var sgh3 = 0.0
    private var sgh4 = 0.0; private var sh2 = 0.0; private var sh3 = 0.0; private var si2 = 0.0
    private var si3 = 0.0; private var sl2 = 0.0; private var sl3 = 0.0; private var sl4 = 0.0
    private var xfact = 0.0; private var xgh2 = 0.0; private var xgh3 = 0.0; private var xgh4 = 0.0
    private var xh2 = 0.0; private var xh3 = 0.0; private var xi2 = 0.0; private var xi3 = 0.0
    private var xl2 = 0.0; private var xl3 = 0.0; private var xl4 = 0.0; private var xlamo = 0.0
    private var zmol = 0.0; private var zmos = 0.0
    // integrator state (mutated by dspace)
    private var atime = 0.0; private var xli = 0.0; private var xni = 0.0

    init {
        initialize()
    }

    /** Orbital period in minutes. */
    val periodMinutes: Double get() = TWOPI / no

    private fun initialize() {
        val ss = 78.0 / RADIUS_EARTH_KM + 1.0
        val qzms2ttemp = (120.0 - 78.0) / RADIUS_EARTH_KM
        val qzms2t = qzms2ttemp.pow(4)

        // ---- initl
        val eccsq = ecco * ecco
        val omeosq = 1.0 - eccsq
        val rteosq = sqrt(omeosq)
        val cosio = cos(inclo)
        val cosio2 = cosio * cosio
        val ak = (XKE / no).pow(X2O3)
        val d1 = 0.75 * J2 * (3.0 * cosio2 - 1.0) / (rteosq * omeosq)
        var del = d1 / (ak * ak)
        val adel = ak * (1.0 - del * del - del * (1.0 / 3.0 + 134.0 * del * del / 81.0))
        del = d1 / (adel * adel)
        no /= (1.0 + del)
        val ao = (XKE / no).pow(X2O3)
        val sinio = sin(inclo)
        val po = ao * omeosq
        val con42 = 1.0 - 5.0 * cosio2
        con41 = -con42 - cosio2 - cosio2
        val posq = po * po
        val rp = ao * (1.0 - ecco)
        gsto = TimeUtil.gmst(epoch + 2433281.5)

        if (omeosq < 0.0 && no < 0.0) throw Sgp4Exception(1, "Invalid elements")

        isimp = if (rp < 220.0 / RADIUS_EARTH_KM + 1.0) 1 else 0
        var sfour = ss
        var qzms24 = qzms2t
        val perige = (rp - 1.0) * RADIUS_EARTH_KM
        if (perige < 156.0) {
            sfour = perige - 78.0
            if (perige < 98.0) sfour = 20.0
            qzms24 = ((120.0 - sfour) / RADIUS_EARTH_KM).pow(4)
            sfour = sfour / RADIUS_EARTH_KM + 1.0
        }
        val pinvsq = 1.0 / posq
        val tsi = 1.0 / (ao - sfour)
        eta = ao * ecco * tsi
        val etasq = eta * eta
        val eeta = ecco * eta
        val psisq = abs(1.0 - etasq)
        val coef = qzms24 * tsi.pow(4)
        val coef1 = coef / psisq.pow(3.5)
        val cc2 = coef1 * no * (ao * (1.0 + 1.5 * etasq + eeta * (4.0 + etasq)) +
            0.375 * J2 * tsi / psisq * con41 * (8.0 + 3.0 * etasq * (8.0 + etasq)))
        cc1 = bstar * cc2
        var cc3 = 0.0
        if (ecco > 1.0e-4) cc3 = -2.0 * coef * tsi * J3OJ2 * no * sinio / ecco
        x1mth2 = 1.0 - cosio2
        cc4 = 2.0 * no * coef1 * ao * omeosq * (eta * (2.0 + 0.5 * etasq) + ecco * (0.5 + 2.0 * etasq) -
            J2 * tsi / (ao * psisq) * (-3.0 * con41 * (1.0 - 2.0 * eeta + etasq * (1.5 - 0.5 * eeta)) +
                0.75 * x1mth2 * (2.0 * etasq - eeta * (1.0 + etasq)) * cos(2.0 * argpo)))
        cc5 = 2.0 * coef1 * ao * omeosq * (1.0 + 2.75 * (etasq + eeta) + eeta * etasq)
        val cosio4 = cosio2 * cosio2
        val temp1 = 1.5 * J2 * pinvsq * no
        val temp2 = 0.5 * temp1 * J2 * pinvsq
        val temp3 = -0.46875 * J4 * pinvsq * pinvsq * no
        mdot = no + 0.5 * temp1 * rteosq * con41 + 0.0625 * temp2 * rteosq * (13.0 - 78.0 * cosio2 + 137.0 * cosio4)
        argpdot = -0.5 * temp1 * con42 + 0.0625 * temp2 * (7.0 - 114.0 * cosio2 + 395.0 * cosio4) +
            temp3 * (3.0 - 36.0 * cosio2 + 49.0 * cosio4)
        val xhdot1 = -temp1 * cosio
        nodedot = xhdot1 + (0.5 * temp2 * (4.0 - 19.0 * cosio2) + 2.0 * temp3 * (3.0 - 7.0 * cosio2)) * cosio
        val xpidot = argpdot + nodedot
        omgcof = bstar * cc3 * cos(argpo)
        xmcof = if (ecco > 1.0e-4) -X2O3 * coef * bstar / eeta else 0.0
        nodecf = 3.5 * omeosq * xhdot1 * cc1
        t2cof = 1.5 * cc1
        xlcof = if (abs(cosio + 1.0) > 1.5e-12) -0.25 * J3OJ2 * sinio * (3.0 + 5.0 * cosio) / (1.0 + cosio)
        else -0.25 * J3OJ2 * sinio * (3.0 + 5.0 * cosio) / TEMP4
        aycof = -0.5 * J3OJ2 * sinio
        val delmotemp = 1.0 + eta * cos(mo)
        delmo = delmotemp * delmotemp * delmotemp
        sinmao = sin(mo)
        x7thm1 = 7.0 * cosio2 - 1.0

        if (TWOPI / no >= 225.0) {
            deep = true
            isimp = 1
            val ds = dscom(epoch, ecco, argpo, 0.0, inclo, nodeo, no)
            dsinit(ds, cosio = ds.cosim, eccsq = eccsq, xpidot = xpidot)
        }

        if (isimp != 1) {
            val cc1sq = cc1 * cc1
            d2 = 4.0 * ao * tsi * cc1sq
            val temp = d2 * tsi * cc1 / 3.0
            d3 = (17.0 * ao + sfour) * temp
            d4 = 0.5 * temp * ao * tsi * (221.0 * ao + 31.0 * sfour) * cc1
            t3cof = d2 + 2.0 * cc1sq
            t4cof = 0.25 * (3.0 * d3 + cc1 * (12.0 * d2 + 10.0 * cc1sq))
            t5cof = 0.2 * (3.0 * d4 + 12.0 * cc1 * d3 + 6.0 * d2 * d2 + 15.0 * cc1sq * (2.0 * d2 + cc1sq))
        }
    }

    /** Propagates to [tsince] minutes after the TLE epoch. */
    fun propagate(tsince: Double): StateVector {
        val vkmpersec = RADIUS_EARTH_KM * XKE / 60.0
        val t = tsince
        val xmdf = mo + mdot * t
        val argpdf = argpo + argpdot * t
        val nodedf = nodeo + nodedot * t
        var argpm = argpdf
        var mm = xmdf
        val t2 = t * t
        var nodem = nodedf + nodecf * t2
        var tempa = 1.0 - cc1 * t
        var tempe = bstar * cc4 * t
        var templ = t2cof * t2

        if (isimp != 1) {
            val delomg = omgcof * t
            val delmtemp = 1.0 + eta * cos(xmdf)
            val delm = xmcof * (delmtemp * delmtemp * delmtemp - delmo)
            val temp = delomg + delm
            mm = xmdf + temp
            argpm = argpdf - temp
            val t3 = t2 * t
            val t4 = t3 * t
            tempa = tempa - d2 * t2 - d3 * t3 - d4 * t4
            tempe += bstar * cc5 * (sin(mm) - sinmao)
            templ = templ + t3cof * t3 + t4 * (t4cof + t * t5cof)
        }

        var nm = no
        var em = ecco
        var inclm = inclo
        if (deep) {
            val r = dspace(t, em, argpm, inclm, mm, nodem, nm)
            em = r[0]; argpm = r[1]; inclm = r[2]; mm = r[3]; nodem = r[4]; nm = r[5]
        }

        if (nm <= 0.0) throw Sgp4Exception(2, "Mean motion <= 0")
        val am = (XKE / nm).pow(X2O3) * tempa * tempa
        nm = XKE / am.pow(1.5)
        em -= tempe
        if (em >= 1.0 || em < -0.001) throw Sgp4Exception(1, "Eccentricity out of range")
        if (em < 1.0e-6) em = 1.0e-6
        mm += no * templ
        var xlm = mm + argpm + nodem
        nodem %= TWOPI
        argpm %= TWOPI
        xlm %= TWOPI
        mm = (xlm - argpm - nodem) % TWOPI

        val sinim = sin(inclm)
        val cosim = cos(inclm)
        var ep = em
        var xincp = inclm
        var argpp = argpm
        var nodep = nodem
        var mp = mm
        var sinip = sinim
        var cosip = cosim
        if (deep) {
            val p = dpper(t, false, ep, xincp, nodep, argpp, mp)
            ep = p[0]; xincp = p[1]; nodep = p[2]; argpp = p[3]; mp = p[4]
            if (xincp < 0.0) {
                xincp = -xincp
                nodep += PI
                argpp -= PI
            }
            if (ep < 0.0 || ep > 1.0) throw Sgp4Exception(3, "Perturbed eccentricity out of range")
            sinip = sin(xincp)
            cosip = cos(xincp)
            aycof = -0.5 * J3OJ2 * sinip
            xlcof = if (abs(cosip + 1.0) > 1.5e-12) -0.25 * J3OJ2 * sinip * (3.0 + 5.0 * cosip) / (1.0 + cosip)
            else -0.25 * J3OJ2 * sinip * (3.0 + 5.0 * cosip) / TEMP4
        }

        val axnl = ep * cos(argpp)
        var temp = 1.0 / (am * (1.0 - ep * ep))
        val aynl = ep * sin(argpp) + temp * aycof
        val xl = mp + argpp + nodep + temp * xlcof * axnl

        val u = (xl - nodep) % TWOPI
        var eo1 = u
        var tem5 = 9999.9
        var ktr = 1
        var sineo1 = 0.0
        var coseo1 = 0.0
        while (abs(tem5) >= 1.0e-12 && ktr <= 10) {
            sineo1 = sin(eo1)
            coseo1 = cos(eo1)
            tem5 = 1.0 - coseo1 * axnl - sineo1 * aynl
            tem5 = (u - aynl * coseo1 + axnl * sineo1 - eo1) / tem5
            if (abs(tem5) >= 0.95) tem5 = if (tem5 > 0.0) 0.95 else -0.95
            eo1 += tem5
            ktr++
        }

        val ecose = axnl * coseo1 + aynl * sineo1
        val esine = axnl * sineo1 - aynl * coseo1
        val el2 = axnl * axnl + aynl * aynl
        val pl = am * (1.0 - el2)
        if (pl < 0.0) throw Sgp4Exception(4, "Semi-latus rectum < 0")

        val rl = am * (1.0 - ecose)
        val rdotl = sqrt(am) * esine / rl
        val rvdotl = sqrt(pl) / rl
        val betal = sqrt(1.0 - el2)
        temp = esine / (1.0 + betal)
        val sinu = am / rl * (sineo1 - aynl - axnl * temp)
        val cosu = am / rl * (coseo1 - axnl + aynl * temp)
        var su = atan2(sinu, cosu)
        val sin2u = (cosu + cosu) * sinu
        val cos2u = 1.0 - 2.0 * sinu * sinu
        temp = 1.0 / pl
        val temp1 = 0.5 * J2 * temp
        val temp2 = temp1 * temp

        if (deep) {
            val cosisq = cosip * cosip
            con41 = 3.0 * cosisq - 1.0
            x1mth2 = 1.0 - cosisq
            x7thm1 = 7.0 * cosisq - 1.0
        }
        val mrt = rl * (1.0 - 1.5 * temp2 * betal * con41) + 0.5 * temp1 * x1mth2 * cos2u
        su -= 0.25 * temp2 * x7thm1 * sin2u
        val xnode = nodep + 1.5 * temp2 * cosip * sin2u
        val xinc = xincp + 1.5 * temp2 * cosip * sinip * cos2u
        val mvt = rdotl - nm * temp1 * x1mth2 * sin2u / XKE
        val rvdot = rvdotl + nm * temp1 * (x1mth2 * cos2u + 1.5 * con41) / XKE

        val sinsu = sin(su)
        val cossu = cos(su)
        val snod = sin(xnode)
        val cnod = cos(xnode)
        val sini = sin(xinc)
        val cosi = cos(xinc)
        val xmx = -snod * cosi
        val xmy = cnod * cosi
        val ux = xmx * sinsu + cnod * cossu
        val uy = xmy * sinsu + snod * cossu
        val uz = sini * sinsu
        val vx = xmx * cossu - cnod * sinsu
        val vy = xmy * cossu - snod * sinsu
        val vz = sini * cossu

        if (mrt < 1.0) throw Sgp4Exception(6, "Satellite has decayed")
        val mr = mrt * RADIUS_EARTH_KM
        return StateVector(
            mr * ux, mr * uy, mr * uz,
            (mvt * ux + rvdot * vx) * vkmpersec,
            (mvt * uy + rvdot * vy) * vkmpersec,
            (mvt * uz + rvdot * vz) * vkmpersec,
        )
    }

    /** Propagates to a UTC instant given in Unix milliseconds. */
    fun propagateAt(millis: Long): StateVector =
        propagate((TimeUtil.millisToJd(millis) - epochJd) * 1440.0)

    // ------------------------------------------------------------------ deep space

    private class DsCom {
        var snodm = 0.0; var cnodm = 0.0; var sinomm = 0.0; var cosomm = 0.0
        var sinim = 0.0; var cosim = 0.0; var emsq = 0.0; var nm = 0.0; var em = 0.0
        var s1 = 0.0; var s2 = 0.0; var s3 = 0.0; var s4 = 0.0; var s5 = 0.0
        var ss1 = 0.0; var ss2 = 0.0; var ss3 = 0.0; var ss4 = 0.0; var ss5 = 0.0
        var sz1 = 0.0; var sz3 = 0.0; var sz11 = 0.0; var sz13 = 0.0; var sz21 = 0.0
        var sz23 = 0.0; var sz31 = 0.0; var sz33 = 0.0
        var z1 = 0.0; var z3 = 0.0; var z11 = 0.0; var z13 = 0.0; var z21 = 0.0
        var z23 = 0.0; var z31 = 0.0; var z33 = 0.0
    }

    private fun dscom(epoch: Double, ep: Double, argpp: Double, tc: Double, inclp: Double, nodep: Double, np: Double): DsCom {
        val zes = 0.01675
        val zel = 0.05490
        val c1ss = 2.9864797e-6
        val c1l = 4.7968065e-7
        val zsinis = 0.39785416
        val zcosis = 0.91744867
        val zcosgs = 0.1945905
        val zsings = -0.98088458

        val r = DsCom()
        r.nm = np
        r.em = ep
        r.snodm = sin(nodep)
        r.cnodm = cos(nodep)
        r.sinomm = sin(argpp)
        r.cosomm = cos(argpp)
        r.sinim = sin(inclp)
        r.cosim = cos(inclp)
        r.emsq = r.em * r.em
        val betasq = 1.0 - r.emsq
        val rtemsq = sqrt(betasq)

        peo = 0.0; pinco = 0.0; plo = 0.0; pgho = 0.0; pho = 0.0
        val day = epoch + 18261.5 + tc / 1440.0
        val xnodce = (4.5236020 - 9.2422029e-4 * day) % TWOPI
        val stem = sin(xnodce)
        val ctem = cos(xnodce)
        val zcosil = 0.91375164 - 0.03568096 * ctem
        val zsinil = sqrt(1.0 - zcosil * zcosil)
        val zsinhl = 0.089683511 * stem / zsinil
        val zcoshl = sqrt(1.0 - zsinhl * zsinhl)
        val gam = 5.8351514 + 0.0019443680 * day
        var zx = 0.39785416 * stem / zsinil
        val zy = zcoshl * ctem + 0.91744867 * zsinhl * stem
        zx = atan2(zx, zy)
        zx = gam + zx - xnodce
        val zcosgl = cos(zx)
        val zsingl = sin(zx)

        var zcosg = zcosgs
        var zsing = zsings
        var zcosi = zcosis
        var zsini = zsinis
        var zcosh = r.cnodm
        var zsinh = r.snodm
        var cc = c1ss
        val xnoi = 1.0 / r.nm

        var ss6 = 0.0; var ss7 = 0.0
        var sz2 = 0.0; var sz12 = 0.0; var sz22 = 0.0; var sz32 = 0.0
        var s6 = 0.0; var s7 = 0.0
        var z2 = 0.0; var z12 = 0.0; var z22 = 0.0; var z32 = 0.0

        for (lsflg in 1..2) {
            val a1 = zcosg * zcosh + zsing * zcosi * zsinh
            val a3 = -zsing * zcosh + zcosg * zcosi * zsinh
            val a7 = -zcosg * zsinh + zsing * zcosi * zcosh
            val a8 = zsing * zsini
            val a9 = zsing * zsinh + zcosg * zcosi * zcosh
            val a10 = zcosg * zsini
            val a2 = r.cosim * a7 + r.sinim * a8
            val a4 = r.cosim * a9 + r.sinim * a10
            val a5 = -r.sinim * a7 + r.cosim * a8
            val a6 = -r.sinim * a9 + r.cosim * a10

            val x1 = a1 * r.cosomm + a2 * r.sinomm
            val x2 = a3 * r.cosomm + a4 * r.sinomm
            val x3 = -a1 * r.sinomm + a2 * r.cosomm
            val x4 = -a3 * r.sinomm + a4 * r.cosomm
            val x5 = a5 * r.sinomm
            val x6 = a6 * r.sinomm
            val x7 = a5 * r.cosomm
            val x8 = a6 * r.cosomm

            r.z31 = 12.0 * x1 * x1 - 3.0 * x3 * x3
            z32 = 24.0 * x1 * x2 - 6.0 * x3 * x4
            r.z33 = 12.0 * x2 * x2 - 3.0 * x4 * x4
            r.z1 = 3.0 * (a1 * a1 + a2 * a2) + r.z31 * r.emsq
            z2 = 6.0 * (a1 * a3 + a2 * a4) + z32 * r.emsq
            r.z3 = 3.0 * (a3 * a3 + a4 * a4) + r.z33 * r.emsq
            r.z11 = -6.0 * a1 * a5 + r.emsq * (-24.0 * x1 * x7 - 6.0 * x3 * x5)
            z12 = -6.0 * (a1 * a6 + a3 * a5) + r.emsq * (-24.0 * (x2 * x7 + x1 * x8) - 6.0 * (x3 * x6 + x4 * x5))
            r.z13 = -6.0 * a3 * a6 + r.emsq * (-24.0 * x2 * x8 - 6.0 * x4 * x6)
            r.z21 = 6.0 * a2 * a5 + r.emsq * (24.0 * x1 * x5 - 6.0 * x3 * x7)
            z22 = 6.0 * (a4 * a5 + a2 * a6) + r.emsq * (24.0 * (x2 * x5 + x1 * x6) - 6.0 * (x4 * x7 + x3 * x8))
            r.z23 = 6.0 * a4 * a6 + r.emsq * (24.0 * x2 * x6 - 6.0 * x4 * x8)
            r.z1 = r.z1 + r.z1 + betasq * r.z31
            z2 = z2 + z2 + betasq * z32
            r.z3 = r.z3 + r.z3 + betasq * r.z33
            r.s3 = cc * xnoi
            r.s2 = -0.5 * r.s3 / rtemsq
            r.s4 = r.s3 * rtemsq
            r.s1 = -15.0 * r.em * r.s4
            r.s5 = x1 * x3 + x2 * x4
            s6 = x2 * x3 + x1 * x4
            s7 = x2 * x4 - x1 * x3

            if (lsflg == 1) {
                r.ss1 = r.s1; r.ss2 = r.s2; r.ss3 = r.s3; r.ss4 = r.s4; r.ss5 = r.s5
                ss6 = s6; ss7 = s7
                r.sz1 = r.z1; sz2 = z2; r.sz3 = r.z3
                r.sz11 = r.z11; sz12 = z12; r.sz13 = r.z13
                r.sz21 = r.z21; sz22 = z22; r.sz23 = r.z23
                r.sz31 = r.z31; sz32 = z32; r.sz33 = r.z33
                zcosg = zcosgl
                zsing = zsingl
                zcosi = zcosil
                zsini = zsinil
                zcosh = zcoshl * r.cnodm + zsinhl * r.snodm
                zsinh = r.snodm * zcoshl - r.cnodm * zsinhl
                cc = c1l
            }
        }

        zmol = (4.7199672 + (0.22997150 * day - gam)) % TWOPI
        zmos = (6.2565837 + 0.017201977 * day) % TWOPI

        se2 = 2.0 * r.ss1 * ss6
        se3 = 2.0 * r.ss1 * ss7
        si2 = 2.0 * r.ss2 * sz12
        si3 = 2.0 * r.ss2 * (r.sz13 - r.sz11)
        sl2 = -2.0 * r.ss3 * sz2
        sl3 = -2.0 * r.ss3 * (r.sz3 - r.sz1)
        sl4 = -2.0 * r.ss3 * (-21.0 - 9.0 * r.emsq) * zes
        sgh2 = 2.0 * r.ss4 * sz32
        sgh3 = 2.0 * r.ss4 * (r.sz33 - r.sz31)
        sgh4 = -18.0 * r.ss4 * zes
        sh2 = -2.0 * r.ss2 * sz22
        sh3 = -2.0 * r.ss2 * (r.sz23 - r.sz21)
        ee2 = 2.0 * r.s1 * s6
        e3 = 2.0 * r.s1 * s7
        xi2 = 2.0 * r.s2 * z12
        xi3 = 2.0 * r.s2 * (r.z13 - r.z11)
        xl2 = -2.0 * r.s3 * z2
        xl3 = -2.0 * r.s3 * (r.z3 - r.z1)
        xl4 = -2.0 * r.s3 * (-21.0 - 9.0 * r.emsq) * zel
        xgh2 = 2.0 * r.s4 * z32
        xgh3 = 2.0 * r.s4 * (r.z33 - r.z31)
        xgh4 = -18.0 * r.s4 * zel
        xh2 = -2.0 * r.s2 * z22
        xh3 = -2.0 * r.s2 * (r.z23 - r.z21)
        return r
    }

    /** Lunar-solar periodics. Returns [ep, inclp, nodep, argpp, mp]. */
    private fun dpper(t: Double, init: Boolean, ep0: Double, inclp0: Double, nodep0: Double, argpp0: Double, mp0: Double): DoubleArray {
        var ep = ep0; var inclp = inclp0; var nodep = nodep0; var argpp = argpp0; var mp = mp0
        val zns = 1.19459e-5
        val zes = 0.01675
        val znl = 1.5835218e-4
        val zel = 0.05490

        var zm = if (init) zmos else zmos + zns * t
        var zf = zm + 2.0 * zes * sin(zm)
        var sinzf = sin(zf)
        var f2 = 0.5 * sinzf * sinzf - 0.25
        var f3 = -0.5 * sinzf * cos(zf)
        val ses = se2 * f2 + se3 * f3
        val sis = si2 * f2 + si3 * f3
        val sls = sl2 * f2 + sl3 * f3 + sl4 * sinzf
        val sghs = sgh2 * f2 + sgh3 * f3 + sgh4 * sinzf
        val shs = sh2 * f2 + sh3 * f3

        zm = if (init) zmol else zmol + znl * t
        zf = zm + 2.0 * zel * sin(zm)
        sinzf = sin(zf)
        f2 = 0.5 * sinzf * sinzf - 0.25
        f3 = -0.5 * sinzf * cos(zf)
        val sel = ee2 * f2 + e3 * f3
        val sil = xi2 * f2 + xi3 * f3
        val sll = xl2 * f2 + xl3 * f3 + xl4 * sinzf
        val sghl = xgh2 * f2 + xgh3 * f3 + xgh4 * sinzf
        val shll = xh2 * f2 + xh3 * f3

        var pe = ses + sel
        var pinc = sis + sil
        var pl = sls + sll
        var pgh = sghs + sghl
        var ph = shs + shll

        if (!init) {
            pe -= peo
            pinc -= pinco
            pl -= plo
            pgh -= pgho
            ph -= pho
            inclp += pinc
            ep += pe
            val sinip = sin(inclp)
            val cosip = cos(inclp)
            if (inclp >= 0.2) {
                ph /= sinip
                pgh -= cosip * ph
                argpp += pgh
                nodep += ph
                mp += pl
            } else {
                val sinop = sin(nodep)
                val cosop = cos(nodep)
                var alfdp = sinip * sinop
                var betdp = sinip * cosop
                val dalf = ph * cosop + pinc * cosip * sinop
                val dbet = -ph * sinop + pinc * cosip * cosop
                alfdp += dalf
                betdp += dbet
                nodep %= TWOPI
                // improved mode: keep node in [0, 2pi) is only done in 'a' mode
                var xls = mp + argpp + cosip * nodep
                val dls = pl + pgh - pinc * nodep * sinip
                xls += dls
                val xnoh = nodep
                nodep = atan2(alfdp, betdp)
                if (abs(xnoh - nodep) > PI) {
                    nodep = if (nodep < xnoh) nodep + TWOPI else nodep - TWOPI
                }
                mp += pl
                argpp = xls - mp - cosip * nodep
            }
        }
        return doubleArrayOf(ep, inclp, nodep, argpp, mp)
    }

    private fun dsinit(ds: DsCom, cosio: Double, eccsq: Double, xpidot: Double) {
        val q22 = 1.7891679e-6
        val q31 = 2.1460748e-6
        val q33 = 2.2123015e-7
        val root22 = 1.7891679e-6
        val root44 = 7.3636953e-9
        val root54 = 2.1765803e-9
        val rptim = 4.37526908801129966e-3
        val root32 = 3.7393792e-7
        val root52 = 1.1428639e-7
        val znl = 1.5835218e-4
        val zns = 1.19459e-5

        val nm = no
        var em = ecco
        var emsq = ds.emsq
        val inclm = inclo
        val sinim = ds.sinim
        val cosim = ds.cosim

        irez = 0
        if (nm < 0.0052359877 && nm > 0.0034906585) irez = 1
        if (nm >= 8.26e-3 && nm <= 9.24e-3 && em >= 0.5) irez = 2

        val ses = ds.ss1 * zns * ds.ss5
        val sis = ds.ss2 * zns * (ds.sz11 + ds.sz13)
        val sls = -zns * ds.ss3 * (ds.sz1 + ds.sz3 - 14.0 - 6.0 * emsq)
        val sghs = ds.ss4 * zns * (ds.sz31 + ds.sz33 - 6.0)
        var shs = -zns * ds.ss2 * (ds.sz21 + ds.sz23)
        if (inclm < 5.2359877e-2 || inclm > PI - 5.2359877e-2) shs = 0.0
        if (sinim != 0.0) shs /= sinim
        val sgs = sghs - cosim * shs

        dedt = ses + ds.s1 * znl * ds.s5
        didt = sis + ds.s2 * znl * (ds.z11 + ds.z13)
        dmdt = sls - znl * ds.s3 * (ds.z1 + ds.z3 - 14.0 - 6.0 * emsq)
        val sghl = ds.s4 * znl * (ds.z31 + ds.z33 - 6.0)
        var shll = -znl * ds.s2 * (ds.z21 + ds.z23)
        if (inclm < 5.2359877e-2 || inclm > PI - 5.2359877e-2) shll = 0.0
        domdt = sgs + sghl
        dnodt = shs
        if (sinim != 0.0) {
            domdt -= cosim / sinim * shll
            dnodt += shll / sinim
        }

        val theta = gsto % TWOPI

        if (irez != 0) {
            val aonv = (nm / XKE).pow(X2O3)
            if (irez == 2) {
                val cosisq = cosim * cosim
                val emo = em
                em = ecco
                val emsqo = emsq
                emsq = eccsq
                val eoc = em * emsq
                val g201 = -0.306 - (em - 0.64) * 0.440
                val g211: Double; val g310: Double; val g322: Double
                val g410: Double; val g422: Double; val g520: Double
                if (em <= 0.65) {
                    g211 = 3.616 - 13.2470 * em + 16.2900 * emsq
                    g310 = -19.302 + 117.3900 * em - 228.4190 * emsq + 156.5910 * eoc
                    g322 = -18.9068 + 109.7927 * em - 214.6334 * emsq + 146.5816 * eoc
                    g410 = -41.122 + 242.6940 * em - 471.0940 * emsq + 313.9530 * eoc
                    g422 = -146.407 + 841.8800 * em - 1629.014 * emsq + 1083.4350 * eoc
                    g520 = -532.114 + 3017.977 * em - 5740.032 * emsq + 3708.2760 * eoc
                } else {
                    g211 = -72.099 + 331.819 * em - 508.738 * emsq + 266.724 * eoc
                    g310 = -346.844 + 1582.851 * em - 2415.925 * emsq + 1246.113 * eoc
                    g322 = -342.585 + 1554.908 * em - 2366.899 * emsq + 1215.972 * eoc
                    g410 = -1052.797 + 4758.686 * em - 7193.992 * emsq + 3651.957 * eoc
                    g422 = -3581.690 + 16178.110 * em - 24462.770 * emsq + 12422.520 * eoc
                    g520 = if (em > 0.715) -5149.66 + 29936.92 * em - 54087.36 * emsq + 31324.56 * eoc
                    else 1464.74 - 4664.75 * em + 3763.64 * emsq
                }
                val g533: Double; val g521: Double; val g532: Double
                if (em < 0.7) {
                    g533 = -919.22770 + 4988.6100 * em - 9064.7700 * emsq + 5542.21 * eoc
                    g521 = -822.71072 + 4568.6173 * em - 8491.4146 * emsq + 5337.524 * eoc
                    g532 = -853.66600 + 4690.2500 * em - 8624.7700 * emsq + 5341.4 * eoc
                } else {
                    g533 = -37995.780 + 161616.52 * em - 229838.20 * emsq + 109377.94 * eoc
                    g521 = -51752.104 + 218913.95 * em - 309468.16 * emsq + 146349.42 * eoc
                    g532 = -40023.880 + 170470.89 * em - 242699.48 * emsq + 115605.82 * eoc
                }
                val sini2 = sinim * sinim
                val f220 = 0.75 * (1.0 + 2.0 * cosim + cosisq)
                val f221 = 1.5 * sini2
                val f321 = 1.875 * sinim * (1.0 - 2.0 * cosim - 3.0 * cosisq)
                val f322 = -1.875 * sinim * (1.0 + 2.0 * cosim - 3.0 * cosisq)
                val f441 = 35.0 * sini2 * f220
                val f442 = 39.3750 * sini2 * sini2
                val f522 = 9.84375 * sinim * (sini2 * (1.0 - 2.0 * cosim - 5.0 * cosisq) +
                    0.33333333 * (-2.0 + 4.0 * cosim + 6.0 * cosisq))
                val f523 = sinim * (4.92187512 * sini2 * (-2.0 - 4.0 * cosim + 10.0 * cosisq) +
                    6.56250012 * (1.0 + 2.0 * cosim - 3.0 * cosisq))
                val f542 = 29.53125 * sinim * (2.0 - 8.0 * cosim + cosisq * (-12.0 + 8.0 * cosim + 10.0 * cosisq))
                val f543 = 29.53125 * sinim * (-2.0 - 8.0 * cosim + cosisq * (12.0 + 8.0 * cosim - 10.0 * cosisq))
                val xno2 = nm * nm
                val ainv2 = aonv * aonv
                var temp1 = 3.0 * xno2 * ainv2
                var temp = temp1 * root22
                d2201 = temp * f220 * g201
                d2211 = temp * f221 * g211
                temp1 *= aonv
                temp = temp1 * root32
                d3210 = temp * f321 * g310
                d3222 = temp * f322 * g322
                temp1 *= aonv
                temp = 2.0 * temp1 * root44
                d4410 = temp * f441 * g410
                d4422 = temp * f442 * g422
                temp1 *= aonv
                temp = temp1 * root52
                d5220 = temp * f522 * g520
                d5232 = temp * f523 * g532
                temp = 2.0 * temp1 * root54
                d5421 = temp * f542 * g521
                d5433 = temp * f543 * g533
                xlamo = (mo + nodeo + nodeo - theta - theta) % TWOPI
                xfact = mdot + dmdt + 2.0 * (nodedot + dnodt - rptim) - no
                em = emo
                emsq = emsqo
            }
            if (irez == 1) {
                val g200 = 1.0 + emsq * (-2.5 + 0.8125 * emsq)
                val g310 = 1.0 + 2.0 * emsq
                val g300 = 1.0 + emsq * (-6.0 + 6.60937 * emsq)
                val f220 = 0.75 * (1.0 + cosim) * (1.0 + cosim)
                val f311 = 0.9375 * sinim * sinim * (1.0 + 3.0 * cosim) - 0.75 * (1.0 + cosim)
                var f330 = 1.0 + cosim
                f330 = 1.875 * f330 * f330 * f330
                del1 = 3.0 * nm * nm * aonv * aonv
                del2 = 2.0 * del1 * f220 * g200 * q22
                del3 = 3.0 * del1 * f330 * g300 * q33 * aonv
                del1 = del1 * f311 * g310 * q31 * aonv
                xlamo = (mo + nodeo + argpo - theta) % TWOPI
                xfact = mdot + xpidot - rptim + dmdt + domdt + dnodt - no
            }
            xli = xlamo
            xni = no
            atime = 0.0
        }
        @Suppress("UNUSED_VARIABLE") val unused = cosio
    }

    /** Deep-space secular effects and resonance integration. Returns [em, argpm, inclm, mm, nodem, nm]. */
    private fun dspace(t: Double, em0: Double, argpm0: Double, inclm0: Double, mm0: Double, nodem0: Double, nm0: Double): DoubleArray {
        val fasx2 = 0.13130908
        val fasx4 = 2.8843198
        val fasx6 = 0.37448087
        val g22 = 5.7686396
        val g32 = 0.95240898
        val g44 = 1.8014998
        val g52 = 1.0508330
        val g54 = 4.4108898
        val rptim = 4.37526908801129966e-3
        val stepp = 720.0
        val stepn = -720.0
        val step2 = 259200.0

        var nm = nm0
        var dndt: Double
        val theta = (gsto + t * rptim) % TWOPI
        val em = em0 + dedt * t
        val inclm = inclm0 + didt * t
        val argpm = argpm0 + domdt * t
        val nodem = nodem0 + dnodt * t
        var mm = mm0 + dmdt * t

        if (irez != 0) {
            if (atime == 0.0 || t * atime <= 0.0 || abs(t) < abs(atime)) {
                atime = 0.0
                xni = no
                xli = xlamo
            }
            val delt = if (t > 0.0) stepp else stepn
            var ft = 0.0
            var xndt: Double
            var xldot: Double
            var xnddt: Double
            while (true) {
                if (irez != 2) {
                    xndt = del1 * sin(xli - fasx2) + del2 * sin(2.0 * (xli - fasx4)) + del3 * sin(3.0 * (xli - fasx6))
                    xldot = xni + xfact
                    xnddt = del1 * cos(xli - fasx2) + 2.0 * del2 * cos(2.0 * (xli - fasx4)) + 3.0 * del3 * cos(3.0 * (xli - fasx6))
                    xnddt *= xldot
                } else {
                    val xomi = argpo + argpdot * atime
                    val x2omi = xomi + xomi
                    val x2li = xli + xli
                    xndt = d2201 * sin(x2omi + xli - g22) + d2211 * sin(xli - g22) +
                        d3210 * sin(xomi + xli - g32) + d3222 * sin(-xomi + xli - g32) +
                        d4410 * sin(x2omi + x2li - g44) + d4422 * sin(x2li - g44) +
                        d5220 * sin(xomi + xli - g52) + d5232 * sin(-xomi + xli - g52) +
                        d5421 * sin(xomi + x2li - g54) + d5433 * sin(-xomi + x2li - g54)
                    xldot = xni + xfact
                    xnddt = d2201 * cos(x2omi + xli - g22) + d2211 * cos(xli - g22) +
                        d3210 * cos(xomi + xli - g32) + d3222 * cos(-xomi + xli - g32) +
                        d5220 * cos(xomi + xli - g52) + d5232 * cos(-xomi + xli - g52) +
                        2.0 * (d4410 * cos(x2omi + x2li - g44) + d4422 * cos(x2li - g44) +
                            d5421 * cos(xomi + x2li - g54) + d5433 * cos(-xomi + x2li - g54))
                    xnddt *= xldot
                }
                if (abs(t - atime) >= stepp) {
                    xli = xli + xldot * delt + xndt * step2
                    xni = xni + xndt * delt + xnddt * step2
                    atime += delt
                } else {
                    ft = t - atime
                    break
                }
            }
            nm = xni + xndt * ft + xnddt * ft * ft * 0.5
            val xl = xli + xldot * ft + xndt * ft * ft * 0.5
            mm = if (irez != 1) xl - 2.0 * nodem + 2.0 * theta else xl - nodem - argpm + theta
            dndt = nm - no
            nm = no + dndt
        }
        return doubleArrayOf(em, argpm, inclm, mm, nodem, nm)
    }
}
