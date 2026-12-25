package com.pt2vhf.sattool.sdr

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.pt2vhf.sattool.core.sdr.AUDIO_RATE
import com.pt2vhf.sattool.core.sdr.AudioSink

/** Plays the receiver audio on the phone (speaker, headphones or Bluetooth), 48 kHz mono float. */
class AudioTrackSink(bufferMs: Int) : AudioSink {
    private val track: AudioTrack

    init {
        val minimum = AudioTrack.getMinBufferSize(AUDIO_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        check(minimum > 0) { "48 kHz audio output unavailable" }
        track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(AUDIO_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT).build(),
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(maxOf(minimum * 2, AUDIO_RATE / 1_000 * bufferMs * Float.SIZE_BYTES))
            .build()
        try {
            check(track.state == AudioTrack.STATE_INITIALIZED) { "Audio output did not start" }
            track.play()
        } catch (e: Exception) {
            track.release()
            throw e
        }
    }

    override fun write(samples: FloatArray, count: Int) {
        if (count == 0) return
        check(track.write(samples, 0, count, AudioTrack.WRITE_BLOCKING) >= 0) { "Audio output interrupted" }
    }

    override fun close() {
        try {
            track.pause()
            track.flush()
        } finally {
            track.release()
        }
    }
}
