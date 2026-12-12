package com.pt2vhf.sattool.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reference values from Vallado et al., "Revisiting Spacetrack Report #3" verification set (tcppver.out). */
class Sgp4Test {

    private fun check(sv: StateVector, exp: DoubleArray, posTolKm: Double = 1e-3, velTol: Double = 1e-6) {
        assertEquals(exp[0], sv.x, posTolKm)
        assertEquals(exp[1], sv.y, posTolKm)
        assertEquals(exp[2], sv.z, posTolKm)
        assertEquals(exp[3], sv.vx, velTol)
        assertEquals(exp[4], sv.vy, velTol)
        assertEquals(exp[5], sv.vz, velTol)
    }

    @Test
    fun nearEarth00005() {
        val tle = Tle(
            "TEST 5",
            "1 00005U 58002B   00179.78495062  .00000023  00000-0  28098-4 0  4753",
            "2 00005  34.2682 348.7242 1859667 331.7664  19.3264 10.82419157413667",
        )
        val s = Sgp4(tle)
        check(s.propagate(0.0), doubleArrayOf(7022.46529266, -1400.08296755, 0.03995155, 1.893841015, 6.405893759, 4.534807250))
        check(s.propagate(360.0), doubleArrayOf(-7154.03120202, -3783.17682504, -3536.19412294, 4.741887409, -4.151817765, -2.093935425))
    }

    @Test
    fun deepSpace11801() {
        val tle = Tle(
            "TEST 11801",
            "1 11801U          80230.29629788  .01431103  00000-0  14311-1 0    13",
            "2 11801  46.7916 230.4354 7318036  47.4722  10.4117  2.28537848    13",
        )
        val s = Sgp4(tle)
        check(s.propagate(0.0), doubleArrayOf(7473.37066650, 428.95261765, 5828.74786377, 5.107155391, 6.444680305, -0.186133297), 1e-2, 1e-5)
    }

    @Test
    fun geosynchronous28626() {
        val tle = Tle(
            "TEST GEO",
            "1 28626U 05008A   06176.46683397 -.00000205  00000-0  10000-3 0  2190",
            "2 28626   0.0019 286.9433 0000335  13.7918  55.6504  1.00270176  4891",
        )
        val s = Sgp4(tle)
        check(s.propagate(0.0), doubleArrayOf(42080.71852213, -2646.86387436, 0.81851294, 0.193105177, 3.068688251, 0.000438449), 1e-2, 1e-5)
        // sanity over a day: stays at GEO radius
        val sv = s.propagate(1440.0)
        val r = Math.sqrt(sv.x * sv.x + sv.y * sv.y + sv.z * sv.z)
        assertTrue(r in 42000.0..42300.0)
    }

    @Test
    fun tleParsing() {
        val text = """
            ISS (ZARYA)
            1 25544U 98067A   24001.50000000  .00016717  00000-0  30472-3 0  9990
            2 25544  51.6416 247.4627 0006703 130.5360 325.0288 15.50377579432501
        """.trimIndent()
        val list = Tle.parseMany(text)
        assertEquals(1, list.size)
        val t = list[0]
        assertEquals("ISS (ZARYA)", t.name)
        assertEquals(25544, t.catalogNumber)
        assertEquals(2024, t.epochYear)
        assertEquals(0.30472e-3, t.bstar, 1e-12)
        assertEquals(0.0006703, t.eccentricity, 1e-12)
        // 2024-01-01 12:00 UTC
        assertEquals(1704110400000L, t.epochMillis)
    }

    @Test
    fun julianDateJan0() {
        assertEquals(2451543.5, Tle.julianDateOfJan0(2000), 1e-9)
    }
}
