package com.pt2vhf.sattool.core.aprs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class AfskTest {
    private val frame = Ax25.uiFrame("APRS", "PT2VHF-7", listOf("ARISS"), "!1547.63S/04752.97W-SAT Tool test")

    @Test
    fun decodesItsOwnAfskInSmallBlocks() {
        val audio = FloatArray(4_800) + Ax25.modulate(frame) + FloatArray(4_800)
        val demod = AfskDemodulator()
        val out = ArrayList<ByteArray>()
        var n = 0
        while (n < audio.size) {
            val c = minOf(960, audio.size - n)
            out += demod.process(audio.copyOfRange(n, n + c), c)
            n += c
        }
        assertEquals(1, out.size)
        assertEquals("PT2VHF-7>APRS,ARISS:!1547.63S/04752.97W-SAT Tool test", Ax25.toText(out[0]))
    }

    @Test
    fun survivesNoise() {
        val rnd = Random(7)
        val clean = Ax25.modulate(frame)
        val audio = FloatArray(clean.size) { clean[it] + (rnd.nextFloat() - 0.5f) * 0.3f }
        val out = AfskDemodulator().process(audio)
        assertEquals(1, out.size)
    }

    @Test
    fun rejectsABadChecksum() {
        val bad = Ax25.modulate(frame).also { for (k in 14_000 until 14_400) it[k] = (kotlin.math.sin(k * 2 * Math.PI * 1_200 / 48_000) * 0.5).toFloat() }
        assertTrue(AfskDemodulator().process(bad).isEmpty())
    }

    @Test
    fun crcMatchesTheKnownValue() {
        // CRC-16/X-25 of "123456789" is 0x906E
        assertEquals(0x906E, Ax25.crcX25("123456789".toByteArray()))
    }
}
