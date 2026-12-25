package com.pt2vhf.sattool.core.sdr

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Tuner settings sent to the dongle. [gainTenthsDb] null = tuner AGC. */
data class TunerSettings(
    val gainTenthsDb: Int? = null,
    val ppm: Int = 0,
    val biasTee: Boolean = false,
)

/** R820T/R820T2/R828D gain steps, in tenths of a dB, as librtlsdr lists them. */
val R820T_GAINS = intArrayOf(
    0, 9, 14, 27, 37, 77, 87, 125, 144, 157, 166, 197, 207, 229, 254, 280, 297, 328, 338, 364, 372, 386, 402,
    421, 434, 439, 445, 480, 496,
)

interface IqSource : Closeable {
    val rate: Int
    /** 20 ms blocks to drop after a retune, still carrying IQ from the previous frequency. */
    val settleBlocks: Int get() = 0
    fun open(center: Long, tuner: TunerSettings)
    fun tune(center: Long)
    fun apply(tuner: TunerSettings)
    /** Fills [i] and [q] completely, blocking until the samples arrive. */
    fun read(i: FloatArray, q: FloatArray)
    /** What went wrong, for [error]. */
    fun explain(error: Exception): SdrError = SdrError.OTHER
}

/** rtl_tcp client: a dongle served over the network, or by the USB driver app on the phone itself. */
open class RtlTcpSource(private val host: String, private val port: Int) : IqSource {
    override val rate = 960_000
    override val settleBlocks = 3
    private val socket = Socket()
    private lateinit var input: DataInputStream
    private lateinit var output: DataOutputStream
    private var bytes = ByteArray(0)

    override fun open(center: Long, tuner: TunerSettings) {
        connect()
        start(center, tuner)
    }

    protected fun connect() {
        socket.connect(InetSocketAddress(host, port), 4_000)
        socket.soTimeout = 2_500
        socket.tcpNoDelay = true
        input = DataInputStream(BufferedInputStream(socket.getInputStream(), 64 * 1024))
        output = DataOutputStream(socket.getOutputStream())
    }

    protected fun start(center: Long, tuner: TunerSettings) {
        if (input.readInt() != 0x52544c30) throw IOException("rtl_tcp: missing RTL0 header")
        input.readInt() // tuner type
        input.readInt() // number of gain steps
        command(SET_SAMPLE_RATE, rate)
        apply(tuner)
        tune(center)
    }

    override fun tune(center: Long) = command(SET_FREQUENCY, center.toInt())

    override fun apply(tuner: TunerSettings) {
        command(SET_FREQ_CORRECTION, tuner.ppm)
        command(SET_BIAS_TEE, if (tuner.biasTee) 1 else 0)
        if (tuner.gainTenthsDb == null) {
            command(SET_GAIN_MODE, 0)
        } else {
            command(SET_GAIN_MODE, 1)
            command(SET_GAIN, tuner.gainTenthsDb)
        }
    }

    protected open fun supports(command: Int) = true

    @Synchronized
    protected fun command(id: Int, value: Int) {
        if (!supports(id)) return
        output.writeByte(id)
        output.writeInt(value)
        output.flush()
    }

    override fun read(i: FloatArray, q: FloatArray) {
        if (bytes.size != i.size * 2) bytes = ByteArray(i.size * 2)
        input.readFully(bytes)
        for (n in i.indices) {
            i[n] = ((bytes[n * 2].toInt() and 255) - 127.5f) / 128f
            q[n] = ((bytes[n * 2 + 1].toInt() and 255) - 127.5f) / 128f
        }
    }

    override fun close() = closeSocket()

    override fun explain(error: Exception): SdrError = when (error) {
        is ConnectException, is java.net.UnknownHostException, is java.net.NoRouteToHostException -> SdrError.SERVER_UNREACHABLE
        is IOException -> SdrError.SERVER_STOPPED
        else -> SdrError.OTHER
    }

    protected fun closeSocket() = socket.close()

    companion object {
        const val SET_FREQUENCY = 0x01
        const val SET_SAMPLE_RATE = 0x02
        const val SET_GAIN_MODE = 0x03
        const val SET_GAIN = 0x04
        const val SET_FREQ_CORRECTION = 0x05
        const val SET_BIAS_TEE = 0x0e
    }
}

/**
 * The free "SDR driver" app (Signalware, marto.rtl_tcp_andro) opens the dongle on the USB OTG port and
 * serves it as rtl_tcp on the phone's loopback. The app never touches USB itself, so it needs no new permission.
 * Same approach as the PT2VHF SDR Tool.
 */
object UsbDriver {
    const val PACKAGE = "marto.rtl_tcp_andro"
    const val LOOPBACK = "127.0.0.1"
    const val RATE = 960_000
    /** Tells the driver to release the dongle. */
    const val EXIT = 0x7e

    fun freeLoopbackPort(): Int = ServerSocket(0, 1, InetAddress.getByName(LOOPBACK)).use { it.localPort }

    /** Gain 0 asks for tuner AGC; the chosen gain is sent after the connection. */
    fun uri(port: Int, center: Long): String = "iqsrc://-a $LOOPBACK -p $port -s $RATE -f $center -g 0"
}

/** Session the driver has already opened. [commands] is null when the driver does not list them. */
class UsbSession(val port: Int, val commands: Set<Int>?, val device: String?)

class UsbDriverSource(private val session: UsbSession) : RtlTcpSource(UsbDriver.LOOPBACK, session.port) {
    // The driver delivers IQ in 256 KiB USB transfers, one every 137 ms at this rate.
    override val settleBlocks = 10
    private val lock = Any()
    private val closing = AtomicBoolean(false)
    private var connected = false

    override fun open(center: Long, tuner: TunerSettings) = synchronized(lock) {
        if (closing.get()) throw IOException("stopped")
        connect()
        connected = true
        start(center, tuner)
    }

    override fun supports(command: Int) = session.commands?.contains(command) ?: true

    /** The driver only frees the dongle when a client says goodbye. Network work goes to another thread. */
    override fun close() {
        if (!closing.compareAndSet(false, true)) return
        thread(name = "PT2VHF-USB-close", isDaemon = true) {
            runCatching {
                synchronized(lock) {
                    if (!connected) connect()
                    command(UsbDriver.EXIT, 0)
                }
                // Closing with unread IQ sends RST, which can drop the exit command.
                Thread.sleep(150)
            }
            closeSocket()
        }
    }

    override fun explain(error: Exception): SdrError = when (error) {
        is ConnectException -> SdrError.DRIVER_REFUSED
        is EOFException, is SocketException, is SocketTimeoutException -> SdrError.UNPLUGGED
        else -> SdrError.OTHER
    }
}

/** Error codes the app turns into localized text. */
enum class SdrError { NO_DONGLE, NOT_AUTHORIZED, IN_USE, NOT_RELEASED, NO_POWER, INCOMPATIBLE, DRIVER_CLOSED, DRIVER_FAILED, DRIVER_REFUSED, UNPLUGGED, NO_DRIVER, SERVER_UNREACHABLE, SERVER_STOPPED, AUDIO, OTHER;

    companion object {
        /** SdrException codes of the driver; the negative ones are libusb errors. */
        fun fromDriver(code: Int?): SdrError = when (code) {
            -4, -5, 3 -> NO_DONGLE
            -3, 2 -> NOT_AUTHORIZED
            -6 -> IN_USE
            6 -> NOT_RELEASED
            9 -> NO_POWER
            10 -> INCOMPATIBLE
            null -> DRIVER_CLOSED
            else -> DRIVER_FAILED
        }
    }
}
