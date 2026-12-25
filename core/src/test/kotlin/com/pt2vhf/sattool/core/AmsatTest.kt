package com.pt2vhf.sattool.core

import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress

class AmsatTest {
    private fun e(name: String, norad: Int?, status: AmsatState?, last: Long?, counts: Map<AmsatState, Int> = emptyMap()) =
        AmsatEntry(name, name.replace('_', ' '), norad, listOf(Amsat.key(name.substringBefore("_["))),
            name.substringAfter("_[", "").removeSuffix("]").replace('_', ' '), status, last, counts)

    // From the real summary.php/catalog.php of 25/12/2026.
    private val all = listOf(
        e("AO-7_[U/v]", 7530, AmsatState.HEARD, 300, mapOf(AmsatState.HEARD to 13)),
        e("AO-7_[V/a]", 7530, AmsatState.NOT_HEARD, 200, mapOf(AmsatState.NOT_HEARD to 3)),
        e("ISS_[FM]", 25544, AmsatState.NOT_HEARD, 100, mapOf(AmsatState.NOT_HEARD to 14)),
        e("ISS_[SSTV]", 25544, AmsatState.NOT_HEARD, 90, mapOf(AmsatState.NOT_HEARD to 1)),
        e("ISS_[Crew]", 25544, null, null),
        e("PO-101_[FM]", 43678, null, null),
        e("RS40S_[SSTV]", null, AmsatState.HEARD, 50, mapOf(AmsatState.HEARD to 2)),
    )

    @Test fun keys() {
        assertEquals("AO7", Amsat.key("AO-07"))
        assertTrue("ISS" in Amsat.tleKeys("ISS (ZARYA)"))
        assertTrue("RS44" in Amsat.tleKeys("RS-44 & BREEZE-KM R/B"))
        assertTrue("RS40S" in Amsat.tleKeys("UMKA-1 (RS40S)"))
    }

    @Test fun matchByNoradThenName() {
        assertEquals(2, Amsat.entriesFor(7530, "AO-07", all).size)
        assertEquals("RS40S_[SSTV]", Amsat.entriesFor(57172, "UMKA-1 (RS40S)", all).single().name)
        assertTrue(Amsat.entriesFor(22825, "AO-27", all).isEmpty())
        assertNull(Amsat.badge(Amsat.entriesFor(22825, "AO-27", all), null))
    }

    @Test fun badgeFollowsSelectedMode() {
        val ao7 = Amsat.entriesFor(7530, "AO-07", all)
        assertEquals(AmsatState.HEARD, Amsat.badge(ao7, null)!!.state)            // best of both modes
        assertEquals(AmsatState.HEARD, Amsat.badge(ao7, "Mode B transponder USB")!!.state)
        val po101 = Amsat.badge(Amsat.entriesFor(43678, "PO-101", all), "FM repeater FM")!!
        assertNull(po101.state)                                                    // listed, no reports
        val iss = Amsat.badge(Amsat.entriesFor(25544, "ISS (ZARYA)", all), "SSTV FM")!!
        assertEquals("ISS_[SSTV]", iss.entry.name)
    }

    @Test fun onlyNotHeard() {
        assertTrue(Amsat.onlyNotHeard(Amsat.entriesFor(25544, "ISS (ZARYA)", all)))
        assertFalse(Amsat.onlyNotHeard(Amsat.entriesFor(7530, "AO-07", all)))
        assertFalse(Amsat.onlyNotHeard(Amsat.entriesFor(43678, "PO-101", all)))   // no reports is not "not heard"
        assertFalse(Amsat.onlyNotHeard(emptyList()))
    }

    @Test fun inUse30() {
        val a = e("SO-50_[FM]", 27607, AmsatState.NOT_HEARD, 500).copy(lastInUseMillis = 400)
        val b = e("AO-7_[V/a]", 7530, null, null).copy(lastInUseMillis = 100)
        assertEquals(400L, Amsat.lastInUse(listOf(a, b)))
        assertNull(Amsat.lastInUse(listOf(e("PO-101_[FM]", 43678, null, null))))
    }

    @Test fun reportJson() {
        val j = AmsatReport("SO-50_[FM]", AmsatState.HEARD, " pt2vhf ", "gh64", 1_798_160_400_123L).toJson()
        assertEquals("{\"name\":\"SO-50_[FM]\",\"report\":\"Heard\",\"callsign\":\"PT2VHF\",\"grid_square\":\"GH64\",\"observation_time\":\"2026-12-25T01:00:00Z\"}", j)
    }

    /** Submission against a local mock server: never against the real AMSAT API. */
    @Test fun submitToMockServer() {
        var body = ""; var ua = ""; var ct = ""
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/v1/reports.php") { ex ->
            body = ex.requestBody.bufferedReader().readText()
            ua = ex.requestHeaders.getFirst("User-Agent"); ct = ex.requestHeaders.getFirst("Content-Type")
            val ok = body.contains("\"callsign\":\"PT2VHF\"")
            val resp = if (ok) "{\"data\":{\"id\":1,\"correction\":true}}" else "{\"error\":{\"code\":\"invalid_callsign\",\"message\":\"Bad callsign\",\"status\":422}}"
            ex.sendResponseHeaders(if (ok) 201 else 422, resp.length.toLong()); ex.responseBody.use { it.write(resp.toByteArray()) }
        }
        server.start()
        try {
            val c = AmsatReportClient("http://127.0.0.1:${server.address.port}/api/v1", "PT2VHF-SatTool-Android/test")
            val ok = c.submit(AmsatReport("SO-50_[FM]", AmsatState.HEARD, "PT2VHF", "GH64", 1_798_160_400_000L))
            assertTrue(ok.ok); assertEquals(201, ok.httpCode); assertTrue(ok.correction)
            assertEquals("PT2VHF-SatTool-Android/test", ua); assertEquals("application/json", ct)
            assertTrue(body.contains("\"observation_time\":\"2026-12-25T01:00:00Z\""))
            val bad = c.submit(AmsatReport("SO-50_[FM]", AmsatState.HEARD, "X", "GH64", 1_798_160_400_000L))
            assertFalse(bad.ok); assertEquals(422, bad.httpCode); assertEquals("Bad callsign", bad.message)
        } finally { server.stop(0) }
    }
}
