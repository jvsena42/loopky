package com.github.jvsena42.loopky.presentation.decks

import com.github.jvsena42.loopky.data.pubky.PubkyError
import com.github.jvsena42.loopky.domain.model.ErrorReason
import com.github.jvsena42.loopky.testing.FakeAppPreferences
import com.github.jvsena42.loopky.testing.FakeCardRepository
import com.github.jvsena42.loopky.testing.FakeCommunityRepository
import com.github.jvsena42.loopky.testing.FakeDeckRepository
import com.github.jvsena42.loopky.testing.FakeDiscoveryRepository
import com.github.jvsena42.loopky.testing.FakeIdentityRepository
import com.github.jvsena42.loopky.testing.FakeMediaRepository
import com.github.jvsena42.loopky.testing.FakeSrsRepository
import com.github.jvsena42.loopky.testing.RecordingTagRepository
import com.github.jvsena42.loopky.testing.testCard
import com.github.jvsena42.loopky.testing.testDeck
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
import kotlin.test.assertIs

/** A deck opened from a link is "gone" only when the homeserver said so. */
@OptIn(ExperimentalCoroutinesApi::class)
class DeckDetailLoadFailureTest {

    private val deckRepo = FakeDeckRepository()
    private val cardRepo = FakeCardRepository()
    private val mainDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel() = DeckDetailViewModel(
        deckId = "deck1",
        authorPubky = "friendpk",
        deckRepository = deckRepo,
        cardRepository = cardRepo,
        identityRepository = FakeIdentityRepository(),
        srsRepository = FakeSrsRepository(),
        mediaRepository = FakeMediaRepository(),
        tagRepository = RecordingTagRepository(),
        discoveryRepository = FakeDiscoveryRepository(),
        appPreferences = FakeAppPreferences(),
        communityRepository = FakeCommunityRepository(),
    )

    @Test
    fun `a deck the homeserver does not have is gone and offers no retry`() = runTest(mainDispatcher) {
        deckRepo.fetchRemoteError =
            PubkyError("Request failed: Server responded with an error: 404 Not Found - Not Found")

        val vm = viewModel()
        advanceUntilIdle()

        assertEquals(DeckDetailUiState.Error(ErrorReason.NotFound, canRetry = false), vm.state.value)
    }

    @Test
    fun `an unreachable homeserver is not a deleted deck and a retry opens it`() = runTest(mainDispatcher) {
        deckRepo.fetchRemoteError = PubkyError("HTTP transport error: error sending request for url")

        val vm = viewModel()
        advanceUntilIdle()
        assertEquals(DeckDetailUiState.Error(ErrorReason.Offline, canRetry = true), vm.state.value)

        deckRepo.fetchRemoteError = null
        deckRepo.decks["deck1"] = testDeck(id = "deck1", authorPubky = "friendpk", cardCount = 1)
        cardRepo.seed(testCard("c0", deckId = "deck1", ord = 0L))
        vm.onRefresh()
        advanceUntilIdle()

        assertIs<DeckDetailUiState.Content>(vm.state.value)
    }

    @Test
    fun `an author whose homeserver is not found is not reported as the reader's account`() = runTest(mainDispatcher) {
        deckRepo.fetchRemoteError = PubkyError("No homeserver found for this pubky")

        val vm = viewModel()
        advanceUntilIdle()

        assertEquals(DeckDetailUiState.Error(ErrorReason.HomeserverLookupFailed), vm.state.value)
    }
}
