package com.pt2vhf.sattool.core.aprs

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * AFSK 1200 (Bell 202) → HDLC → AX.25, for APRS and the ISS digipeater straight from the RTL-SDR audio.
 * Same method as the SAT Tool for Windows (sat_tool/ax25.py): non-coherent mark/space correlation and a
 * simple PLL for the bit clock.
 */
object Ax25 {
    const val MARK_HZ = 1200.0
    const val SPACE_HZ = 2200.0
    const val BAUD = 1200.0

    fun crcX25(data: ByteArray, length: Int = data.size): Int {
        var crc = 0xFFFF
        for (n in 0 until length) {
            crc = crc xor (data[n].toInt() and 0xFF)
            repeat(8) { crc = if (crc and 1 != 0) (crc ushr 1) xor 0x8408 else crc ushr 1 }
        }
        return crc xor 0xFFFF
    }

    fun fcsOk(frame: ByteArray): Boolean {
        if (frame.size < 3) return false
        val fcs = (frame[frame.size - 2].toInt() and 0xFF) or ((frame[frame.size - 1].toInt() and 0xFF) shl 8)
        return crcX25(frame, frame.size - 2) == fcs
    }

    private fun decodeAddress(raw: ByteArray, at: Int): String {
        val call = buildString { for (k in 0 until 6) append(((raw[at + k].toInt() and 0xFF) shr 1).toChar()) }.trim()
        val ssid = ((raw[at + 6].toInt() and 0xFF) shr 1) and 0x0F
        return if (ssid != 0) "$call-$ssid" else call
    }

    /** TNC2 text: SOURCE>DEST,PATH:info. */
    fun toText(frame: ByteArray): String {
        val addrs = ArrayList<String>()
        var i = 0
        while (i + 7 <= frame.size) {
            val repeated = i >= 14 && (frame[i + 6].toInt() and 0x80) != 0
            addrs += decodeAddress(frame, i) + if (repeated) "*" else ""
            val last = frame[i + 6].toInt() and 1
            i += 7
            if (last != 0) break
        }
        if (addrs.size < 2) return frame.joinToString("") { "%02x".format(it) }
        val info = if (i + 2 <= frame.size) frame.copyOfRange(i + 2, frame.size) else ByteArray(0)
        val head = addrs[1] + ">" + addrs[0] + if (addrs.size > 2) "," + addrs.drop(2).joinToString(",") else ""
        return head + ":" + String(info, Charsets.ISO_8859_1)
    }

    private fun encodeAddress(call: String, last: Boolean): ByteArray {
        val base = call.uppercase().substringBefore('-')
        val ssid = call.substringAfter('-', "0").toIntOrNull() ?: 0
        val out = ByteArray(7)
        val padded = base.padEnd(6).take(6)
        for (k in 0 until 6) out[k] = (padded[k].code shl 1).toByte()
        out[6] = (0x60 or ((ssid and 0x0F) shl 1) or if (last) 1 else 0).toByte()
        return out
    }

    /** UI frame without the FCS, as the decoder returns it. */
    fun uiFrame(dest: String, source: String, path: List<String>, info: String): ByteArray {
        val calls = listOf(dest, source) + path
        val addr = calls.mapIndexed { n, c -> encodeAddress(c, n == calls.size - 1) }.reduce { a, b -> a + b }
        return addr + byteArrayOf(0x03, 0xF0.toByte()) + info.toByteArray(Charsets.ISO_8859_1)
    }

    /** AFSK audio of one frame (tests and self-check of the decoder). */
    fun modulate(frame: ByteArray, rate: Int = 48_000, flags: Int = 30): FloatArray {
        val crc = crcX25(frame)
        val body = frame + byteArrayOf((crc and 0xFF).toByte(), (crc shr 8).toByte())
        val bits = ArrayList<Int>()
        var ones = 0
        for (b in body) for (j in 0 until 8) {
            val bit = (b.toInt() shr j) and 1
            bits += bit
            ones = if (bit == 1) ones + 1 else 0
            if (ones == 5) { bits += 0; ones = 0 }
        }
        val flag = listOf(0, 1, 1, 1, 1, 1, 1, 0)
        val stream = List(flags) { flag }.flatten() + bits + List(4) { flag }.flatten()
        var level = 0
        val spb = rate / BAUD
        val out = ArrayList<Float>()
        var phase = 0.0
        var acc = 0.0
        for (b in stream) {
            if (b == 0) level = level xor 1
            acc += spb
            val n = acc.toInt()
            acc -= n
            val f = if (level == 1) MARK_HZ else SPACE_HZ
            repeat(n) {
                phase += 2 * PI * f / rate
                out += (sin(phase) * 0.5).toFloat()
            }
        }
        return out.toFloatArray()
    }
}

