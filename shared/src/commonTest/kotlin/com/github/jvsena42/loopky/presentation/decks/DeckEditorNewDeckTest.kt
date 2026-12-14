package com.github.jvsena42.loopky.presentation.decks

import com.github.jvsena42.loopky.domain.model.DeckAnnouncement
import com.github.jvsena42.loopky.domain.model.FormError
import com.github.jvsena42.loopky.testing.FakeAppPreferences
import com.github.jvsena42.loopky.testing.FakeCardRepository
import com.github.jvsena42.loopky.testing.FakeDeckRepository
import com.github.jvsena42.loopky.testing.FakeDiscoveryRepository
import com.github.jvsena42.loopky.testing.FakeIdentityRepository
import com.github.jvsena42.loopky.testing.FakeMediaRepository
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A deck that does not exist yet: what the editor refuses to create, and the announcement it offers. */
@OptIn(ExperimentalCoroutinesApi::class)
class DeckEditorNewDeckTest {

    private val deckRepo = FakeDeckRepository()
    private val discoveryRepo = FakeDiscoveryRepository()
    private val preferences = FakeAppPreferences()
    private val mainDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun emptyDeckViewModel() = DeckEditorViewModel(
        deckId = null,
        deckRepository = deckRepo,
        cardRepository = FakeCardRepository(),
        identityRepository = FakeIdentityRepository(),
        mediaRepository = FakeMediaRepository(),
        discoveryRepository = discoveryRepo,
        appPreferences = preferences,
    )

    /** A new deck with a title and one complete card: the least the editor will save. */
    private fun TestScope.newDeckViewModel(): DeckEditorViewModel {
        val vm = emptyDeckViewModel()
        advanceUntilIdle()
        vm.onTitleChanged("Kanji N5")
        vm.onAddCard()
        val id = vm.state.value.cards.single().id
        vm.onNewCardFrontChanged(id, "hola")
        vm.onNewCardBackChanged(id, "hello")
        return vm
    }

    @Test
    fun `a blank row is not published with a new deck`() = runTest(mainDispatcher) {
        val vm = newDeckViewModel()

        // publish() rejects an empty side, so an untouched Add-card row would fail the save.
        vm.onAddCard()
        vm.onSaveClick()
        advanceUntilIdle()

        val (_, cards) = deckRepo.published.single()
        assertEquals("hola" to "hello", cards.single().let { it.front.text to it.back.text })
    }

    @Test
    fun `a new deck with no cards is refused`() = runTest(mainDispatcher) {
        val vm = emptyDeckViewModel()
        advanceUntilIdle()
        vm.onTitleChanged("Kanji N5")

        vm.onSaveClick()
        advanceUntilIdle()
        assertEquals(FormError.CardsRequired, vm.state.value.cardsError)

        vm.onAddCard()
        assertNull(vm.state.value.cardsError)
        vm.onSaveClick()
        advanceUntilIdle()

        assertEquals(FormError.CardsRequired, vm.state.value.cardsError)
        assertTrue(deckRepo.published.isEmpty())
        assertNull(vm.state.value.sharePrompt)
    }

    @Test
    fun `a card with one side missing blocks the save and says which`() = runTest(mainDispatcher) {
        val vm = newDeckViewModel()
        vm.onAddCard()
        val second = vm.state.value.cards.last().id
        vm.onNewCardFrontChanged(second, "gato")

        vm.onSaveClick()
        advanceUntilIdle()

        val card = vm.state.value.cards.last()
        assertNull(card.frontError)
        assertEquals(FormError.CardSideRequired, card.backError)
        assertTrue(deckRepo.published.isEmpty())

        vm.onNewCardBackChanged(second, "cat")
        assertNull(vm.state.value.cards.last().backError)
        vm.onSaveClick()
        advanceUntilIdle()
        assertEquals(expected = 2, actual = deckRepo.published.single().second.size)
    }

