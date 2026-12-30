package com.pt2vhf.sattool.record

import android.graphics.Canvas
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.view.Surface
import com.pt2vhf.sattool.core.sdr.AUDIO_RATE
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Writes the receiver audio (AAC) and, optionally, a drawn video (H.264) into one MP4 file. Audio only
 * gives an .m4a that WhatsApp plays inline; with video it is an .mp4 within WhatsApp's video limits.
 * Everything runs on its own thread; [pushAudio] only copies the block into a queue.
 */
class MediaEncoder(
    private val file: File,
    private val video: VideoSpec?,
    /** Draws one video frame; called on the encoder thread [VideoSpec.fps] times a second. */
    private val draw: (Canvas) -> Unit = {},
    private val onFailed: (Throwable) -> Unit = {},
) {
    data class VideoSpec(val width: Int = 544, val height: Int = 960, val fps: Int = 10, val bitRate: Int = 400_000)

    private val queue = ArrayBlockingQueue<ShortArray>(400) // 8 s of 20 ms blocks
    @Volatile private var stopping = false
    @Volatile private var stopAt = 0L
    @Volatile var samplesWritten = 0L
        private set
    private var worker: Thread? = null
    @Volatile var failed: Throwable? = null
        private set

    fun start() {
        val t = Thread({
            try {
                run()
            } catch (e: Throwable) {
                failed = e
                runCatching { file.delete() }
                onFailed(e)
            }
        }, "PT2VHF-Recorder")
        worker = t
        t.start()
    }

    /** Receiver thread: one block of float audio at [AUDIO_RATE]. Dropped if the encoder falls behind. */
    fun pushAudio(samples: FloatArray, count: Int) {
        if (stopping || count <= 0) return
        val pcm = ShortArray(count) { (samples[it].coerceIn(-1f, 1f) * 32_767f).toInt().toShort() }
        queue.offer(pcm)
    }

    /** Finishes the file; blocks until it is closed (a few hundred ms). */
    fun stop() {
        stopAt = System.nanoTime()
        stopping = true
        worker?.join(5_000)
    }

    private fun run() {
        val audioFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, AUDIO_RATE, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 48_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }
        val audio = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        audio.configure(audioFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        var videoCodec: MediaCodec? = null
        var surface: Surface? = null
        if (video != null) {
            val vf = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, video.width, video.height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, video.bitRate)
                setInteger(MediaFormat.KEY_FRAME_RATE, video.fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
                // Baseline: plays on every phone, also in WhatsApp on Android (no B-frames).
                setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
                setInteger(MediaFormat.KEY_LEVEL, MediaCodecInfo.CodecProfileLevel.AVCLevel31)
            }
            val v = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            // Constant bit rate keeps the file size predictable (WhatsApp video limit); in the default variable
            // mode the software encoder of the emulator wrote three times the asked rate.
            val cbr = runCatching {
                v.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).encoderCapabilities
                    .isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
            }.getOrDefault(false)
            if (cbr) vf.setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
            try {
                v.configure(vf, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            } catch (e: Exception) {
                // Some encoders refuse the explicit profile/level or the bit rate mode; the default is Baseline or
                // Main anyway. A codec that refused a configuration must be reset before the next try.
                v.reset()
                vf.removeKey(MediaFormat.KEY_PROFILE)
                vf.removeKey(MediaFormat.KEY_LEVEL)
                vf.removeKey(MediaFormat.KEY_BITRATE_MODE)
                v.configure(vf, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            }
            surface = v.createInputSurface()
            videoCodec = v
        }
        val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var gl: EglFrameWriter? = null
        var frameBitmap: android.graphics.Bitmap? = null
        var frameCanvas: Canvas? = null
        val tracks = Tracks(muxer, expectVideo = videoCodec != null)
        audio.start()
        videoCodec?.start()
        if (video != null && surface != null) {
            gl = EglFrameWriter(surface, video.width, video.height)
            frameBitmap = android.graphics.Bitmap.createBitmap(video.width, video.height, android.graphics.Bitmap.Config.ARGB_8888)
            frameCanvas = Canvas(frameBitmap)
        }

        val startUs = System.nanoTime() / 1_000
        var nextFrameUs = startUs
        var pending: ShortArray? = null
        var pendingAt = 0
        var audioEos = false
        var videoEos = videoCodec == null
        var audioInputDone = false
        val info = MediaCodec.BufferInfo()
        try {
            while (!(audioEos && videoEos)) {
                // A codec that never reports its end must not keep the file open.
                if (stopping && System.nanoTime() - stopAt > 4_000_000_000L) break
                // 1. audio input
                if (!audioInputDone) {
                    if (pending == null) pending = queue.poll(5, TimeUnit.MILLISECONDS)
                    val p = pending
                    if (p != null || stopping) {
                        val index = audio.dequeueInputBuffer(2_000)
                        if (index >= 0) {
                            val buf = audio.getInputBuffer(index)!!.order(java.nio.ByteOrder.nativeOrder())
                            val ptsUs = samplesWritten * 1_000_000L / AUDIO_RATE
                            if (p == null) {
                                audio.queueInputBuffer(index, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                audioInputDone = true
                            } else {
                                buf.clear()
                                val n = minOf(p.size - pendingAt, buf.remaining() / 2)
                                for (k in 0 until n) buf.putShort(p[pendingAt + k])
                                audio.queueInputBuffer(index, 0, n * 2, ptsUs, 0)
                                samplesWritten += n
                                pendingAt += n
                                if (pendingAt >= p.size) { pending = null; pendingAt = 0 }
                            }
                        }
                    }
                }
                // 2. video frame
                val v = videoCodec
                val s = surface
                if (v != null && s != null && !videoEos) {
                    val nowUs = System.nanoTime() / 1_000
                    if (stopping && audioInputDone && !tracks.videoInputDone) {
                        v.signalEndOfInputStream()
                        tracks.videoInputDone = true
                    } else if (!tracks.videoInputDone && nowUs >= nextFrameUs) {
                        nextFrameUs += 1_000_000L / video!!.fps
                        if (nextFrameUs < nowUs) nextFrameUs = nowUs + 1_000_000L / video.fps
                        // Software Canvas into a Bitmap, then OpenGL ES onto the encoder surface (see EglFrameWriter)
                        draw(frameCanvas!!)
                        gl!!.write(frameBitmap!!, System.nanoTime())
                    }
                }
                // 3. drain encoders
                audioEos = audioEos || tracks.drain(audio, info, isVideo = false, baseUs = 0)
                if (v != null && !videoEos) videoEos = tracks.drain(v, info, isVideo = true, baseUs = startUs)
            }
        } finally {
            runCatching { gl?.release() }
            runCatching { audio.stop() }
            runCatching { audio.release() }
            runCatching { videoCodec?.stop() }
            runCatching { videoCodec?.release() }
            runCatching { surface?.release() }
            runCatching { if (tracks.started) muxer.stop() }
            runCatching { muxer.release() }
        }
        if (!tracks.started) throw IllegalStateException("nothing was recorded")
    }

    /** Muxer tracks; samples that come before both formats are known wait in memory. */
    private class Tracks(private val muxer: MediaMuxer, private val expectVideo: Boolean) {
        var audioTrack = -1
        var videoTrack = -1
        var started = false
        var videoInputDone = false
        private val waiting = ArrayList<Triple<Boolean, ByteBuffer, MediaCodec.BufferInfo>>()
        private var lastVideoUs = -1L

        /** Writes what the codec has ready; true when it reached the end of stream. */
        fun drain(codec: MediaCodec, info: MediaCodec.BufferInfo, isVideo: Boolean, baseUs: Long): Boolean {
            while (true) {
                val index = codec.dequeueOutputBuffer(info, 0)
                when {
                    index == MediaCodec.INFO_TRY_AGAIN_LATER -> return false
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val t = muxer.addTrack(codec.outputFormat)
                        if (isVideo) videoTrack = t else audioTrack = t
                        if (audioTrack >= 0 && (!expectVideo || videoTrack >= 0)) {
                            muxer.start()
                            started = true
                            for ((v, b, i) in waiting) muxer.writeSampleData(if (v) videoTrack else audioTrack, b, i)
                            waiting.clear()
                        }
                    }
                    index >= 0 -> {
                        val buf = codec.getOutputBuffer(index)!!
                        val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                            val copy = MediaCodec.BufferInfo()
                            var pts = info.presentationTimeUs - baseUs
                            if (isVideo) {
                                if (pts <= lastVideoUs) pts = lastVideoUs + 1
                                lastVideoUs = pts
                            }
                            copy.set(0, info.size, pts.coerceAtLeast(0), info.flags)
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            if (started) {
                                muxer.writeSampleData(if (isVideo) videoTrack else audioTrack, buf, copy)
                            } else if (waiting.size < 2_000) {
                                val keep = ByteBuffer.allocate(info.size)
                                keep.put(buf)
                                keep.flip()
                                waiting += Triple(isVideo, keep, copy)
                            }
                        }
                        codec.releaseOutputBuffer(index, false)
                        if (eos) return true
                    }
                    else -> return false
                }
            }
        }
    }
}
