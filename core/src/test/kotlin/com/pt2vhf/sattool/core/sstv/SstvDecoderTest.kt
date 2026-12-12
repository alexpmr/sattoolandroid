package com.pt2vhf.sattool.core.sstv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Synthesises SSTV audio from a test card and checks the decoder recovers it. */
class SstvDecoderTest {

    private class Encoder(val rate: Double, val clockError: Double = 0.0) {
        val out = ArrayList<Float>()
        private var phase = 0.0
        private var tAcc = 0.0
        fun tone(freq: Double, ms: Double) {
            tAcc += ms * (1 + clockError) * rate / 1000.0
            val n = tAcc.toInt()
            tAcc -= n
            repeat(n) {
                phase += 2 * PI * freq / rate
                out += (0.5 * sin(phase)).toFloat()
            }
        }
        fun vis(code: Int) {
            tone(1900.0, 300.0); tone(1200.0, 10.0); tone(1900.0, 300.0); tone(1200.0, 30.0)
            var ones = 0
            for (b in 0 until 7) { val one = (code shr b) and 1 == 1; if (one) ones++; tone(if (one) 1100.0 else 1300.0, 30.0) }
            tone(if (ones % 2 == 1) 1100.0 else 1300.0, 30.0)
            tone(1200.0, 30.0)
        }
    }

    private fun card(w: Int, h: Int, x: Int, y: Int): Triple<Int, Int, Int> {
        // coloured vertical bars over a horizontal gradient
        val bar = x * 6 / w
        val r = if (bar in listOf(0, 1, 4)) 220 else 30
        val g = if (bar in listOf(0, 2, 3)) 220 else 30
        val b = if (bar in listOf(0, 3, 5)) 220 else 30
        val k = 0.5 + 0.5 * y / h
        return Triple((r * k).roundToInt(), (g * k).roundToInt(), (b * k).roundToInt())
    }

    private fun f(v: Double) = 1500.0 + v.coerceIn(0.0, 255.0) / 255.0 * 800.0

    private fun ycc(r: Int, g: Int, b: Int): Triple<Double, Double, Double> {
        val y = 16 + (65.481 * r + 128.553 * g + 24.966 * b) / 255.0
        val cb = 128 + (-37.797 * r - 74.203 * g + 112.0 * b) / 255.0
        val cr = 128 + (112.0 * r - 93.786 * g - 18.214 * b) / 255.0
        return Triple(y, cb, cr)
    }

    private fun encode(m: SstvMode, rate: Double, clockError: Double): FloatArray {
        val e = Encoder(rate, clockError)
        e.tone(0.0, 0.0)
        repeat(1) { e.tone(1500.0, 200.0) } // some noise-free lead-in
        e.vis(m.vis)
        if (m.startOffsetMs > 0) e.tone(1200.0, m.startOffsetMs)
        for (line in 0 until m.lines) {
            for (seg in m.segments) {
                val ch = seg.channel
                if (ch == null) {
                    val freq = when {
                        seg.isSync -> 1200.0
                        m.name == "Robot 36" && seg.durationMs == 9.0 -> 1200.0
                        m.name == "Robot 36" && seg.durationMs == 4.5 -> if (seg === m.segments[3]) 1500.0 else 2300.0
                        m.name == "Robot 36" && seg.durationMs == 1.5 -> 1900.0
                        else -> 1500.0
                    }
                    e.tone(freq, seg.durationMs)
                    continue
                }
                val px = seg.durationMs / m.width
                for (x in 0 until m.width) {
                    val row = line * m.rowsPerLine + if (ch == Channel.Y1) 1 else 0
                    val (r, g, b) = card(m.width, m.height, x, row)
                    val (y, cb, cr) = ycc(r, g, b)
                    // chroma: average of the two rows' values is fine for a vertical-bar card
                    val v = when (ch) {
                        Channel.R -> r.toDouble(); Channel.G -> g.toDouble(); Channel.B -> b.toDouble()
                        Channel.Y0, Channel.Y1 -> y
                        Channel.CB -> cb
                        Channel.CR -> cr
                    }
                    e.tone(f(v), px)
                }
            }
        }
        e.tone(1500.0, 300.0)
        val rnd = Random(1)
        return FloatArray(e.out.size) { e.out[it] + (rnd.nextFloat() - 0.5f) * 0.1f }
    }

    private fun check(mode: SstvMode, clockError: Double = 0.0, rate: Int = 44100) {
        val audio = encode(mode, rate.toDouble(), clockError)
        var detected: SstvMode? = null
        var result: IntArray? = null
        var complete = false
        val dec = SstvDecoder(rate, object : SstvDecoder.Listener {
            override fun onModeDetected(mode: SstvMode) { detected = mode }
            override fun onImageComplete(mode: SstvMode, pixels: IntArray, complete: Boolean) { result = pixels; complete2(complete) }
            fun complete2(c: Boolean) { complete = c }
        })
        var i = 0
        val chunk = 4096
        while (i < audio.size) {
            val n = minOf(chunk, audio.size - i)
            dec.process(audio.copyOfRange(i, i + n))
            i += n
        }
        assertEquals(mode.name, detected?.name)
        assertNotNull("image not finished", result)
        assertTrue(complete)
        val px = result!!
        var err = 0.0
        var count = 0
        // skip a margin around bar edges where FM filtering smears values
        for (y in 4 until mode.height - 4 step 3) for (x in 0 until mode.width step 2) {
            val bar = x * 6.0 / mode.width
            if (abs(bar - bar.roundToInt()) < 0.08) continue
            val (r, g, b) = card(mode.width, mode.height, x, y)
            val p = px[y * mode.width + x]
            err += abs(((p shr 16) and 255) - r) + abs(((p shr 8) and 255) - g) + abs((p and 255) - b)
            count += 3
        }
        val mae = err / count
        println("SSTV ${mode.name}: MAE=$mae")
        assertTrue("${mode.name}: mean abs error $mae", mae < 22.0)
    }

    @Test fun pd120() = check(SstvMode.byName("PD120")!!)
    @Test fun pd90WithClockError() = check(SstvMode.byName("PD90")!!, clockError = 0.0004)
    @Test fun robot36() = check(SstvMode.ROBOT36, rate = 48000)
    @Test fun martin1() = check(SstvMode.byName("Martin 1")!!)
    @Test fun scottie1() = check(SstvMode.byName("Scottie 1")!!, clockError = -0.0003)
}
