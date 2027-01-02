package com.pt2vhf.sattool.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OmmTest {
    private val header = "OBJECT_NAME,OBJECT_ID,EPOCH,MEAN_MOTION,ECCENTRICITY,INCLINATION,RA_OF_ASC_NODE,ARG_OF_PERICENTER,MEAN_ANOMALY,EPHEMERIS_TYPE,CLASSIFICATION_TYPE,NORAD_CAT_ID,ELEMENT_SET_NO,REV_AT_EPOCH,BSTAR,MEAN_MOTION_DOT,MEAN_MOTION_DDOT"

    /** SO-131 (UNNE-1B / HADES-E2), six-digit NORAD id: CelesTrak CSV of 01/01/2027 vs the Space-Track TLE (via SatNOGS); eccentricity truncated like CelesTrak (Space-Track rounds to 0000412). */
    @Test fun so131SixDigitBecomesAlpha5() {
        val csv = header + "\nUNNE-1B (HADES-E2),2026-227CP,2026-12-31T15:41:02.697216,15.20190134,.00004116,97.4320,73.7455,172.9169,187.2072,0,U,101101,999,1380,.69300943E-3,.14959E-3,0\n"
        val t = Omm.parseCsv(csv).single()
        assertEquals("1 A1101U 26227CP  26365.65350344  .00014959  00000+0  69301-3 0  9993", t.line1)
        assertEquals("2 A1101  97.4320  73.7455 0000411 172.9169 187.2072 15.20190134 13807", t.line2)
        assertEquals(101101, t.catalogNumber)
        assertEquals("UNNE-1B (HADES-E2)", t.name)
    }

    @Test fun alpha5Encoding() {
        assertEquals("25544", Omm.encodeCatalog(25544))
        assertEquals("A1101", Omm.encodeCatalog(101101))
        assertEquals("J0000", Omm.encodeCatalog(180000)) // I is skipped
        assertEquals("Z9999", Omm.encodeCatalog(339999))
        assertNull(Omm.encodeCatalog(340000))
    }

    @Test fun negativeAndSmallValues() {
        assertEquals("-11606-4", Omm.impliedExp(-0.11606e-4))
        assertEquals(" 00000+0", Omm.impliedExp(0.0))
        assertEquals(" 10000+1", Omm.impliedExp(1.0))
        assertEquals("26001.00000000", Omm.tleEpoch("2026-01-01T00:00:00"))
        assertEquals("24366.50000000", Omm.tleEpoch("2024-12-31T12:00:00.000"))
    }
}
