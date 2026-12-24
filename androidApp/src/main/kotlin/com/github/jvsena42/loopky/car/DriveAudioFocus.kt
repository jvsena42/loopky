package com.github.jvsena42.loopky.car

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import androidx.core.content.ContextCompat

/**
 * Shares the car's speakers. Speech is paused for navigation prompts rather than ducked, because a
 * card heard under a "turn left" is a card missed.
 */
class DriveAudioFocus(
    private val context: Context,
    private val onInterrupted: () -> Unit,
    private val onResumed: () -> Unit,
) {
    private val audioManager = requireNotNull(context.getSystemService(AudioManager::class.java))

    /** Set while something else has the speakers for a moment, so only that brings the speech back. */
    private var isInterrupted = false
    private var isHeld = false

    private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
        .setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener(::onFocusChange)
        .build()

    /** The car was switched off or the headphones pulled: never carry on out of the phone's speaker. */
    private val becomingNoisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            release()
            onInterrupted()
        }
    }

    fun request(): Boolean {
        isInterrupted = false
        if (isHeld) return true
        isHeld = audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (isHeld) {
            ContextCompat.registerReceiver(
                context,
                becomingNoisy,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
        return isHeld
    }

    fun release() {
        isInterrupted = false
        if (!isHeld) return
        isHeld = false
        audioManager.abandonAudioFocusRequest(request)
        context.unregisterReceiver(becomingNoisy)
    }

    private fun onFocusChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> if (isInterrupted) {
                isInterrupted = false
                onResumed()
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                release()
                onInterrupted()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
            -> {
                isInterrupted = true
                onInterrupted()
            }
        }
    }
}
