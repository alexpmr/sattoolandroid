package com.pt2vhf.sattool.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PassStatusTest {
    private val pass = Pass(25544, "ISS", aosMillis = 100_000, losMillis = 700_000, tcaMillis = 400_000,
        aosAzimuthDeg = 200.0, losAzimuthDeg = 40.0, maxElevationDeg = 62.0, maxElevationAzimuthDeg = 120.0,
        visible = false, track = emptyList())

    @Test
    fun countsDownToAosThenToLos() {
        val before = pass.statusAt(95_000, -2.0)
        assertEquals(PassPhase.BEFORE, before.phase)
        assertEquals(5_000L, before.remainingMillis)
        assertTrue(before.aosImminent)
        val during = pass.statusAt(500_000, 40.0)
        assertEquals(PassPhase.DURING, during.phase)
        assertEquals(200_000L, during.remainingMillis)
        assertFalse(during.rising)
        assertEquals(0.666f, during.progress, 0.01f)
        assertEquals(PassPhase.AFTER, pass.statusAt(800_000, -5.0).phase)
    }

    @Test
    fun locatorRoundTrip() {
        val (lat, lon) = Maidenhead.toLatLon("GH64fe")!!
        assertEquals("GH64fe", Maidenhead.fromLatLon(lat, lon))
        assertEquals(null, Maidenhead.toLatLon("ZZ99"))
    }
}
