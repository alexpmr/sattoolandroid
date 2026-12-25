package com.pt2vhf.sattool.core.sdr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Collections
import kotlin.concurrent.thread

class RtlTcpSourceTest {
    @Test
    fun sendsTunerCommandsAndReadsIq() {
        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        val commands = Collections.synchronizedList(ArrayList<Pair<Int, Int>>())
        val t = thread {
            server.accept().use { s ->
                val out = DataOutputStream(s.getOutputStream())
                out.writeInt(0x52544c30); out.writeInt(5); out.writeInt(29)
                val iq = ByteArray(960_000 / 50 * 2) { if (it % 2 == 0) 255.toByte() else 0 }
                repeat(3) { out.write(iq) }
                out.flush()
                val input = DataInputStream(s.getInputStream())
                runCatching { while (true) commands += input.readUnsignedByte() to input.readInt() }
            }
        }
        val src = RtlTcpSource("127.0.0.1", server.localPort)
        src.open(437_680_000, TunerSettings(gainTenthsDb = 297, ppm = 52, biasTee = true))
        val i = FloatArray(src.rate / 50)
        val q = FloatArray(src.rate / 50)
        src.read(i, q)
        assertEquals(0.996f, i[0], 0.01f)
        assertEquals(-0.996f, q[0], 0.01f)
        src.apply(TunerSettings())
        src.tune(145_800_000)
        Thread.sleep(200)
        src.close()
        t.join(2_000)
        server.close()
        val expected = listOf(
            0x02 to 960_000, 0x05 to 52, 0x0e to 1, 0x03 to 1, 0x04 to 297, 0x01 to 437_680_000,
            0x05 to 0, 0x0e to 0, 0x03 to 0, 0x01 to 145_800_000,
        )
        assertEquals(expected, commands.toList())
    }

    @Test
    fun usbDriverRequestAndErrors() {
        assertEquals("iqsrc://-a 127.0.0.1 -p 1234 -s 960000 -f 437680000 -g 0", UsbDriver.uri(1234, 437_680_000))
        assertEquals(SdrError.NO_DONGLE, SdrError.fromDriver(-4))
        assertEquals(SdrError.NOT_AUTHORIZED, SdrError.fromDriver(2))
        assertEquals(SdrError.DRIVER_CLOSED, SdrError.fromDriver(null))
        assertTrue(UsbDriver.freeLoopbackPort() > 0)
    }
}
