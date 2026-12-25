package com.github.jvsena42.loopky.presentation.drive

import com.github.jvsena42.loopky.platform.SpeakOutcome
import com.github.jvsena42.loopky.platform.Speaker
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** Reads one line aloud and suspends until it has been heard. Cancelling the caller silences it. */
interface DriveVoice {
    suspend fun say(text: String, languageTag: String, rate: Float = 1f): SpeakOutcome
}

/** [DriveVoice] over the platform's [Speaker]. */
class SpeakerDriveVoice(private val speaker: Speaker) : DriveVoice {

    /**
     * Bounded, because some engines drop an utterance without ever reporting its end, and nothing
     * else would move the session on with the driver's eyes on the road.
     */
    override suspend fun say(text: String, languageTag: String, rate: Float): SpeakOutcome =
        withTimeoutOrNull(BASE_TIMEOUT_MILLIS + text.length * MILLIS_PER_CHAR) {
            speaker.awaitReady()
            suspendCancellableCoroutine { continuation ->
                continuation.invokeOnCancellation { speaker.stop() }
                // An engine can report the end from its own thread while also refusing here.
                val isFinished = CompletableDeferred<Unit>()
                fun finish(outcome: SpeakOutcome) {
                    if (isFinished.complete(Unit) && continuation.isActive) continuation.resume(outcome)
                }
                val outcome = speaker.speak(text, languageTag, rate) { finish(SpeakOutcome.Spoken) }
                if (outcome != SpeakOutcome.Spoken) finish(outcome)
            }
        } ?: SpeakOutcome.Spoken

    private companion object {
        /** Covers an engine still initializing when the first line arrives. */
        const val BASE_TIMEOUT_MILLIS = 10_000L

        /** Slower than any engine reads, even at half speed. */
        const val MILLIS_PER_CHAR = 400L
    }
}
