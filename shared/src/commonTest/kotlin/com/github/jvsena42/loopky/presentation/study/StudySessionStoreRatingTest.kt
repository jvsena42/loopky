package com.github.jvsena42.loopky.presentation.study

import com.github.jvsena42.loopky.data.storage.NO_STORE_RATING_DAY
import com.github.jvsena42.loopky.data.storage.StoreRatingGate.Companion.SESSIONS_BEFORE_ASKING
import com.github.jvsena42.loopky.data.storage.StoreRatingHistory
import com.github.jvsena42.loopky.domain.model.ErrorReason
import com.github.jvsena42.loopky.domain.model.SrsGrade
import com.github.jvsena42.loopky.domain.model.StudySettings
import com.github.jvsena42.loopky.testing.FakeAppPreferences
import com.github.jvsena42.loopky.testing.FakeCardRepository
import com.github.jvsena42.loopky.testing.FakeDeckRepository
import com.github.jvsena42.loopky.testing.FakeDiscoveryRepository
import com.github.jvsena42.loopky.testing.FakeIdentityRepository
import com.github.jvsena42.loopky.testing.FakeSettingsRepository
import com.github.jvsena42.loopky.testing.FakeSrsRepository
import com.github.jvsena42.loopky.testing.testCard
import com.github.jvsena42.loopky.testing.testDeck
import com.github.jvsena42.loopky.testing.testStoreRatingGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/** When a finished session asks for a store rating. How often is `StoreRatingGateTest`'s. */
@OptIn(ExperimentalCoroutinesApi::class)
class StudySessionStoreRatingTest {

    private val srsRepo = FakeSrsRepository()
    private val deckRepo = FakeDeckRepository()
    private val cardRepo = FakeCardRepository()
    private val settingsRepo = FakeSettingsRepository()

    /** One session short, so the one each test finishes is the one that opens the gate. */
    private val preferences = FakeAppPreferences(
        storeRatingHistory = StoreRatingHistory(finishedSessions = SESSIONS_BEFORE_ASKING - 1),
    )
    private val ratingGate = testStoreRatingGate(preferences)
    private val mainDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** With the gate already open, a test that expects no ask would catch one made too early. */
    private suspend fun openTheGate() {
        preferences.setStoreRatingHistory(StoreRatingHistory(finishedSessions = SESSIONS_BEFORE_ASKING))
    }

    private fun viewModel(isPreview: Boolean = false) = StudySessionViewModel(
        deckId = "deck1",
        srsRepository = srsRepo,
        deckRepository = deckRepo,
        cardRepository = cardRepo,
        settingsRepository = settingsRepo,
        identityRepository = FakeIdentityRepository(),
        discoveryRepository = FakeDiscoveryRepository(),
        appPreferences = preferences,
        storeRatingGate = ratingGate,
        isPreview = isPreview,
        previewAuthorPubky = "author".takeIf { isPreview },
    )

    private fun seedDeck(cards: Int) {
        deckRepo.decks["deck1"] = testDeck(id = "deck1", title = "Spanish")
        srsRepo.due = List(cards) { testCard("c$it", front = "hola", back = "hello") }
    }

