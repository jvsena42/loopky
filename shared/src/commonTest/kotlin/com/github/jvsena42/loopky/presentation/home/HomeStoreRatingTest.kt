package com.github.jvsena42.loopky.presentation.home

import com.github.jvsena42.loopky.data.storage.StoreRatingGate.Companion.SESSIONS_BEFORE_ASKING
import com.github.jvsena42.loopky.data.storage.StoreRatingHistory
import com.github.jvsena42.loopky.domain.model.ErrorReason
import com.github.jvsena42.loopky.domain.model.RecapClock
import com.github.jvsena42.loopky.testing.FakeAppPreferences
import com.github.jvsena42.loopky.testing.FakeDeckRepository
import com.github.jvsena42.loopky.testing.FakeDiscoveryRepository
import com.github.jvsena42.loopky.testing.FakeIdentityRepository
import com.github.jvsena42.loopky.testing.FakeSettingsRepository
import com.github.jvsena42.loopky.testing.FakeSrsRepository
import com.github.jvsena42.loopky.testing.fakeSession
import com.github.jvsena42.loopky.testing.testStoreRatingGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** When Home asks for a store rating. How often is `StoreRatingGateTest`'s. */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeStoreRatingTest {

    private val srsRepo = FakeSrsRepository()
    private val preferences = FakeAppPreferences(
        storeRatingHistory = StoreRatingHistory(finishedSessions = SESSIONS_BEFORE_ASKING),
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

    private fun viewModel() = HomeViewModel(
        identityRepository = FakeIdentityRepository(session = fakeSession(displayName = "Ana")),
        deckRepository = FakeDeckRepository(),
        srsRepository = srsRepo,
        settingsRepository = FakeSettingsRepository(),
        appPreferences = preferences,
        recapClock = RecapClock(systemNow = { 1_792_454_400_000L }),
        discoveryRepository = FakeDiscoveryRepository(),
        storeRatingGate = ratingGate,
        languageTag = "pt-BR",
    )

    /** Unconfined, because `advanceUntilIdle` stops without resuming a background collector. */
    private fun TestScope.collectEffects(vm: HomeViewModel): List<HomeEffect> {
        val effects = mutableListOf<HomeEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.toList(effects) }
        return effects
    }

    private fun List<HomeEffect>.asks() = count { it == HomeEffect.RequestStoreRating }

    @Test
    fun homeAsksForARatingOnlyAfterAGoalWasJustReached() = runTest(mainDispatcher) {
        val vm = viewModel()
        val effects = collectEffects(vm)

        vm.onShown()
        advanceUntilIdle()
        assertEquals(0, effects.asks(), "asked on a plain launch")

        ratingGate.noteGoalReached()
        vm.onShown()
        advanceUntilIdle()
        assertEquals(1, effects.asks())
    }

    @Test
    fun leavingHomeKeepsTheRatingForTheNextVisit() = runTest(mainDispatcher) {
        ratingGate.noteGoalReached()
        val vm = viewModel()
        val effects = collectEffects(vm)

        vm.onShown()
        runCurrent()
        vm.onHidden()
        advanceUntilIdle()
        assertEquals(0, effects.asks(), "asked over the next screen")

        vm.onShown()
        advanceUntilIdle()
        assertEquals(1, effects.asks())
    }

    @Test
    fun startingToStudyCallsTheRatingOffAtTheTap() = runTest(mainDispatcher) {
        ratingGate.noteGoalReached()
        val vm = viewModel()
        val effects = collectEffects(vm)

        vm.onShown()
        runCurrent()
        vm.onStartStudyClick()
        advanceUntilIdle()

        assertEquals(0, effects.asks())
        assertTrue(ratingGate.isOpenAfterGoal(), "the ask was spent unseen")
    }

    @Test
    fun anAskThatWasLaunchedIsNotRepeatedOnTheNextVisit() = runTest(mainDispatcher) {
        ratingGate.noteGoalReached()
        val vm = viewModel()
        val effects = collectEffects(vm)

        vm.onShown()
        advanceUntilIdle()
        vm.onStoreRatingAsked()
        advanceUntilIdle()
        ratingGate.noteGoalReached()
        vm.onShown()
        advanceUntilIdle()

        assertEquals(1, effects.asks())
    }

    @Test
    fun aSaveThatFailsAfterTheSessionClosedCallsTheRatingOff() = runTest(mainDispatcher) {
        ratingGate.noteGoalReached()
        val vm = viewModel()
        val effects = collectEffects(vm)

        vm.onShown()
        runCurrent()
        srsRepo.emitFlushFailure(ErrorReason.Offline)
        advanceUntilIdle()

        assertEquals(0, effects.asks())
    }
}