/** NRZI → bits, 0x7E flags, bit-stuffing removal and FCS check. */
class HdlcDeframer {
    private var prevLevel = 0
    private var ones = 0
    private val bits = ArrayList<Int>(8 * 400)
    private var inFrame = false
    private var shift = 0

    fun pushLevel(level: Int): ByteArray? {
        val bit = if (level == prevLevel) 1 else 0
        prevLevel = level
        return pushBit(bit)
    }

    fun pushBit(bit: Int): ByteArray? {
        shift = ((shift ushr 1) or (bit shl 7)) and 0xFF
        if (shift == 0x7E) {
            var frame: ByteArray? = null
            if (inFrame && bits.size >= 7 + 8 * 17) {
                val usable = (bits.size - 7) - (bits.size - 7) % 8
                val data = ByteArray(usable / 8)
                for (n in data.indices) {
                    var v = 0
                    for (j in 0 until 8) v = v or (bits[n * 8 + j] shl j)
                    data[n] = v.toByte()
                }
                if (Ax25.fcsOk(data)) frame = data.copyOf(data.size - 2)
            }
            bits.clear(); ones = 0; inFrame = true
            return frame
        }
        if (!inFrame) return null
        if (bit == 1) {
            ones++
            if (ones > 6) { inFrame = false; bits.clear(); return null }
        } else {
            if (ones == 5) { ones = 0; return null }
            ones = 0
        }
        bits += bit
        if (bits.size > 8 * 400) { inFrame = false; bits.clear() }
        return null
    }
}

/** Demodulates AFSK 1200 audio (48 kHz) into AX.25 frames (without FCS). Not thread-safe. */
class AfskDemodulator(rate: Int = 48_000) {
    private val spb = rate / Ax25.BAUD
    private val win = (rate / Ax25.BAUD).roundToInt()
    private val mc = FloatArray(win) { cos(2 * PI * Ax25.MARK_HZ * it / rate).toFloat() }
    private val ms = FloatArray(win) { sin(2 * PI * Ax25.MARK_HZ * it / rate).toFloat() }
    private val sc = FloatArray(win) { cos(2 * PI * Ax25.SPACE_HZ * it / rate).toFloat() }
    private val ss = FloatArray(win) { sin(2 * PI * Ax25.SPACE_HZ * it / rate).toFloat() }
    private val ring = FloatArray(win)
    private var pos = 0
    private var filled = 0
    private var phase = 0.0
    private var lastLevel = 0
    private val hdlc = HdlcDeframer()

    fun process(audio: FloatArray, count: Int = audio.size): List<ByteArray> {
        var frames: MutableList<ByteArray>? = null
        for (n in 0 until count) {
            ring[pos] = audio[n]
            pos = (pos + 1) % win
            if (filled < win) { filled++; if (filled < win) continue }
            var mi = 0f; var mq = 0f; var si = 0f; var sq = 0f
            var k = pos
            for (j in 0 until win) {
                val x = ring[k]
                mi += x * mc[j]; mq += x * ms[j]; si += x * sc[j]; sq += x * ss[j]
                k++; if (k == win) k = 0
            }
            val level = if (mi * mi + mq * mq > si * si + sq * sq) 1 else 0
            if (level != lastLevel) {
                phase += (0.5 - phase) * 0.3
                lastLevel = level
            }
            phase += 1.0 / spb
            if (phase >= 1.0) {
                phase -= 1.0
                hdlc.pushLevel(level)?.let { (frames ?: ArrayList<ByteArray>().also { f -> frames = f }).add(it) }
            }
        }
        return frames ?: emptyList()
    }
}
