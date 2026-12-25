package com.pt2vhf.sattool.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PassAndDopplerTest {
    private val iss = Tle(
        "ISS (ZARYA)",
        "1 25544U 98067A   24001.50000000  .00016717  00000-0  30472-3 0  9990",
        "2 25544  51.6416 247.4627 0006703 130.5360 325.0288 15.50377579432501",
    )
    private val brasilia = Observer(-15.79, -47.88, 1100.0)

    @Test
    fun issPassesAreSane() {
        val tr = Tracker(iss)
        val passes = PassPredictor(tr, brasilia).nextPasses(iss.epochMillis, hours = 48.0)
        assertTrue("expected several passes, got ${passes.size}", passes.size in 4..20)
        for (p in passes) {
            assertTrue(p.durationMillis in 30_000L..12 * 60_000L)
            assertTrue(p.maxElevationDeg in 0.0..90.0)
            assertTrue(p.tcaMillis in p.aosMillis..p.losMillis)
            assertTrue(p.stars in 1..5)
            if (p.maxElevationDeg >= 60) assertEquals(5, p.stars)
            // AOS/LOS elevations close to zero
            assertEquals(0.0, tr.elevation(brasilia, p.aosMillis), 0.5)
            assertEquals(0.0, tr.elevation(brasilia, p.losMillis), 0.5)
        }
        // consecutive passes don't overlap
        passes.zipWithNext().forEach { (a, b) -> assertTrue(b.aosMillis > a.losMillis) }
    }

    @Test
    fun issAltitudeAndSpeed() {
        val p = Tracker(iss).position(brasilia, iss.epochMillis)
        assertTrue(p.altKm in 380.0..440.0)
        assertTrue(p.velocityKmS in 7.5..7.8)
        assertTrue(p.latDeg in -52.0..52.0)
    }

    @Test
    fun dopplerSigns() {
        // approaching (negative range-rate) -> higher received frequency
        assertTrue(Doppler.downlinkHz(145_800_000, -7.0) > 145_800_000)
        assertTrue(Doppler.uplinkHz(437_800_000, -7.0) < 437_800_000)
        assertEquals(3404.0, Doppler.shiftHz(145_800_000, -7.0).toDouble(), 2.0)
        assertEquals("145.800.000", Doppler.formatMHz(145_800_000))
    }

    @Test
    fun adifAndGrid() {
        assertEquals("GH64", Maidenhead.fromLatLon(-15.79, -47.88, 4))
        val q = Qso(1, 1704110400000L, "py2abc", "FM", "SO-50", 436_795_000, 145_850_000, gridsquare = "GG66")
        val rec = Adif.record(q, "PT2VHF")
        assertTrue(rec.contains("<CALL:6>PY2ABC"))
        assertTrue(rec.contains("<PROP_MODE:3>SAT"))
        assertTrue(rec.contains("<SAT_NAME:5>SO-50"))
        assertTrue(rec.contains("<QSO_DATE:8>20240101"))
        assertTrue(rec.contains("<BAND:4>70cm"))
        assertTrue(rec.contains("<BAND_RX:2>2m"))
    }

    @Test
    fun endedPassesLeaveTheListAtLos() {
        val passes = PassPredictor(Tracker(iss), brasilia).nextPasses(iss.epochMillis, hours = 24.0)
        val first = passes.first()
        // During the pass it stays; at LOS it is gone and the next pass of the same satellite remains.
        assertEquals(passes, passes.notEnded(first.aosMillis + 1_000L))
        assertEquals(passes, passes.notEnded(first.losMillis - 1L))
        assertEquals(passes.drop(1), passes.notEnded(first.losMillis))
        assertTrue(passes.notEnded(passes.last().losMillis).isEmpty())
    }
}
