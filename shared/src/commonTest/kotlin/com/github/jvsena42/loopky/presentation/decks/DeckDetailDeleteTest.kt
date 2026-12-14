package com.github.jvsena42.loopky.presentation.decks

import com.github.jvsena42.loopky.testing.FakeAppPreferences
import com.github.jvsena42.loopky.testing.FakeCardRepository
import com.github.jvsena42.loopky.testing.FakeCommunityRepository
import com.github.jvsena42.loopky.testing.FakeDeckRepository
import com.github.jvsena42.loopky.testing.FakeDiscoveryRepository
import com.github.jvsena42.loopky.testing.FakeIdentityRepository
import com.github.jvsena42.loopky.testing.FakeMediaRepository
import com.github.jvsena42.loopky.testing.FakeSrsRepository
import com.github.jvsena42.loopky.testing.RecordingTagRepository
import com.github.jvsena42.loopky.testing.TEST_PUBKY
import com.github.jvsena42.loopky.testing.communityPost
import com.github.jvsena42.loopky.testing.testDeck
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Deleting a deck offers to delete the post that announced it, which would otherwise link to nothing. */
@OptIn(ExperimentalCoroutinesApi::class)
class DeckDetailDeleteTest {

    private val deckRepo = FakeDeckRepository()
    private val communityRepo = FakeCommunityRepository()
    private val main = StandardTestDispatcher()
    private val post = communityPost(id = "a1", author = TEST_PUBKY)

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(main)
        deckRepo.decks["deck1"] = testDeck(id = "deck1", authorPubky = TEST_PUBKY)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel() = DeckDetailViewModel(
        deckId = "deck1",
        deckRepository = deckRepo,
        cardRepository = FakeCardRepository(),
        identityRepository = FakeIdentityRepository(),
        srsRepository = FakeSrsRepository(),
        mediaRepository = FakeMediaRepository(),
        tagRepository = RecordingTagRepository(),
        discoveryRepository = FakeDiscoveryRepository(),
        appPreferences = FakeAppPreferences(),
        communityRepository = communityRepo,
    )

    /** Deletes the deck, runs [answer], and returns what the screen was told. */
    private fun TestScope.deleteDeck(answer: (DeckDetailViewModel) -> Unit = {}): List<DeckDetailEffect> {
        val vm = viewModel()
        advanceUntilIdle()
        val effects = mutableListOf<DeckDetailEffect>()
        val job = launch { vm.effects.collect { effects += it } }
        vm.onDeleteDeck()
        vm.onConfirmDelete()
        advanceUntilIdle()
        assertTrue("deck1" !in deckRepo.decks)
        answer(vm)
        advanceUntilIdle()
        job.cancel()
        return effects
    }

    @Test
    fun `a deck nobody was told about is just deleted`() = runTest(main) {
        assertEquals(listOf<DeckDetailEffect>(DeckDetailEffect.Deleted), deleteDeck())
    }

    @Test
    fun `an indexer that cannot answer does not hold the screen`() = runTest(main) {
        communityRepo.announcements["deck1"] = Result.failure(IllegalStateException("503"))

        assertEquals(listOf<DeckDetailEffect>(DeckDetailEffect.Deleted), deleteDeck())
    }

    @Test
    fun `the post is deleted only when asked to`() = runTest(main) {
        communityRepo.announcements["deck1"] = Result.success(listOf(post))

        val effects = deleteDeck { vm ->
            assertTrue(assertIs<DeckDetailUiState.Content>(vm.state.value).offerPostDelete)
            assertTrue(communityRepo.deleted.isEmpty())
            vm.onConfirmPostDelete()
            // An iOS alert reports the button and then its own dismissal.
            vm.onKeepPost()
        }

        assertEquals(listOf(post.uri), communityRepo.deleted)
        assertEquals(listOf<DeckDetailEffect>(DeckDetailEffect.Deleted), effects)
    }

    @Test
    fun `keeping the post leaves the screen with the post up`() = runTest(main) {
        communityRepo.announcements["deck1"] = Result.success(listOf(post))

        val effects = deleteDeck { it.onKeepPost() }

        assertTrue(communityRepo.deleted.isEmpty())
        assertEquals(listOf<DeckDetailEffect>(DeckDetailEffect.Deleted), effects)
    }

    @Test
    fun `a post that could not be deleted is reported before leaving`() = runTest(main) {
        communityRepo.announcements["deck1"] = Result.success(listOf(post))
        communityRepo.writeFailure = IllegalStateException("offline")

        val effects = deleteDeck { it.onConfirmPostDelete() }

        assertEquals(listOf(DeckDetailEffect.PostDeleteFailed, DeckDetailEffect.Deleted), effects)
    }
}