    /** Unconfined, because `advanceUntilIdle` stops without resuming a background collector. */
    private fun TestScope.recordEffects(vm: StudySessionViewModel): List<StudySessionEffect> {
        val effects = mutableListOf<StudySessionEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.toList(effects) }
        return effects
    }

    private fun List<StudySessionEffect>.asks() = count { it == StudySessionEffect.RequestStoreRating }

    @Test
    fun finishingASessionAsksOnceTheSummaryHasBeenSeen() = runTest(mainDispatcher) {
        openTheGate()
        seedDeck(cards = 2)
        val vm = viewModel()
        advanceUntilIdle()
        val effects = recordEffects(vm)

        vm.onGrade(SrsGrade.Good)
        advanceUntilIdle()
        assertEquals(0, effects.asks(), "asked mid-session")

        vm.onGrade(SrsGrade.Good)
        runCurrent()
        assertEquals(0, effects.asks(), "asked before the summary could be read")

        advanceUntilIdle()
        assertEquals(1, effects.asks())
        assertEquals(NO_STORE_RATING_DAY, preferences.storeRatingHistoryValue.lastAskedDay, "spent before it was shown")

        vm.onStoreRatingAsked()
        advanceUntilIdle()
        assertEquals(0, preferences.storeRatingHistoryValue.lastAskedDay)
    }

    @Test
    fun aSyncErrorThatLandsOnTheSummaryCallsTheAskOff() = runTest(mainDispatcher) {
        seedDeck(cards = 1)
        val vm = viewModel()
        advanceUntilIdle()
        val effects = recordEffects(vm)

        vm.onGrade(SrsGrade.Good)
        runCurrent()
        srsRepo.emitFlushFailure(ErrorReason.Offline)
        advanceUntilIdle()

        assertEquals(0, effects.asks())
    }

    @Test
    fun aSyncErrorAfterTheGoalLeavesHomeNothingToAsk() = runTest(mainDispatcher) {
        settingsRepo.setStudySettings(StudySettings(newCardsPerDayGoal = 1))
        seedDeck(cards = 3)
        val vm = viewModel()
        advanceUntilIdle()

        vm.onGrade(SrsGrade.Good)
        advanceUntilIdle()
        assertTrue(ratingGate.isOpenAfterGoal())
        srsRepo.emitFlushFailure(ErrorReason.Offline)
        advanceUntilIdle()

        assertFalse(ratingGate.isOpenAfterGoal())
    }

    @Test
    fun aDismissedSyncErrorIsStillNoMomentToAsk() = runTest(mainDispatcher) {
        settingsRepo.setStudySettings(StudySettings(newCardsPerDayGoal = 1))
        openTheGate()
        seedDeck(cards = 2)
        val vm = viewModel()
        advanceUntilIdle()
        val effects = recordEffects(vm)
        srsRepo.emitFlushFailure(ErrorReason.Offline)
        runCurrent()
        vm.onDismissSyncError()

        vm.onGrade(SrsGrade.Good)
        advanceUntilIdle()
        assertFalse(ratingGate.isOpenAfterGoal(), "home was left owing the ask")

        vm.onContinueAfterGoal()
        vm.onGrade(SrsGrade.Good)
        advanceUntilIdle()
        assertIs<StudySessionUiState.Complete>(vm.state.value)
        assertEquals(0, effects.asks())
    }

    @Test
    fun theCelebrationGoingAwayLateStillLeavesTheSummaryItsSecond() = runTest(mainDispatcher) {
        settingsRepo.setStudySettings(StudySettings(newCardsPerDayGoal = 1))
        seedDeck(cards = 1)
        val vm = viewModel()
        advanceUntilIdle()
        val effects = recordEffects(vm)

        vm.onGrade(SrsGrade.Good)
        advanceTimeBy(900.milliseconds)
        vm.onContinueAfterGoal()
        advanceTimeBy(900.milliseconds)
        assertEquals(0, effects.asks())

        advanceUntilIdle()
        assertEquals(1, effects.asks())
    }

    @Test
    fun closingTheSummaryWithinItsSecondCallsTheAskOff() = runTest(mainDispatcher) {
        seedDeck(cards = 1)
        val vm = viewModel()
        advanceUntilIdle()
        val effects = recordEffects(vm)

        vm.onGrade(SrsGrade.Good)
        advanceTimeBy(900.milliseconds)
        vm.onClose()
        advanceUntilIdle()

        assertEquals(0, effects.asks())
        assertTrue(ratingGate.isOpen(), "the ask was spent unseen")
    }

    @Test
    fun aGoalMetOnTheLastCardIsCelebratedBeforeAsking() = runTest(mainDispatcher) {
        settingsRepo.setStudySettings(StudySettings(newCardsPerDayGoal = 1))
        seedDeck(cards = 1)
        val vm = viewModel()
        advanceUntilIdle()
        val effects = recordEffects(vm)

        vm.onGrade(SrsGrade.Good)
        advanceUntilIdle()
        assertEquals(0, effects.asks(), "asked over the celebration")
        assertEquals(NO_STORE_RATING_DAY, preferences.storeRatingHistoryValue.lastAskedDay, "the ask was spent unseen")

        vm.onContinueAfterGoal()
        advanceUntilIdle()
        assertEquals(1, effects.asks())
    }

    @Test
    fun aGoalMetMidSessionDoesNotAskWhenItIsDismissed() = runTest(mainDispatcher) {
        settingsRepo.setStudySettings(StudySettings(newCardsPerDayGoal = 1))
        seedDeck(cards = 3)
        val vm = viewModel()
        advanceUntilIdle()
        val effects = recordEffects(vm)

        vm.onGrade(SrsGrade.Good)
        advanceUntilIdle()
        vm.onContinueAfterGoal()
        advanceUntilIdle()

        assertEquals(0, effects.asks())
        assertTrue(ratingGate.isOpenAfterGoal(), "Home was not left owing the ask")
    }

    @Test
    fun meetingTheGoalAndThenFinishingIsOneSession() = runTest(mainDispatcher) {
        preferences.setStoreRatingHistory(StoreRatingHistory())
        settingsRepo.setStudySettings(StudySettings(newCardsPerDayGoal = 1))
        seedDeck(cards = 2)
        val vm = viewModel()
        advanceUntilIdle()

        repeat(2) {
            vm.onGrade(SrsGrade.Good)
            advanceUntilIdle()
        }

        assertIs<StudySessionUiState.Complete>(vm.state.value)
        assertEquals(1, preferences.storeRatingHistoryValue.finishedSessions)
    }

    @Test
    fun aSessionThatCouldNotSaveDoesNotAsk() = runTest(mainDispatcher) {
        seedDeck(cards = 1)
        val vm = viewModel()
        advanceUntilIdle()
        val effects = recordEffects(vm)
        srsRepo.emitFlushFailure(ErrorReason.Offline)

        vm.onGrade(SrsGrade.Good)
        advanceUntilIdle()

        assertEquals(0, effects.asks())
        assertEquals(NO_STORE_RATING_DAY, preferences.storeRatingHistoryValue.lastAskedDay, "the ask was spent unseen")
    }

    @Test
    fun aFinishedPreviewIsNotAFinishedSession() = runTest(mainDispatcher) {
        openTheGate()
        deckRepo.decks["deck1"] = testDeck(id = "deck1", authorPubky = "author")
        cardRepo.seed(testCard("c1", front = "hola", back = "hello", deckId = "deck1"))
        val vm = viewModel(isPreview = true)
        advanceUntilIdle()
        val effects = recordEffects(vm)

        vm.onNextCard()
        advanceUntilIdle()

        assertIs<StudySessionUiState.Complete>(vm.state.value)
        assertEquals(0, effects.asks())
        assertEquals(SESSIONS_BEFORE_ASKING, preferences.storeRatingHistoryValue.finishedSessions)
    }

    @Test
    fun anEmptyQueueIsNotAFinishedSession() = runTest(mainDispatcher) {
        openTheGate()
        seedDeck(cards = 0)
        val effects = recordEffects(viewModel())
        advanceUntilIdle()

        assertEquals(0, effects.asks())
        assertEquals(SESSIONS_BEFORE_ASKING, preferences.storeRatingHistoryValue.finishedSessions)
    }
}