    @Test
    fun `removing a new card takes it out of the count`() = runTest(mainDispatcher) {
        val vm = newDeckViewModel()

        vm.onRemoveNewCard(vm.state.value.cards.single().id)

        assertTrue(vm.state.value.cards.isEmpty())
        assertEquals(expected = 0, actual = vm.state.value.totalCards)
    }

    @Test
    fun `a retry after a failed save writes the same deck`() = runTest(mainDispatcher) {
        val vm = newDeckViewModel()
        deckRepo.publishError = IllegalStateException("timeout")
        vm.onSaveClick()
        advanceUntilIdle()

        deckRepo.publishError = null
        vm.onSaveClick()
        advanceUntilIdle()

        assertEquals(expected = 2, actual = deckRepo.publishAttempts.size)
        assertEquals(expected = 1, actual = deckRepo.publishAttempts.distinct().size)
    }

    @Test
    fun `saving again behind the share prompt does not create a second deck`() = runTest(mainDispatcher) {
        val vm = newDeckViewModel()

        vm.onSaveClick()
        advanceUntilIdle()
        vm.onSaveClick()
        advanceUntilIdle()

        assertEquals(expected = 1, actual = deckRepo.published.size)
        assertNotNull(vm.state.value.sharePrompt)
    }

    @Test
    fun `adding a card to a deck that does not exist yet keeps it in the list`() = runTest(mainDispatcher) {
        val vm = emptyDeckViewModel()
        advanceUntilIdle()

        vm.onAddCard()

        // Nowhere to write it: the deck has no manifest yet, so Save publishes it with the rest.
        assertEquals(expected = 1, actual = vm.state.value.cards.size)
        assertEquals(expected = 1, actual = vm.state.value.totalCards)
    }

    @Test
    fun `creating a deck in the editor offers to announce it`() = runTest(mainDispatcher) {
        val vm = newDeckViewModel()

        vm.onSaveClick()
        advanceUntilIdle()

        val prompt = assertNotNull(vm.state.value.sharePrompt)
        assertEquals(DeckAnnouncement.Kind.Created, prompt.kind)
        assertTrue(prompt.preview.contains("Kanji N5"), prompt.preview)
        assertTrue(discoveryRepo.announcements.isEmpty())
    }

    @Test
    fun `accepting the offer posts and then leaves for the new deck`() = runTest(mainDispatcher) {
        val vm = newDeckViewModel()
        val effects = mutableListOf<DeckEditorEffect>()
        val job = launch { vm.effects.collect { effects.add(it) } }

        vm.onSaveClick()
        advanceUntilIdle()
        // The editor stays put while the offer is up; navigating would take it off screen.
        assertTrue(effects.isEmpty())

        vm.onShareConfirm()
        advanceUntilIdle()
        job.cancel()

        assertEquals(expected = 1, actual = discoveryRepo.announcements.size)
        assertEquals(expected = 2, actual = effects.size)
        assertEquals(DeckEditorEffect.Shared, effects.first())
        assertIs<DeckEditorEffect.SaveSuccess>(effects.last())
    }

    @Test
    fun `declining leaves for the new deck without posting`() = runTest(mainDispatcher) {
        val vm = newDeckViewModel()
        val effects = mutableListOf<DeckEditorEffect>()
        val job = launch { vm.effects.collect { effects.add(it) } }

        vm.onSaveClick()
        advanceUntilIdle()
        vm.onShareDismiss()
        advanceUntilIdle()
        job.cancel()

        assertTrue(discoveryRepo.announcements.isEmpty())
        assertIs<DeckEditorEffect.SaveSuccess>(effects.single())
    }

    @Test
    fun `with sharing off the save leaves immediately`() = runTest(mainDispatcher) {
        preferences.setShareOnPubky(false)
        val vm = newDeckViewModel()
        val effects = mutableListOf<DeckEditorEffect>()
        val job = launch { vm.effects.collect { effects.add(it) } }

        vm.onSaveClick()
        advanceUntilIdle()
        job.cancel()

        assertNull(vm.state.value.sharePrompt)
        assertIs<DeckEditorEffect.SaveSuccess>(effects.single())
    }
}
