package com.pt2vhf.sattool.core.station

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Collections
import kotlin.concurrent.thread

class HamlibTest {
    /** Minimal rigctld/rotctld: answers each command line like the real daemons. */
    private fun fakeDaemon(log: MutableList<String>): ServerSocket {
        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        thread(isDaemon = true) {
            server.accept().use { s ->
                val input = s.getInputStream().bufferedReader()
                val out = s.getOutputStream()
                while (true) {
                    val line = input.readLine() ?: break
                    log += line
                    val reply = when {
                        line == "f" -> "145800000\n"
                        line == "t" -> "0\n"
                        line == "p" -> "123.4\n45.6\n"
                        line.startsWith("P 999") -> "RPRT -1\n"
                        else -> "RPRT 0\n"
                    }
                    out.write(reply.toByteArray()); out.flush()
                }
            }
        }
        return server
    }

    @Test
    fun rigFollowsDopplerWithoutRepeatingCommands() {
        val log = Collections.synchronizedList(ArrayList<String>())
        val server = fakeDaemon(log)
        val rig = Rigctld(HamlibLink("127.0.0.1", server.localPort))
        assertEquals(145_800_000L, rig.probe())
        rig.setRx(437_800_000, "FM")
        rig.setRx(437_800_004, "FM") // under the 10 Hz threshold: nothing sent
        rig.setTx(145_990_000, "FM")
        rig.close()
        Thread.sleep(100)
        assertEquals(listOf("f", "F 437800000", "M FM 15000", "t", "S 1 VFOB", "I 145990000", "X FM 15000"), log.toList())
    }

    @Test
    fun rotorReadsAndMoves() {
        val log = Collections.synchronizedList(ArrayList<String>())
        val server = fakeDaemon(log)
        val rot = Rotctld(HamlibLink("127.0.0.1", server.localPort))
        assertEquals(123.4 to 45.6, rot.position())
        rot.move(370.0, -3.0)
        assertThrows(HamlibRefused::class.java) { rot.move(999.0, 10.0, azMax = 1000.0) }
        rot.close()
        Thread.sleep(100)
        assertEquals("P 360.0 0.0", log[1])
    }

    @Test
    fun parsesAddresses() {
        assertEquals("192.168.0.10" to 4533, parseHostPort("192.168.0.10", 4533))
        assertEquals("pi.local" to 4532, parseHostPort(" pi.local:4532 ", 4533))
        assertNull(parseHostPort("host:abc", 4532))
        assertNull(parseHostPort("", 4532))
    }
}
