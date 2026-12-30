package com.pt2vhf.sattool.core.station

import java.io.BufferedReader
import java.io.Closeable
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale
import kotlin.math.roundToLong

/**
 * Text protocol of the Hamlib network daemons: rigctld (radio, port 4532) and rotctld (rotor, port 4533),
 * as in the SAT Tool for Windows. Any radio or rotor Hamlib knows can then follow the satellite: the daemon
 * runs on a PC or Raspberry Pi next to the station, the phone talks to it over Wi-Fi.
 */
class HamlibLink(
    private val host: String,
    private val port: Int,
    private val timeoutMs: Int = 2_000,
    private val opener: (String, Int, Int) -> Socket = { h, p, t -> Socket().apply { connect(InetSocketAddress(h, p), t) } },
) : Closeable {
    private var socket: Socket? = null
    private var reader: BufferedReader? = null
    private var out: OutputStream? = null

    val address get() = "$host:$port"
    val isOpen get() = socket != null

    @Synchronized
    fun open() {
        if (socket != null) return
        val s = opener(host, port, timeoutMs)
        s.soTimeout = timeoutMs
        s.tcpNoDelay = true
        socket = s
        reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.US_ASCII))
        out = s.getOutputStream()
    }

    /**
     * Sends [command] and reads up to [lines] answer lines (stops early at an "RPRT n" line).
     * A refusal ("RPRT -n") throws; any I/O error closes the link, which reopens on the next command.
     */
    @Synchronized
    fun command(command: String, lines: Int = 1): List<String> {
        open()
        try {
            out!!.write((command + "\n").toByteArray(Charsets.US_ASCII))
            out!!.flush()
            val answer = ArrayList<String>(lines)
            for (n in 0 until lines) {
                val line = reader!!.readLine() ?: throw java.io.IOException("$address closed the connection")
                answer += line.trim()
                if (line.startsWith("RPRT")) break
            }
            answer.firstOrNull { it.startsWith("RPRT") && it != "RPRT 0" }?.let { throw HamlibRefused(command, it) }
            return answer
        } catch (e: java.io.IOException) {
            close()
            throw e
        }
    }

    @Synchronized
    override fun close() {
        runCatching { socket?.close() }
        socket = null
        reader = null
        out = null
    }
}

class HamlibRefused(command: String, reply: String) : java.io.IOException("'$command' refused: $reply")

/** Hamlib mode names for the satellite modes. */
fun hamlibMode(mode: String?): Pair<String, Int> = when (mode?.uppercase(Locale.ROOT)?.trim()) {
    "USB" -> "USB" to 2_400
    "LSB" -> "LSB" to 2_400
    "CW" -> "CW" to 500
    "AM" -> "AM" to 6_000
    else -> "FM" to 15_000
}

/** Radio through rigctld: RX on the main VFO, TX on the split VFO of the same radio. */
class Rigctld(private val link: HamlibLink) : Closeable {
    private var split = false
    private var lastRx: Pair<Long, String>? = null
    private var lastTx: Pair<Long, String>? = null
    private var lastRxMode: String? = null
    private var lastTxMode: String? = null

    /** Reads the frequency once, to see the daemon answers. */
    fun probe(): Long = link.command("f").first().toDouble().roundToLong()

    fun transmitting(): Boolean = runCatching { link.command("t").first() == "1" }.getOrDefault(false)

    /** Tunes RX to [hz] in [mode]; repeats nothing that is already set (rigctld is slow on some radios). */
    fun setRx(hz: Long, mode: String?, thresholdHz: Long = 10) {
        val (m, pass) = hamlibMode(mode)
        val last = lastRx
        if (last == null || kotlin.math.abs(last.first - hz) >= thresholdHz) {
            link.command("F $hz")
            lastRx = hz to m
        }
        if (lastRxMode != m) {
            link.command("M $m $pass")
            lastRxMode = m
        }
    }

    /** Tunes TX (split) to [hz]; never while the radio is transmitting. */
    fun setTx(hz: Long, mode: String?, thresholdHz: Long = 10): Boolean {
        if (transmitting()) return false
        val (m, pass) = hamlibMode(mode)
        if (!split) {
            link.command("S 1 VFOB")
            split = true
        }
        val last = lastTx
        if (last == null || kotlin.math.abs(last.first - hz) >= thresholdHz) {
            link.command("I $hz")
            lastTx = hz to m
        }
        if (lastTxMode != m) {
            link.command("X $m $pass")
            lastTxMode = m
        }
        return true
    }

    override fun close() {
        split = false; lastRx = null; lastTx = null; lastRxMode = null; lastTxMode = null
        link.close()
    }
}

/** Rotor through rotctld: position, move, stop. */
class Rotctld(private val link: HamlibLink) : Closeable {
    fun position(): Pair<Double, Double> {
        val a = link.command("p", lines = 2)
        require(a.size >= 2 && !a[0].startsWith("RPRT")) { "incomplete position from rotctld: $a" }
        return a[0].replace(',', '.').toDouble() to a[1].replace(',', '.').toDouble()
    }

    fun move(azDeg: Double, elDeg: Double, azMax: Double = 360.0, elMax: Double = 90.0) {
        val az = azDeg.coerceIn(0.0, azMax)
        val el = elDeg.coerceIn(0.0, elMax)
        link.command(String.format(Locale.ROOT, "P %.1f %.1f", az, el))
    }

    fun stop() { runCatching { link.command("S") } }

    override fun close() = link.close()
}

/** "host:port" or "host" (then [defaultPort]); null when it is not usable. */
fun parseHostPort(text: String, defaultPort: Int): Pair<String, Int>? {
    val t = text.trim()
    if (t.isEmpty()) return null
    val colon = t.lastIndexOf(':')
    if (colon < 0) return t to defaultPort
    val host = t.substring(0, colon).trim().removePrefix("[").removeSuffix("]")
    val port = t.substring(colon + 1).trim().toIntOrNull() ?: return null
    if (host.isEmpty() || port !in 1..65_535) return null
    return host to port
}
