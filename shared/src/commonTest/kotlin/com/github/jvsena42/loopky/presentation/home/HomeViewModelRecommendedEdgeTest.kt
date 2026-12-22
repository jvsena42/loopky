package com.github.jvsena42.loopky.presentation.home

import com.github.jvsena42.loopky.data.repository.DiscoveryRepository
import com.github.jvsena42.loopky.data.repository.RecommendedDeck
import com.github.jvsena42.loopky.domain.model.RecapClock
import com.github.jvsena42.loopky.testing.FakeAppPreferences
import com.github.jvsena42.loopky.testing.FakeDeckRepository
import com.github.jvsena42.loopky.testing.FakeDiscoveryRepository
import com.github.jvsena42.loopky.testing.FakeIdentityRepository
import com.github.jvsena42.loopky.testing.FakeSettingsRepository
import com.github.jvsena42.loopky.testing.FakeSrsRepository
import com.github.jvsena42.loopky.testing.fakeSession
import com.github.jvsena42.loopky.testing.testDeck
import com.github.jvsena42.loopky.testing.testStoreRatingGate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelRecommendedEdgeTest {

    private val identityRepo = FakeIdentityRepository(session = fakeSession(pubky = "accountA", displayName = "Ana"))
    private val deckRepo = FakeDeckRepository()
    private val fakeDiscovery = FakeDiscoveryRepository()

    /** Holds [recommendedDecks] until [gate] completes, so a test can act while it is in flight. */
    private class GatedDiscovery(private val inner: FakeDiscoveryRepository) : DiscoveryRepository by inner {
        var gate: CompletableDeferred<Unit>? = null
        var calls = 0
        override suspend fun recommendedDecks(languageCode: String?, limit: Int): List<RecommendedDeck> {
            calls++
            gate?.await()
            return inner.recommendedDecks(languageCode, limit)
        }
    }

    private val discovery = GatedDiscovery(fakeDiscovery)
    private val mainDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(languageTag: String? = "pt-BR") = HomeViewModel(
        identityRepository = identityRepo,
        deckRepository = deckRepo,
        srsRepository = FakeSrsRepository(),
        settingsRepository = FakeSettingsRepository(),
        appPreferences = FakeAppPreferences(),
        recapClock = RecapClock(systemNow = { 1_792_454_400_000L }),
        discoveryRepository = discovery,
        storeRatingGate = testStoreRatingGate(),
        languageTag = languageTag,
    )

    private fun rec(id: String, author: String = "author", followers: Int = 1) =
        RecommendedDeck(testDeck(id = id, authorPubky = author, cardCount = 5), followerCount = followers)

    @Test
    fun recommendationsSurviveASilentReloadWhileInFlight() = runTest {
        fakeDiscovery.recommended = listOf(rec("popular"))
        discovery.gate = CompletableDeferred()
        val vm = viewModel()
        advanceUntilIdle()
        assertTrue(assertIs<HomeUiState.Empty>(vm.state.value).recommendationsLoading)

        deckRepo.emitChange()
        advanceUntilIdle()
        discovery.gate!!.complete(Unit)
        advanceUntilIdle()

        val state = assertIs<HomeUiState.Empty>(vm.state.value)
        assertFalse(state.recommendationsLoading)
        assertEquals(listOf("popular"), state.recommendations.map { it.id })
        assertEquals(1, discovery.calls)
    }

    @Test
    fun recommendationsSurviveASilentReloadAfterArriving() = runTest {
        fakeDiscovery.recommended = listOf(rec("popular"))
        val vm = viewModel()
        advanceUntilIdle()

        deckRepo.emitChange()
        advanceUntilIdle()

        val state = assertIs<HomeUiState.Empty>(vm.state.value)
        assertEquals(listOf("popular"), state.recommendations.map { it.id })
        assertFalse(state.recommendationsLoading)
    }

    @Test
    fun followingADeckTurnsEmptyIntoContent() = runTest {
        fakeDiscovery.recommended = listOf(rec("popular", author = "author1"))
        val vm = viewModel()
        advanceUntilIdle()
        assertIs<HomeUiState.Empty>(vm.state.value)

        deckRepo.followDeck(testDeck(id = "popular", authorPubky = "author1", cardCount = 5)).getOrThrow()
        advanceUntilIdle()

        val state = assertIs<HomeUiState.Content>(vm.state.value)
        assertEquals(listOf("popular"), state.decks.map { it.id })
    }

    @Test
    fun followingWhileRecommendationsAreInFlightDoesNotFallBackToEmpty() = runTest {
        fakeDiscovery.recommended = listOf(rec("popular"))
        discovery.gate = CompletableDeferred()
        val vm = viewModel()
        advanceUntilIdle()

        deckRepo.followDeck(testDeck(id = "popular", authorPubky = "author", cardCount = 5)).getOrThrow()
        advanceUntilIdle()
        discovery.gate!!.complete(Unit)
        advanceUntilIdle()

        assertIs<HomeUiState.Content>(vm.state.value)
    }

    @Test
    fun unfollowingTheLastDeckShowsRecommendations() = runTest {
        fakeDiscovery.recommended = listOf(rec("popular"))
        val deck = testDeck(id = "mine", authorPubky = "other", cardCount = 5)
        deckRepo.followDeck(deck).getOrThrow()
        val vm = viewModel()
        advanceUntilIdle()
        assertIs<HomeUiState.Content>(vm.state.value)
        assertEquals(0, discovery.calls)

        deckRepo.unfollowDeck(deck.authorPubky, deck.id).getOrThrow()
        advanceUntilIdle()

        val state = assertIs<HomeUiState.Empty>(vm.state.value)
        assertEquals(listOf("popular"), state.recommendations.map { it.id })
    }

    /** A signed-out reader still lands on Empty; the network's decks are not account-specific. */
    @Test
    fun aGuestIsRecommendedDecksToo() = runTest {
        identityRepo.session = null
        fakeDiscovery.recommended = listOf(rec("popular"))
        val vm = viewModel()
        advanceUntilIdle()

        val state = assertIs<HomeUiState.Empty>(vm.state.value)
        assertEquals(listOf("popular"), state.recommendations.map { it.id })
    }

    @Test
    fun aNullLanguageIsPassedThrough() = runTest {
        viewModel(languageTag = null)
        advanceUntilIdle()

        assertEquals(listOf<String?>(null), fakeDiscovery.recommendedRequests)
    }

    @Test
    fun nothingToRecommendEndsTheLoadingState() = runTest {
        fakeDiscovery.recommended = emptyList()
        val vm = viewModel()
        advanceUntilIdle()

        val state = assertIs<HomeUiState.Empty>(vm.state.value)
        assertFalse(state.recommendationsLoading)
        assertTrue(state.recommendations.isEmpty())
    }

    /**
     * Ranking reads the signed-in account's blocks and excludes its own decks, so a list computed
     * for account A is not account B's. Fails if the VM keeps A's list after the session changes.
     */
    @Test
    fun anAccountSwitchInTheSameViewModelRefetchesRecommendations() = runTest {
        fakeDiscovery.recommended = listOf(rec("forA"))
        val vm = viewModel()
        advanceUntilIdle()

        identityRepo.session = fakeSession(pubky = "accountB", displayName = "Bea")
        fakeDiscovery.recommended = listOf(rec("forB"))
        vm.onRefresh()
        advanceUntilIdle()

        val state = assertIs<HomeUiState.Empty>(vm.state.value)
        assertEquals("accountB", state.identity?.pubky)
        assertEquals(listOf("forB"), state.recommendations.map { it.id })
    }

    /**
     * An indexer outage answers an empty list, and the VM caches that for the whole session:
     * even an explicit pull-to-refresh never asks again.
     */
    @Test
    fun anEmptyAnswerIsRetriedOnAnExplicitRefresh() = runTest {
        fakeDiscovery.recommended = emptyList()
        val vm = viewModel()
        advanceUntilIdle()

        fakeDiscovery.recommended = listOf(rec("back"))
        vm.onRefresh()
        advanceUntilIdle()

        assertEquals(listOf("back"), assertIs<HomeUiState.Empty>(vm.state.value).recommendations.map { it.id })
    }
}
