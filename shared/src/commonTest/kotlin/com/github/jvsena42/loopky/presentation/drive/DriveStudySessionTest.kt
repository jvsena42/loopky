package com.github.jvsena42.loopky.presentation.drive

import com.github.jvsena42.loopky.domain.model.SrsGrade
import com.github.jvsena42.loopky.platform.SpeakOutcome
import com.github.jvsena42.loopky.testing.FakeAppPreferences
import com.github.jvsena42.loopky.testing.FakeDeckRepository
import com.github.jvsena42.loopky.testing.FakeIdentityRepository
import com.github.jvsena42.loopky.testing.FakeSrsRepository
import com.github.jvsena42.loopky.testing.fakeSession
import com.github.jvsena42.loopky.testing.testCard
import com.github.jvsena42.loopky.testing.testDeck
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DriveStudySessionTest {

    private val srs = FakeSrsRepository()
    private val decks = FakeDeckRepository()
    private val identity = FakeIdentityRepository()
    private val preferences = FakeAppPreferences(driveTutorialHeard = true)
    private val voice = FakeDriveVoice()

    private val script = DriveScript(
        languageTag = "en-US",
        tutorial = "TUTORIAL",
        gradeNames = SrsGrade.entries.associateWith { it.name },
        loading = "LOADING",
        finished = { "FINISHED $it" },
        problems = DriveMode.entries.associateWith { "PROBLEM $it" },
    )

    private fun TestScope.session() = DriveStudySession(
        scope = backgroundScope,
        writeScope = backgroundScope,
        identityRepository = identity,
        deckRepository = decks,
        srsRepository = srs,
        appPreferences = preferences,
        voice = voice,
        script = script,
    )

    private fun seed() {
        decks.decks["deck1"] = testDeck(id = "deck1", title = "Spanish", frontLang = "es-ES", backLang = "en-US")
        srs.due = listOf(
            testCard("c1", front = "hola (informal)", back = "hello"),
            testCard("c2", front = "gracias", back = "thank you"),
        )
    }

    private fun grades() = srs.reviews.map { it.first.id to it.second }

    /** Plays until the answer of the current card is being waited on, past the guard. */
    private fun TestScope.reachAnswer(session: DriveStudySession) {
        runCurrent()
        advanceTimeBy(SPEECH_MILLIS + 1)
        session.next()
        advanceTimeBy(DriveStudySession.ANSWER_GUARD.inWholeMilliseconds + 1)
        runCurrent()
        assertEquals(DriveMode.Answer, session.state.value.mode)
    }

    @Test
    fun readsEachSideInItsOwnLanguageWithoutTheAside() = runTest {
        seed()
        val session = session()

        session.play()
        advanceTimeBy(SPEECH_MILLIS * 2 + DriveStudySession.THINKING_TIME.inWholeMilliseconds)
        runCurrent()

        assertEquals(listOf("hola" to "es-ES", "hello" to "en-US"), voice.said)
    }

    @Test
    fun silenceMovesOnAndGradesNothing() = runTest {
        seed()
        val session = session()

        session.play()
        advanceTimeBy(ONE_HOUR)

        assertEquals(emptyList(), srs.reviews)
        assertEquals(DriveMode.Finished, session.state.value.mode)
        assertFalse(session.state.value.isPlaying)
        assertEquals("FINISHED 0", voice.said.last().first)
    }

    @Test
    fun aSingleNextOnTheAnswerGradesGoodOnceTheDoublePressWindowCloses() = runTest {
        seed()
        val session = session()
        session.play()
        reachAnswer(session)

        session.next()
        runCurrent()
        assertEquals(emptyList(), grades())
        advanceTimeBy(DriveStudySession.DOUBLE_PRESS_WINDOW.inWholeMilliseconds + 1)

        assertEquals(listOf("c1" to SrsGrade.Good), grades())
        assertEquals("Good", voice.said.last().first)
    }

    @Test
    fun aDoubleNextOnTheAnswerGradesEasyAndOnlyOnce() = runTest {
        seed()
        val session = session()
        session.play()
        reachAnswer(session)

        session.next()
        advanceTimeBy(200)
        session.next()
        session.next()
        advanceTimeBy(1_000)

        assertEquals(listOf("c1" to SrsGrade.Easy), grades())
    }

    @Test
    fun aSinglePreviousOnTheAnswerGradesAgain() = runTest {
        seed()
        val session = session()
        session.play()
        reachAnswer(session)

        session.previous()
        advanceTimeBy(1_000)

        assertEquals(listOf("c1" to SrsGrade.Again), grades())
    }

    @Test
    fun aDoublePreviousReadsTheWholeCardAgainAndStillTakesAGrade() = runTest {
        seed()
        val session = session()
        session.play()
        reachAnswer(session)
        voice.said.clear()

        session.previous()
        advanceTimeBy(200)
        session.previous()
        runCurrent()
        // Reading the question again, Next still means "the answer".
        assertEquals(DriveMode.Question, session.state.value.mode)
        advanceTimeBy(SPEECH_MILLIS * 2 + DriveStudySession.REPLAY_PAUSE.inWholeMilliseconds)

        assertEquals(listOf("hola", "hello"), voice.said.map { it.first })
        assertEquals(emptyList(), grades())
        session.next()
        advanceTimeBy(1_000)
        assertEquals(listOf("c1" to SrsGrade.Good), grades())
    }

    @Test
    fun theOtherButtonWithinTheWindowIsAChangeOfMind() = runTest {
        seed()
        val session = session()
        session.play()
        reachAnswer(session)

        session.next()
        advanceTimeBy(200)
        session.previous()
        advanceTimeBy(1_000)

        assertEquals(listOf("c1" to SrsGrade.Again), grades())
    }

    @Test
    fun aDoubleNextOnTheQuestionOnlyRevealsTheAnswer() = runTest {
        seed()
        val session = session()
        session.play()
        runCurrent()

        session.next()
        advanceTimeBy(200)
        session.next()
        advanceTimeBy(DriveStudySession.DOUBLE_PRESS_WINDOW.inWholeMilliseconds + 1)

        assertEquals(DriveMode.Answer, session.state.value.mode)
        assertEquals(emptyList(), grades())
    }

    @Test
    fun previousJustAfterTheAnswerArrivesRepeatsInsteadOfFailingTheCard() = runTest {
        seed()
        val session = session()
        session.play()
        advanceTimeBy(SPEECH_MILLIS + DriveStudySession.THINKING_TIME.inWholeMilliseconds + 100)
        assertEquals(DriveMode.Answer, session.state.value.mode)

        session.previous()
        advanceTimeBy(SPEECH_MILLIS)

        assertEquals(listOf("hola", "hello", "hola"), voice.said.map { it.first })
        assertEquals(emptyList(), grades())
    }

    @Test
    fun previousOnTheQuestionReadsItAgain() = runTest {
        seed()
        val session = session()
        session.play()
        runCurrent()

        session.previous()
        runCurrent()

        assertEquals(listOf("hola", "hola"), voice.said.map { it.first })
        assertEquals(DriveMode.Question, session.state.value.mode)
    }

    @Test
    fun aPressMadeAsTheTimeRunsOutStillGrades() = runTest {
        seed()
        val session = session()
        session.play()
        runCurrent()
        session.next()
        runCurrent()
        advanceTimeBy(SPEECH_MILLIS + DriveStudySession.GRADING_TIME.inWholeMilliseconds - 100)

        session.next()
        advanceTimeBy(1_000)

        assertEquals(listOf("c1" to SrsGrade.Good), grades())
    }

    @Test
    fun pauseSilencesAtOnceAndDropsAHalfFinishedPress() = runTest {
        seed()
        val session = session()
        session.play()
        reachAnswer(session)

        session.next()
        session.pause()
        assertFalse(session.state.value.isPlaying)
        advanceTimeBy(ONE_HOUR)

        assertEquals(emptyList(), grades())
        assertEquals(1, session.state.value.position)
    }

    @Test
    fun resumingReadsTheSideItWasPausedOnAgain() = runTest {
        seed()
        val session = session()
        session.play()
        reachAnswer(session)
        session.pause()
        voice.said.clear()

        session.play()
        runCurrent()

        assertEquals(listOf("hello"), voice.said.map { it.first })
        assertEquals(DriveMode.Answer, session.state.value.mode)
    }

    @Test
    fun aPressWhilePausedResumesAndGradesNothing() = runTest {
        seed()
        val session = session()
        session.play()
        reachAnswer(session)
        session.pause()

        session.next()
        advanceTimeBy(1_000)

        assertTrue(session.state.value.isPlaying)
        assertEquals(emptyList(), grades())
    }

    @Test
    fun aPauseWhileTheGradeIsAnnouncedResumesOnTheNextCard() = runTest {
        seed()
        val session = session()
        session.play()
        reachAnswer(session)
        session.next()
        advanceTimeBy(DriveStudySession.DOUBLE_PRESS_WINDOW.inWholeMilliseconds + 100)
        assertEquals("Good", voice.said.last().first)

        session.pause()
        session.play()
        runCurrent()

        assertEquals("gracias", voice.said.last().first)
        assertEquals(listOf("c1" to SrsGrade.Good), grades())
    }

    @Test
    fun aSecondPressToResumeDoesNotGrade() = runTest {
        seed()
        val session = session()
        session.play()
        reachAnswer(session)
        session.pause()

        session.next()
        advanceTimeBy(200)
        session.next()
        advanceTimeBy(1_000)

        assertEquals(emptyList(), grades())
        assertEquals(DriveMode.Answer, session.state.value.mode)
    }

    @Test
    fun aChangeOfMindAsTheTimeRunsOutStillGrades() = runTest {
        seed()
        val session = session()
        session.play()
        runCurrent()
        session.next()
        runCurrent()
        advanceTimeBy(SPEECH_MILLIS + DriveStudySession.GRADING_TIME.inWholeMilliseconds - 100)

        session.next()
        advanceTimeBy(200)
        session.previous()
        advanceTimeBy(1_000)

        assertEquals(listOf("c1" to SrsGrade.Again), grades())
    }

    @Test
    fun aSlowLoadIsSaidAndAnEndlessOneIsGivenUpOn() = runTest {
        seed()
        srs.dueGate = CompletableDeferred()
        val session = session()

        session.play()
        advanceTimeBy(ONE_HOUR)

        assertEquals(listOf("LOADING", "PROBLEM Failed"), voice.said.map { it.first })
        assertFalse(session.state.value.isPlaying)
    }

    @Test
    fun aReloadWaitsForReviewsStillBeingWritten() = runTest {
        seed()
        srs.reviewGate = CompletableDeferred()
        val session = session()
        session.play()
        reachAnswer(session)
        session.grade(SrsGrade.Good)
        runCurrent()

        session.select(DriveChoice.SingleDeck("deck1"))
        advanceTimeBy(1_000)
        assertEquals(DriveMode.Loading, session.state.value.mode)
        srs.reviewGate?.complete(Unit)
        runCurrent()

        assertEquals(listOf("c1" to SrsGrade.Good), grades())
        assertEquals(DriveMode.Question, session.state.value.mode)
    }

    @Test
    fun playAfterNothingDueAsksAgain() = runTest {
        seed()
        val due = srs.due
        srs.due = emptyList()
        val session = session()
        session.play()
        advanceTimeBy(ONE_HOUR)
        assertEquals(DriveMode.NothingDue, session.state.value.mode)

        srs.due = due
        session.play()
        runCurrent()

        assertEquals(DriveMode.Question, session.state.value.mode)
    }

    @Test
    fun aSecondPressToResumeDoesNotSkipTheQuestion() = runTest {
        seed()
        val session = session()
        session.play()
        runCurrent()
        session.pause()

        session.next()
        advanceTimeBy(200)
        session.next()
        runCurrent()

        assertEquals(DriveMode.Question, session.state.value.mode)
    }

    @Test
    fun theQuestionAgainComesWithTheFullTimeToThink() = runTest {
        seed()
        val session = session()
        session.play()
        advanceTimeBy(SPEECH_MILLIS + DriveStudySession.THINKING_TIME.inWholeMilliseconds + 100)
        session.previous()
        advanceTimeBy(SPEECH_MILLIS + DriveStudySession.THINKING_TIME.inWholeMilliseconds - 100)

        assertEquals(DriveMode.Question, session.state.value.mode)
    }

    @Test
    fun nextAfterTheGuideBeginsTheCards() = runTest {
        seed()
        val session = session()
        session.select(DriveChoice.Tutorial)
        session.play()
        advanceTimeBy(ONE_HOUR)
        assertFalse(session.state.value.isPlaying)

        session.next()
        runCurrent()

        assertEquals(DriveMode.Question, session.state.value.mode)
    }

    @Test
    fun nextDuringTheGuideBeginsTheCards() = runTest {
        seed()
        val session = session()
        session.select(DriveChoice.Tutorial)
        session.play()
        runCurrent()

        session.next()
        runCurrent()

        assertEquals(DriveMode.Question, session.state.value.mode)
    }

    @Test
    fun aGuideNobodyCouldHearIsNotMarkedHeard() = runTest {
        seed()
        preferences.setDriveTutorialHeard(false)
        voice.missing += "en-US"
        val session = session()

        session.play()
        advanceTimeBy(SPEECH_MILLIS)

        assertFalse(preferences.driveTutorialHeardValue)
    }

    @Test
    fun theScreenButtonGradesWithoutWaitingAndOnlyOnTheAnswer() = runTest {
        seed()
        val session = session()
        session.play()
        runCurrent()
        session.grade(SrsGrade.Hard)
        runCurrent()
        assertEquals(emptyList(), grades())
        reachAnswer(session)

        session.grade(SrsGrade.Hard)
        runCurrent()

        assertEquals(listOf("c1" to SrsGrade.Hard), grades())
    }

    @Test
    fun theFirstSessionOpensWithTheGuideAndLaterOnesDoNot() = runTest {
        seed()
        preferences.setDriveTutorialHeard(false)
        val session = session()

        session.play()
        runCurrent()
        assertEquals(DriveMode.Tutorial, session.state.value.mode)
        session.next()
        runCurrent()

        assertEquals(listOf("TUTORIAL", "hola"), voice.said.map { it.first })
        assertTrue(preferences.driveTutorialHeardValue)
    }

    @Test
    fun aGuideCutShortByPauseIsReadAgain() = runTest {
        seed()
        preferences.setDriveTutorialHeard(false)
        val session = session()
        session.play()
        runCurrent()

        session.pause()

        assertFalse(preferences.driveTutorialHeardValue)
    }

    @Test
    fun theGuideOnItsOwnNeedsNoAccountAndStudiesNothing() = runTest {
        seed()
        identity.session = null
        val session = session()
        session.select(DriveChoice.Tutorial)

        session.play()
        advanceTimeBy(ONE_HOUR)

        assertEquals(listOf("TUTORIAL"), voice.said.map { it.first })
        assertEquals(DriveMode.Idle, session.state.value.mode)
        assertFalse(session.state.value.isPlaying)
    }

    @Test
    fun aDeckWithoutBothLanguagesIsNeverReadAloud() = runTest {
        seed()
        decks.decks["deck1"] = testDeck(id = "deck1", frontLang = "es-ES", backLang = null)
        val session = session()

        session.play()
        advanceTimeBy(ONE_HOUR)

        assertEquals(DriveMode.NothingDue, session.state.value.mode)
        assertEquals(listOf("PROBLEM NothingDue"), voice.said.map { it.first })
    }

    @Test
    fun cardsWithNothingToSayAreLeftOut() = runTest {
        seed()
        srs.due = listOf(
            testCard("picture", front = "bandera", back = "—"),
            testCard("article", front = "x".repeat(DriveStudySession.MAX_SPOKEN_CHARS + 1), back = "long"),
            testCard("c1", front = "hola", back = "hello"),
        )
        val session = session()

        session.play()
        runCurrent()

        assertEquals(1, session.state.value.total)
        assertEquals("hola", voice.said.single().first)
    }

    @Test
    fun aDeckWithNoVoiceIsSkippedAndTheRestGoOn() = runTest {
        seed()
        decks.decks["deck2"] = testDeck(id = "deck2", title = "French", frontLang = "fr-FR", backLang = "en-US")
        srs.due = listOf(
            testCard("c1", front = "hola", back = "hello"),
            testCard("c2", front = "gracias", back = "thank you"),
            testCard("f1", deckId = "deck2", front = "bonjour", back = "hello"),
        )
        voice.missing += "es-ES"
        val session = session()

        session.play()
        runCurrent()

        assertEquals(listOf("hola", "bonjour"), voice.said.map { it.first })
        assertEquals("French", session.state.value.deckTitle)
    }

    @Test
    fun theCoverFollowsTheCardsOwnDeck() = runTest {
        seed()
        decks.decks["deck2"] = testDeck(id = "deck2", coverEmoji = "🇫🇷", frontLang = "fr-FR", backLang = "en-US")
        srs.due = listOf(testCard("f1", deckId = "deck2", front = "bonjour", back = "hello"))
        val session = session()

        session.play()
        runCurrent()

        assertEquals("deck2", session.state.value.cover?.deckId)
        assertEquals("🇫🇷", session.state.value.cover?.emoji)
    }

    @Test
    fun noVoiceForAnythingIsSaidRatherThanPassedOffAsFinished() = runTest {
        seed()
        voice.missing += "es-ES"
        val session = session()

        session.play()
        advanceTimeBy(ONE_HOUR)

        assertEquals(DriveMode.VoiceMissing, session.state.value.mode)
        assertEquals("PROBLEM VoiceMissing", voice.said.last().first)
    }

    @Test
    fun signedOutIsSaidOutLoud() = runTest {
        seed()
        identity.session = null
        val session = session()

        session.play()
        advanceUntilIdle()
        advanceTimeBy(ONE_HOUR)

        assertEquals(DriveMode.SignedOut, session.state.value.mode)
        assertEquals("PROBLEM SignedOut", voice.said.last().first)
    }

    @Test
    fun anotherAccountEndsTheSessionInsteadOfTakingItsReviews() = runTest {
        seed()
        val session = session()
        session.play()
        reachAnswer(session)
        identity.session = fakeSession(pubky = "someone-else")

        session.next()
        advanceTimeBy(ONE_HOUR)

        assertEquals(emptyList(), grades())
        assertEquals(DriveMode.SignedOut, session.state.value.mode)
    }

    @Test
    fun choosingAnotherDeckWhilePlayingStartsIt() = runTest {
        seed()
        decks.decks["deck2"] = testDeck(id = "deck2", title = "French", frontLang = "fr-FR", backLang = "en-US")
        srs.due += testCard("f1", deckId = "deck2", front = "bonjour", back = "hello")
        val session = session()
        session.play()
        runCurrent()

        session.select(DriveChoice.SingleDeck("deck2"))
        runCurrent()

        assertEquals("bonjour", voice.said.last().first)
        assertEquals(1, session.state.value.total)
    }

    @Test
    fun choosingADeckWhileStoppedDoesNotStartPlaying() = runTest {
        seed()
        val session = session()

        session.select(DriveChoice.SingleDeck("deck1"))
        advanceTimeBy(ONE_HOUR)

        assertEquals(emptyList(), voice.said)
        assertFalse(session.state.value.isPlaying)
    }

    @Test
    fun closingSendsWhatWasGraded() = runTest {
        seed()
        val session = session()
        session.play()
        reachAnswer(session)
        session.grade(SrsGrade.Good)
        runCurrent()
        assertEquals(0, srs.flushes)

        session.close()
        runCurrent()

        assertEquals(1, srs.flushes)
        assertEquals(listOf("c1" to SrsGrade.Good), grades())
    }

    private companion object {
        const val SPEECH_MILLIS = 1_000L
        const val ONE_HOUR = 3_600_000L
    }

    private class FakeDriveVoice : DriveVoice {
        val said = mutableListOf<Pair<String, String>>()
        val missing = mutableSetOf<String>()

        override suspend fun say(text: String, languageTag: String, rate: Float): SpeakOutcome {
            said += text to languageTag
            if (languageTag in missing) return SpeakOutcome.LanguageUnavailable
            delay(SPEECH_MILLIS)
            return SpeakOutcome.Spoken
        }
    }
}
