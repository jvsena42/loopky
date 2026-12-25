package com.github.jvsena42.loopky.presentation.drive

import com.github.jvsena42.loopky.platform.SpeakOutcome
import com.github.jvsena42.loopky.platform.Speaker
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

@OptIn(ExperimentalCoroutinesApi::class)
class SpeakerDriveVoiceTest {

    private class FakeSpeaker(val outcome: SpeakOutcome = SpeakOutcome.Spoken) : Speaker {
        var onDone: (() -> Unit)? = null
        var stops = 0

        override fun speak(text: String, languageTag: String, rate: Float, onDone: () -> Unit): SpeakOutcome {
            this.onDone = onDone
            return outcome
        }

        override fun stop() {
            stops++
        }

        override fun availableLanguages(): List<String> = emptyList()
    }

    @Test
    fun waitsForTheUtteranceToEnd() = runTest {
        val speaker = FakeSpeaker()
        val saying = async { SpeakerDriveVoice(speaker).say("hola", "es-ES") }
        runCurrent()
        assertFalse(saying.isCompleted)

        speaker.onDone?.invoke()

        assertEquals(SpeakOutcome.Spoken, saying.await())
    }

    @Test
    fun aRefusalIsReturnedAtOnce() = runTest {
        val voice = SpeakerDriveVoice(FakeSpeaker(SpeakOutcome.LanguageUnavailable))

        assertEquals(SpeakOutcome.LanguageUnavailable, voice.say("hola", "es-ES"))
    }

    @Test
    fun cancellingSilencesTheSpeaker() = runTest {
        val speaker = FakeSpeaker()
        val saying = async { SpeakerDriveVoice(speaker).say("hola", "es-ES") }
        runCurrent()

        saying.cancelAndJoin()
        speaker.onDone?.invoke()

        assertEquals(1, speaker.stops)
    }

    @Test
    fun anEngineThatNeverReportsTheEndDoesNotHoldTheSession() = runTest {
        assertEquals(SpeakOutcome.Spoken, SpeakerDriveVoice(FakeSpeaker()).say("hola", "es-ES"))
    }
}
