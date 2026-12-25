package com.github.jvsena42.loopky.car

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.github.jvsena42.loopky.util.Log

/**
 * Android hands the media buttons to the last app that played sound itself. Loopky's speech comes
 * out of the text-to-speech engine's process, which does not count, so without a moment of silence
 * of its own a press on the steering wheel goes to whichever music app played before.
 */
class DriveButtonClaim(private val attributes: AudioAttributes) {
    private var silence: AudioTrack? = null

    fun claim() {
        release()
        runCatching {
            val samples = ShortArray(SAMPLE_RATE / 4)
            AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(samples.size * Short.SIZE_BYTES)
                .build()
                .also { silence = it }
                .apply {
                    write(samples, 0, samples.size)
                    play()
                }
        }.onFailure { Log.w(TAG, "claim: no silent track, the media buttons may go elsewhere", it) }
    }

    fun release() {
        silence?.release()
        silence = null
    }

    private companion object {
        const val TAG = "Loopky/DriveButtonClaim"
        const val SAMPLE_RATE = 8_000
    }
}
