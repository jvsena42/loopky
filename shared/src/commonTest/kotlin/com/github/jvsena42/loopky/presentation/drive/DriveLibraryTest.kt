package com.github.jvsena42.loopky.presentation.drive

import com.github.jvsena42.loopky.data.repository.CachedDecks
import com.github.jvsena42.loopky.domain.model.DeckCounts
import com.github.jvsena42.loopky.domain.model.MediaRef
import com.github.jvsena42.loopky.testing.FakeDeckRepository
import com.github.jvsena42.loopky.testing.FakeIdentityRepository
import com.github.jvsena42.loopky.testing.FakeSrsRepository
import com.github.jvsena42.loopky.testing.testCard
import com.github.jvsena42.loopky.testing.testDeck
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class DriveLibraryTest {

    private val srs = FakeSrsRepository()
    private val decks = FakeDeckRepository()
    private val identity = FakeIdentityRepository()
    private val library = DriveLibrary(identity, decks, srs)

    private val spanish = testDeck(id = "es", title = "Spanish Basics", frontLang = "es-ES", backLang = "en-US")

    @Test
    fun offersOnlyDecksThatDeclaredBothLanguages() = runTest {
        decks.decks["es"] = spanish
        decks.decks["math"] = testDeck(id = "math", title = "Math")
        srs.due = listOf(testCard("c1", deckId = "es"))

        val loaded = assertIs<DriveDecks.Loaded>(library.decks())

        assertEquals(listOf(DriveDeck("es", "Spanish Basics", DeckCounts(due = 0, new = 1))), loaded.decks)
    }

    @Test
    fun aDeckCarriesItsCoverAndItsOwnAuthor() = runTest {
        val image = MediaRef.Image(path = "", mime = "image/jpeg", sha256 = "", width = null, height = null, url = "https://a.b/c")
        decks.decks["es"] = spanish.copy(coverEmoji = "🇪🇸", coverImageRef = image)
        decks.decks["fr"] = spanish.copy(id = "fr", coverEmoji = " ")

        val covers = assertIs<DriveDecks.Loaded>(library.decks()).decks.associate { it.id to it.cover }

        assertEquals(DriveCover("es", spanish.authorPubky, image, "🇪🇸"), covers["es"])
        assertNull(covers["fr"])
    }

    @Test
    fun aSlowListingFallsBackToTheLastOneWithoutClaimingCounts() = runTest {
        decks.listOwnedGate = CompletableDeferred()
        decks.cached = CachedDecks(owned = listOf(spanish), followed = emptyList())

        val loaded = assertIs<DriveDecks.Loaded>(library.decks())

        assertEquals("es", loaded.decks.single().id)
        assertNull(loaded.decks.single().counts)
    }

    @Test
    fun aSlowListingWithNothingToFallBackOnIsAFailure() = runTest {
        decks.listOwnedGate = CompletableDeferred()

        assertIs<DriveDecks.Failed>(library.decks())
    }

    @Test
    fun signedOutIsItsOwnAnswer() = runTest {
        identity.session = null

        assertEquals(DriveDecks.SignedOut, library.decks())
    }

    @Test
    fun aSpokenRequestFindsADeckByPartOfItsTitle() = runTest {
        decks.decks["es"] = spanish

        assertEquals("es", library.find("spanish")?.id)
        assertEquals("es", library.find("my Spanish Basics deck")?.id)
        assertNull(library.find("german"))
        assertNull(library.find("  "))
    }

    @Test
    fun aSpokenRequestDoesNotWaitForTheNetworkWhenTheDeckIsKnown() = runTest {
        decks.listOwnedGate = CompletableDeferred()
        decks.cached = CachedDecks(owned = listOf(spanish), followed = emptyList())

        assertEquals("es", library.find("spanish")?.id)
        assertEquals(0, currentTime)
    }
}
