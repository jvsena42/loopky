package com.github.jvsena42.loopky.presentation.home

import com.github.jvsena42.loopky.data.pubky.PubkyError
import com.github.jvsena42.loopky.data.repository.CachedDecks
import com.github.jvsena42.loopky.data.repository.RecommendedDeck
import com.github.jvsena42.loopky.data.repository.SettingsOrigin
import com.github.jvsena42.loopky.data.storage.StoreRatingGate
import com.github.jvsena42.loopky.domain.model.ErrorReason
import com.github.jvsena42.loopky.domain.model.PubkyIdentity
import com.github.jvsena42.loopky.domain.model.RecapClock
import com.github.jvsena42.loopky.domain.model.SrsGrade
import com.github.jvsena42.loopky.domain.model.SrsState
import com.github.jvsena42.loopky.domain.model.StudySettings
import com.github.jvsena42.loopky.testing.FakeAppPreferences
import com.github.jvsena42.loopky.testing.FakeDeckRepository
import com.github.jvsena42.loopky.testing.FakeDiscoveryRepository
import com.github.jvsena42.loopky.testing.FakeIdentityRepository
import com.github.jvsena42.loopky.testing.FakeSettingsRepository
import com.github.jvsena42.loopky.testing.FakeSrsRepository
import com.github.jvsena42.loopky.testing.TEST_PUBKY
import com.github.jvsena42.loopky.testing.fakeSession
import com.github.jvsena42.loopky.testing.testCard
import com.github.jvsena42.loopky.testing.testCoverImage
import com.github.jvsena42.loopky.testing.testDeck
import com.github.jvsena42.loopky.testing.testStoreRatingGate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {

    private val identityRepo = FakeIdentityRepository(session = fakeSession(displayName = "Ana"))
    private val deckRepo = FakeDeckRepository()
    private val srsRepo = FakeSrsRepository()
    private val discoveryRepo = FakeDiscoveryRepository()

    private val mainDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private var settingsRepo = FakeSettingsRepository()

    private fun viewModel() = HomeViewModel(
        identityRepository = identityRepo,
        deckRepository = deckRepo,
        srsRepository = srsRepo,
        settingsRepository = settingsRepo,
        appPreferences = preferences,
        recapClock = RecapClock(systemNow = { now }),
        discoveryRepository = discoveryRepo,
        storeRatingGate = ratingGate,
        languageTag = "pt-BR",
    )

    private val preferences = FakeAppPreferences()
    private val ratingGate = testStoreRatingGate(preferences)

    /** 20 October 2026 unless a test moves it: outside the recap window. */
    private var now = 1_792_454_400_000L

    /** Subscribes eagerly so effects emitted by the init-launched load are not dropped. */
    private fun TestScope.collectEffects(vm: HomeViewModel): List<HomeEffect> {
        val effects = mutableListOf<HomeEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effects.collect { effects.add(it) }
        }
        return effects
    }

    @Test
    fun contentLoadAggregatesDecksAndDueCounts() = runTest {
        deckRepo.decks["deck1"] = testDeck(
            id = "deck1",
            title = "Spanish",
            cardCount = 2,
        )
        deckRepo.decks["deck2"] = testDeck(id = "deck2", title = "Biology")
        srsRepo.due = listOf(testCard("c1", deckId = "deck1"), testCard("c2", deckId = "deck1"))
        srsRepo.seedDue("deck1", "c1", "c2")
        val vm = viewModel()

        advanceUntilIdle()

        val state = assertIs<HomeUiState.Content>(vm.state.value)
        assertEquals("Ana", state.identity?.displayName)
        assertEquals(expected = 2, actual = state.dueToday)
        assertEquals(expected = 0, actual = state.doneToday)
        assertEquals(expected = 2, actual = state.decks.size)
        val spanish = state.decks.first { it.id == "deck1" }
        assertEquals(expected = 2, actual = spanish.dueCount)
        assertEquals(expected = 2, actual = spanish.cardCount)
        assertEquals(expected = "S", actual = spanish.coverEmoji)
        assertEquals(expected = 0, actual = state.decks.first { it.id == "deck2" }.dueCount)
    }

    /** Home used to derive the cover from the title alone, so an author's emoji never reached it. */
    @Test
    fun aDeckWithACoverEmojiShowsItRatherThanTheTitlesInitial() = runTest {
        val flag = "🇪🇸"
        deckRepo.decks["deck1"] = testDeck(id = "deck1", title = "Spanish", coverEmoji = flag)
        val vm = viewModel()

        advanceUntilIdle()

        val state = assertIs<HomeUiState.Content>(vm.state.value)
        assertEquals(expected = flag, actual = state.decks.first { it.id == "deck1" }.coverEmoji)
    }

    @Test
    fun theCachedLibraryPaintsBeforeAnythingHasBeenListed() = runTest {
        deckRepo.cached = CachedDecks(
            owned = listOf(testDeck(id = "deck1", title = "Spanish", cardCount = 2)),
            followed = emptyList(),
        )
        deckRepo.listOwnedGate = CompletableDeferred()
        val vm = viewModel()

        advanceUntilIdle()

        // The listing has not answered, and the deck is already on screen.
        val state = assertIs<HomeUiState.Content>(vm.state.value)
        assertEquals(listOf("Spanish"), state.decks.map { it.title })
    }

    /**
     * The cached paint knows the decks and not the review state, and "0 due" over a deck with two
     * cards waiting renders as "🎉 You're all caught up" — a congratulation the app takes back a
     * second later.
     */
    @Test
    fun theCachedPaintNeverClaimsYouAreCaughtUp() = runTest {
        deckRepo.cached = CachedDecks(
            owned = listOf(testDeck(id = "deck1", title = "Spanish", cardCount = 2)),
            followed = emptyList(),
        )
        deckRepo.listOwnedGate = CompletableDeferred()
        val vm = viewModel()

        advanceUntilIdle()

        val cachedPaint = assertIs<HomeUiState.Content>(vm.state.value)
        assertFalse(cachedPaint.countsKnown)
        assertFalse(cachedPaint.isCaughtUp)

        // …and once the real counts land, the state says so.
        deckRepo.decks["deck1"] = testDeck(id = "deck1", title = "Spanish", cardCount = 2)
        deckRepo.listOwnedGate?.complete(Unit)
        advanceUntilIdle()

        assertTrue(assertIs<HomeUiState.Content>(vm.state.value).countsKnown)
    }

    /**
     * A deck whose review state did not load whole has cards that read as never seen, so its count
     * is a wrong number rather than a small one (#494). It loses its own badge and its share of the
     * totals — not every other deck's — and gets them back once studying re-reads it.
     */
    @Test
    fun reviewStateThatDidNotLoadWholeIsNotCounted() = runTest {
        deckRepo.decks["deck1"] = testDeck(id = "deck1", title = "Spanish", cardCount = 1)
        deckRepo.decks["deck2"] = testDeck(id = "deck2", title = "French", cardCount = 1)
        srsRepo.due = listOf(testCard("c1", deckId = "deck1"), testCard("f1", deckId = "deck2"))
        srsRepo.unreadDecks += "deck1"
        val vm = viewModel()

        advanceUntilIdle()

        val partial = assertIs<HomeUiState.Content>(vm.state.value)
        assertTrue(partial.countsKnown)
        assertEquals(mapOf("deck1" to false, "deck2" to true), partial.decks.associate { it.id to it.countsKnown })
        assertEquals(expected = 1, actual = partial.newToday)

        srsRepo.unreadDecks.clear()
        srsRepo.dueForDeck("deck1")
        val state = SrsState("c1", dueAt = 0L, intervalDays = 1, easeFactor = 2.5, repetitions = 1, lastGrade = null)
        srsRepo.upsert("deck1", state).getOrThrow()
        advanceUntilIdle()

        val healed = assertIs<HomeUiState.Content>(vm.state.value)
        assertTrue(healed.decks.all { it.countsKnown })
        assertEquals(expected = 1, actual = healed.dueToday)
    }

    @Test
    fun aDeckWhoseStateDidNotLoadNeverReadsAsCaughtUp() = runTest {
        deckRepo.decks["deck1"] = testDeck(id = "deck1", title = "Spanish", cardCount = 1)
        srsRepo.unreadDecks += "deck1"
        val vm = viewModel()

        advanceUntilIdle()

        assertFalse(assertIs<HomeUiState.Content>(vm.state.value).isCaughtUp)
    }

    /**
     * The goal is the one number on the cached paint that comes from a *setting* rather than a
     * count, and reading it off an unloaded repository yields the built-in 20 — so the hero told a
     * reader whose goal is 50 "0 of 10 new cards today", which is a number nobody chose.
     */
    @Test
    fun theCachedPaintShowsTheUsersOwnGoalNotTheBuiltInDefault() = runTest {
        settingsRepo = FakeSettingsRepository(origin = SettingsOrigin.Defaults).apply {
            mirrored = StudySettings.Default.copy(newCardsPerDayGoal = 50)
        }
        deckRepo.cached = CachedDecks(
            owned = listOf(testDeck(id = "deck1", title = "Spanish", cardCount = 2)),
            followed = emptyList(),
        )
        deckRepo.listOwnedGate = CompletableDeferred()
        val vm = viewModel()

        advanceUntilIdle()

        val state = assertIs<HomeUiState.Content>(vm.state.value)
        assertFalse(state.countsKnown)
        assertEquals(expected = 50, actual = state.newCardsGoal)
    }

    @Test
    fun aFreshImportIsNotCaughtUpAndDoesNotHeadlineTheWholeDeck() = runTest {
        // #101 §7: 1669 never-seen cards read as "1669 due" and offered an unclimbable wall.
        deckRepo.decks["deck1"] = testDeck(id = "deck1", title = "Biochemistry", cardCount = 200)
        srsRepo.due = (1..200).map { testCard("c$it", deckId = "deck1") }
        val vm = viewModel()

        advanceUntilIdle()

        val state = assertIs<HomeUiState.Content>(vm.state.value)
        assertEquals(expected = 0, actual = state.dueToday, "unseen cards are not overdue")
        assertEquals(expected = 200, actual = state.newToday)
        assertFalse(state.isCaughtUp, "a deck you have never opened is not 'all caught up'")
        // The headline is the day's intent, not the backlog.
        assertEquals(expected = state.newCardsGoal, actual = state.studyTarget)
    }

    @Test
    fun theHeadlineCountsRealReviewsOnTopOfTheGoal() = runTest {
        deckRepo.decks["deck1"] = testDeck(id = "deck1", cardCount = 100)
        srsRepo.due = (1..100).map { testCard("c$it", deckId = "deck1") }
        srsRepo.seedDue("deck1", "c1", "c2", "c3")
        val vm = viewModel()

        advanceUntilIdle()

        val state = assertIs<HomeUiState.Content>(vm.state.value)
        assertEquals(expected = 3, actual = state.dueToday)
        assertEquals(expected = 97, actual = state.newToday)
        assertEquals(expected = 3 + state.newCardsGoal, actual = state.studyTarget)
    }

    @Test
    fun pastTheGoalTheHeadlineShowsWhatIsActuallyLeft() = runTest {
        // Clamping to the goal's remaining room would render "0 cards to review" above a Start
        // studying button and a deck row reading "2 new" — a soft goal telling the user to stop.
        deckRepo.decks["deck1"] = testDeck(id = "deck1", cardCount = 2)
        srsRepo.due = listOf(testCard("c1", deckId = "deck1"), testCard("c2", deckId = "deck1"))
        settingsRepo.setStudySettings(StudySettings(newCardsPerDayGoal = 7))
        srsRepo.setDailyProgress(newCards = 10, reviews = 10)
        val vm = viewModel()

        advanceUntilIdle()

        val state = assertIs<HomeUiState.Content>(vm.state.value)
        assertEquals(expected = 2, actual = state.newToday)
        assertEquals(expected = 2, actual = state.studyTarget, "the headline hid the remaining cards")
        assertFalse(state.isCaughtUp)
    }

    @Test
    fun emptyDeckListShowsEmptyState() = runTest {
        val vm = viewModel()

        advanceUntilIdle()

        assertEquals("Ana", assertIs<HomeUiState.Empty>(vm.state.value).identity?.displayName)
    }

    @Test
    fun emptyStateRecommendsDecksForTheDeviceLanguageInTheRepositorysOrder() = runTest {
        discoveryRepo.recommended = listOf(
            RecommendedDeck(testDeck(id = "popular", authorPubky = "author1", cardCount = 30), followerCount = 9),
            RecommendedDeck(testDeck(id = "quiet", authorPubky = "author2", cardCount = 5), followerCount = 1),
        )
        val vm = viewModel()

        advanceUntilIdle()

        val state = assertIs<HomeUiState.Empty>(vm.state.value)
        assertEquals(listOf<String?>("pt-BR"), discoveryRepo.recommendedRequests)
        assertFalse(state.recommendationsLoading)
        assertEquals(listOf("popular", "quiet"), state.recommendations.map { it.id })
        assertEquals(9, state.recommendations.first().followerCount)
    }

    @Test
    fun aRecommendedDeckOpensWithItsAuthor() = runTest {
        discoveryRepo.recommended = listOf(
            RecommendedDeck(testDeck(id = "popular", authorPubky = "author1", cardCount = 30), followerCount = 9),
        )
        val vm = viewModel()
        val effects = collectEffects(vm)
        advanceUntilIdle()

        vm.onRecommendedDeckClick("popular", "author1")
        advanceUntilIdle()

        assertEquals<HomeEffect>(HomeEffect.NavigateDeck("popular", "author1"), effects.last())
    }

    /** A reload fires on every deck change; re-ranking the network each time would be the slow part twice. */
    @Test
    fun recommendationsAreFetchedOncePerSession() = runTest {
        discoveryRepo.recommended = listOf(
            RecommendedDeck(testDeck(id = "popular", authorPubky = "author1", cardCount = 30), followerCount = 9),
        )
        val vm = viewModel()
        advanceUntilIdle()

        vm.onRefresh()
        advanceUntilIdle()

        assertEquals(1, discoveryRepo.recommendedRequests.size)
        assertFalse(assertIs<HomeUiState.Empty>(vm.state.value).recommendationsLoading)
    }

    @Test
    fun aUserWithDecksIsNotRecommendedAny() = runTest {
        deckRepo.decks["deck1"] = testDeck(id = "deck1", cardCount = 1)
        viewModel()

        advanceUntilIdle()

        assertTrue(discoveryRepo.recommendedRequests.isEmpty())
    }

    @Test
    fun greetingCarriesThePubkyWhenTheresNoDisplayName() = runTest {
        identityRepo.session = fakeSession(pubky = "abcdefgh", displayName = null)
        val vm = viewModel()

        advanceUntilIdle()

        // Naming the user is the platform layer's job — the state only says who they are.
        val identity = assertIs<HomeUiState.Empty>(vm.state.value).identity
        assertEquals("abcdefgh", identity?.pubky)
        assertNull(identity?.displayName)
    }

    @Test
    fun greetingPicksUpANameEditedAfterSignIn() = runTest {
        identityRepo.session = fakeSession(pubky = "abcdefgh", displayName = null)
        identityRepo.profiles["abcdefgh"] =
            PubkyIdentity("abcdefgh", "Cosmic-Crystal-Panda", avatarUrl = null, bio = null)
        val vm = viewModel()

        advanceUntilIdle()

        assertEquals(
            "Cosmic-Crystal-Panda",
            assertIs<HomeUiState.Empty>(vm.state.value).identity?.displayName,
        )
    }

    @Test
    fun owningDecksWithNothingDueIsCaughtUpNotEmpty() = runTest {
        // The bug: after finishing a session, Home showed the zero-decks empty state and told a
        // user who owns decks to "create or import a deck".
        deckRepo.decks["deck1"] = testDeck(id = "deck1", cardCount = 1)
        srsRepo.due = emptyList()
        srsRepo.nextDue = 9_999L
        val vm = viewModel()

        advanceUntilIdle()

        val state = assertIs<HomeUiState.Content>(vm.state.value)
        assertTrue(state.isCaughtUp)
        assertEquals(9_999L, state.nextDueAtMillis)
    }

    @Test
    fun havingCardsDueIsNotCaughtUp() = runTest {
        deckRepo.decks["deck1"] = testDeck(id = "deck1", cardCount = 1)
        srsRepo.due = listOf(testCard("c1", deckId = "deck1"))
        val vm = viewModel()

        advanceUntilIdle()

        val state = assertIs<HomeUiState.Content>(vm.state.value)
        assertTrue(!state.isCaughtUp)
        assertEquals(null, state.nextDueAtMillis, "next-due lookup should be skipped when cards are due")
    }

    @Test
    fun genericFailureShowsErrorWithoutSigningOut() = runTest {
        deckRepo.listOwnedError = IllegalStateException("electrum hiccup")
        val vm = viewModel()
        val effects = collectEffects(vm)

        advanceUntilIdle()

        val state = assertIs<HomeUiState.Error>(vm.state.value)
        assertEquals(ErrorReason.Unknown, state.reason)
        assertEquals(expected = 0, actual = identityRepo.signOutCount)
        assertTrue(effects.isEmpty())
    }

    @Test
    fun sessionExpiredFailureSignsOutAndNavigatesToOnboarding() = runTest {
        deckRepo.listOwnedError = PubkyError("session expired")
        val vm = viewModel()
        val effects = collectEffects(vm)

        advanceUntilIdle()

        val state = assertIs<HomeUiState.Error>(vm.state.value)
        assertEquals(ErrorReason.SessionExpired, state.reason)
        assertEquals(expected = 1, actual = identityRepo.signOutCount)
        assertEquals(listOf<HomeEffect>(HomeEffect.NavigateToOnboarding), effects)
    }

    @Test
    fun reloadsWhenADeckIsPublishedOrDeleted() = runTest {
        // Reproduces the reported bug: publish a deck, come back to this tab, and it still
        // says you have none because the VM only ever loaded once.
        val vm = viewModel()
        advanceUntilIdle()
        assertIs<HomeUiState.Empty>(vm.state.value)

        deckRepo.decks["deck1"] = testDeck(id = "deck1", cardCount = 1)
        deckRepo.emitChange()
        advanceUntilIdle()

        assertIs<HomeUiState.Content>(vm.state.value)
    }

    @Test
    fun reloadsWhenCardsAreReviewed() = runTest {
        // Reproduces the reported bug: study a deck, come back to Home, and it still shows the
        // due count from before the session because the VM only reloaded on deck changes.
        deckRepo.decks["deck1"] = testDeck(
            id = "deck1",
            cardCount = 2,
        )
        val cards = listOf(testCard("c1", deckId = "deck1"), testCard("c2", deckId = "deck1"))
        srsRepo.due = cards
        srsRepo.seedDue("deck1", "c1", "c2")
        val vm = viewModel()
        advanceUntilIdle()
        assertEquals(expected = 2, actual = assertIs<HomeUiState.Content>(vm.state.value).dueToday)

        // Grading empties the queue the way a finished study session does.
        cards.forEach { srsRepo.review(it, SrsGrade.Good) }
        srsRepo.due = emptyList()
        srsRepo.nextDue = 42L
        advanceUntilIdle()

        val state = assertIs<HomeUiState.Content>(vm.state.value)
        assertEquals(expected = 0, actual = state.dueToday)
        assertEquals(expected = 0, actual = state.decks.first { it.id == "deck1" }.dueCount)
        assertTrue(state.isCaughtUp)
        assertEquals(expected = 42L, actual = state.nextDueAtMillis)
    }

    @Test
    fun aReviewUpdatesTheCountsWithoutRelistingTheDecks() = runTest {
        // #102: every graded card triggered a full load here — re-listing owned and followed decks,
        // re-syncing each manifest through dueToday(), and re-fetching the user's profile.
        deckRepo.decks["deck1"] = testDeck(id = "deck1", cardCount = 2)
        val cards = listOf(testCard("c1", deckId = "deck1"), testCard("c2", deckId = "deck1"))
        srsRepo.due = cards
        srsRepo.seedDue("deck1", "c1", "c2")
        val vm = viewModel()
        advanceUntilIdle()
        assertEquals(expected = 2, actual = assertIs<HomeUiState.Content>(vm.state.value).dueToday)
        val lists = deckRepo.listOwnedCount
        val profileFetches = identityRepo.fetchedProfiles.size

        srsRepo.review(cards.first(), SrsGrade.Good)
        srsRepo.due = listOf(cards.last())
        advanceUntilIdle()

        val state = assertIs<HomeUiState.Content>(vm.state.value)
        assertEquals(expected = 1, actual = state.dueToday)
        assertEquals(expected = 1, actual = state.decks.single { it.id == "deck1" }.dueCount)
        assertEquals(expected = lists, actual = deckRepo.listOwnedCount, "re-listed the decks")
        assertEquals(
            expected = profileFetches,
            actual = identityRepo.fetchedProfiles.size,
            "re-fetched the profile",
        )
    }

    @Test
    fun aReviewInADeckHomeCannotSeeLeavesTheOtherCountsAlone() = runTest {
        // dueCountsCached() reports only decks whose state is loaded. A deck it says nothing about
        // has to keep its badge, not silently drop to zero.
        deckRepo.decks["deck1"] = testDeck(id = "deck1", cardCount = 1)
        deckRepo.decks["deck2"] = testDeck(id = "deck2", cardCount = 1)
        srsRepo.due = listOf(testCard("c1", deckId = "deck1"), testCard("c2", deckId = "deck2"))
        srsRepo.seedDue("deck1", "c1")
        srsRepo.seedDue("deck2", "c2")
        val vm = viewModel()
        advanceUntilIdle()

        // Only deck1's cards leave the queue; deck2 is untouched by this session.
        srsRepo.review(testCard("c1", deckId = "deck1"), SrsGrade.Good)
        srsRepo.due = listOf(testCard("c2", deckId = "deck2"))
        advanceUntilIdle()

        val state = assertIs<HomeUiState.Content>(vm.state.value)
        assertEquals(expected = 0, actual = state.decks.single { it.id == "deck1" }.dueCount)
        assertEquals(expected = 1, actual = state.decks.single { it.id == "deck2" }.dueCount)
        assertEquals(expected = 1, actual = state.dueToday)
    }

    @Test
    fun aBackgroundReloadDoesNotFlashTheLoadingState() = runTest {
        deckRepo.decks["deck1"] = testDeck(id = "deck1", cardCount = 1)
        val vm = viewModel()
        advanceUntilIdle()
        assertIs<HomeUiState.Content>(vm.state.value)

        val seen = mutableListOf<HomeUiState>()
        val job = launch { vm.state.collect { seen.add(it) } }
        deckRepo.emitChange()
        advanceUntilIdle()
        job.cancel()

        assertTrue(seen.none { it is HomeUiState.Loading }, "background refresh flashed the loader")
    }

    // ── followed decks (#33) ─────────────────────────────────────────────

    @Test
    fun followedDecksGetARowAndADueBadge() = runTest {
        deckRepo.decks["mine"] = testDeck(id = "mine", title = "Spanish")
        deckRepo.followedDecks["theirs"] = testDeck(
            id = "theirs",
            authorPubky = "friendpk",
            title = "Kanji",
        )
        srsRepo.due = listOf(testCard("t1", deckId = "theirs"))
        srsRepo.seedDue("theirs", "t1")
        val vm = viewModel()

        advanceUntilIdle()

        val state = assertIs<HomeUiState.Content>(vm.state.value)
        assertEquals(listOf("mine", "theirs"), state.decks.map { it.id })
        // Home listed owned decks only, so a followed deck's due cards had nowhere to show.
        assertEquals(expected = 1, actual = state.dueToday)
        assertEquals(expected = 1, actual = state.decks.single { it.id == "theirs" }.dueCount)
    }

    @Test
    fun aFollowedDeckAloneIsNotAnEmptyHome() = runTest {
        deckRepo.followedDecks["theirs"] = testDeck(id = "theirs", authorPubky = "friendpk")
        val vm = viewModel()

        advanceUntilIdle()

        assertIs<HomeUiState.Content>(vm.state.value)
    }

    @Test
    fun unreachableFollowedDecksStillLeaveYourOwnOnHome() = runTest {
        deckRepo.decks["mine"] = testDeck(id = "mine")
        deckRepo.listFollowedError = PubkyError("HTTP transport error")
        val vm = viewModel()

        advanceUntilIdle()

        val state = assertIs<HomeUiState.Content>(vm.state.value)
        assertEquals(listOf("mine"), state.decks.map { it.id })
    }

    @Test
    fun openingADeckCarriesItsAuthor() = runTest {
        deckRepo.followedDecks["theirs"] = testDeck(id = "theirs", authorPubky = "friendpk")
        val vm = viewModel()
        val effects = collectEffects(vm)
        advanceUntilIdle()

        vm.onDeckClick("theirs")
        advanceUntilIdle()

        // Deck detail cannot fetch a manifest on another homeserver from an id alone.
        assertEquals(listOf(HomeEffect.NavigateDeck("theirs", "friendpk")), effects)
    }

    @Test
    fun nonPubkySessionMessageDoesNotTriggerReauth() = runTest {
        // Same message shape, but not a PubkyError — must not be treated as session expiry.
        deckRepo.listOwnedError = IllegalStateException("session expired")
        val vm = viewModel()
        val effects = collectEffects(vm)

        advanceUntilIdle()

        assertIs<HomeUiState.Error>(vm.state.value)
        assertEquals(expected = 0, actual = identityRepo.signOutCount)
        assertTrue(effects.isEmpty())
    }

    @Test
    fun deckSummaryCarriesTheCoverImage() = runTest(mainDispatcher) {
        val cover = testCoverImage()
        deckRepo.decks["deck1"] = testDeck(id = "deck1", coverImageRef = cover)

        val vm = viewModel()
        advanceUntilIdle()

        // Today's deck rows drew the title initial only; the ref never reached them.
        val summary = assertIs<HomeUiState.Content>(vm.state.value).decks.single()
        assertEquals(cover, summary.coverImage)
    }

    @Test
    fun `the recap banner shows only in the second half of December`() = runTest {
        deckRepo.decks["deck1"] = testDeck(id = "deck1")
        val outside = viewModel()
        advanceUntilIdle()
        assertNull(outside.state.value.recapYear)

        now = DEC_20_2026
        val inside = viewModel()
        advanceUntilIdle()

        assertEquals(2026, inside.state.value.recapYear)
    }

    @Test
    fun `an account with no decks is not offered a recap it could only find empty`() = runTest {
        now = DEC_20_2026
        val vm = viewModel()

        advanceUntilIdle()

        assertNull(assertIs<HomeUiState.Empty>(vm.state.value).recapYear)
    }

    @Test
    fun `nobody signed out is offered a recap`() = runTest {
        now = DEC_20_2026
        identityRepo.session = null
        deckRepo.decks["deck1"] = testDeck(id = "deck1")
        val vm = viewModel()

        advanceUntilIdle()

        assertNull(vm.state.value.recapYear)
    }

    @Test
    fun `dismissing the banner silences this year and not the next`() = runTest {
        now = DEC_20_2026
        deckRepo.decks["deck1"] = testDeck(id = "deck1")
        val vm = viewModel()
        advanceUntilIdle()

        vm.onRecapDismiss()
        advanceUntilIdle()

        assertNull(vm.state.value.recapYear)
        assertEquals("2026:$TEST_PUBKY", preferences.recapDismissalValue)
        val reopened = viewModel()
        advanceUntilIdle()
        assertNull(reopened.state.value.recapYear)

        now = DEC_20_2026 + 365L * 86_400_000L
        val nextYear = viewModel()
        advanceUntilIdle()
        assertEquals(2027, nextYear.state.value.recapYear)
    }

    /** The banner was read before the load's round trips and written after them (#489 review). */
    @Test
    fun `a dismissal tapped while a reload is in flight is not undone when it lands`() = runTest {
        now = DEC_20_2026
        val deck = testDeck(id = "deck1")
        deckRepo.decks["deck1"] = deck
        // A refresh repaints from the cache first; without one there is no banner left to dismiss.
        deckRepo.cached = CachedDecks(owned = listOf(deck), followed = emptyList())
        val vm = viewModel()
        advanceUntilIdle()
        // The preference write is held, so the reload below can only learn of the dismissal from
        // the ViewModel itself — which is the window the bug lived in.
        preferences.recapDismissalGate = CompletableDeferred()
        val gate = CompletableDeferred<Unit>()
        deckRepo.listOwnedGate = gate

        vm.onRefresh()
        advanceUntilIdle()
        vm.onRecapDismiss()
        gate.complete(Unit)
        advanceUntilIdle()

        assertNull(vm.state.value.recapYear)
    }

    @Test
    fun `a refresh keeps the banner on screen while it loads`() = runTest {
        now = DEC_20_2026
        val deck = testDeck(id = "deck1")
        deckRepo.decks["deck1"] = deck
        deckRepo.cached = CachedDecks(owned = listOf(deck), followed = emptyList())
        val vm = viewModel()
        advanceUntilIdle()
        deckRepo.listOwnedGate = CompletableDeferred()

        vm.onRefresh()
        advanceUntilIdle()

        val painted = assertIs<HomeUiState.Content>(vm.state.value)
        assertFalse(painted.countsKnown)
        assertEquals(2026, painted.recapYear)
    }

    @Test
    fun `one account dismissing does not silence the banner for the next one on this device`() = runTest {
        now = DEC_20_2026
        deckRepo.decks["deck1"] = testDeck(id = "deck1")
        val first = viewModel()
        advanceUntilIdle()
        first.onRecapDismiss()
        advanceUntilIdle()

        identityRepo.session = fakeSession(pubky = "someoneelse")
        val second = viewModel()
        advanceUntilIdle()

        assertEquals(2026, second.state.value.recapYear)
    }

    @Test
    fun `tapping the banner opens that year's recap`() = runTest {
        now = DEC_20_2026
        deckRepo.decks["deck1"] = testDeck(id = "deck1")
        val vm = viewModel()
        val effects = collectEffects(vm)
        advanceUntilIdle()

        vm.onRecapClick()
        advanceUntilIdle()

        assertEquals(listOf<HomeEffect>(HomeEffect.NavigateRecap(2026)), effects)
    }

    @Test
    fun homeAsksForARatingOnlyAfterAGoalWasJustReached() = runTest(mainDispatcher) {
        repeat(StoreRatingGate.SESSIONS_BEFORE_ASKING) { ratingGate.recordFinishedSession() }
        val vm = viewModel()
        val effects = collectEffects(vm)

        vm.onShown()
        advanceUntilIdle()
        assertEquals(0, effects.count { it == HomeEffect.RequestStoreRating }, "asked on a plain launch")

        ratingGate.noteGoalReached()
        vm.onShown()
        advanceUntilIdle()
        assertEquals(1, effects.count { it == HomeEffect.RequestStoreRating })
    }

    @Test
    fun leavingHomeKeepsTheRatingForTheNextVisit() = runTest(mainDispatcher) {
        repeat(StoreRatingGate.SESSIONS_BEFORE_ASKING) { ratingGate.recordFinishedSession() }
        ratingGate.noteGoalReached()
        val vm = viewModel()
        val effects = collectEffects(vm)

        vm.onShown()
        runCurrent()
        vm.onHidden()
        advanceUntilIdle()
        assertEquals(0, effects.count { it == HomeEffect.RequestStoreRating }, "asked over the next screen")

        vm.onShown()
        advanceUntilIdle()
        assertEquals(1, effects.count { it == HomeEffect.RequestStoreRating })
    }

    @Test
    fun startingToStudyCallsTheRatingOffAtTheTap() = runTest(mainDispatcher) {
        repeat(StoreRatingGate.SESSIONS_BEFORE_ASKING) { ratingGate.recordFinishedSession() }
        ratingGate.noteGoalReached()
        val vm = viewModel()
        val effects = collectEffects(vm)

        vm.onShown()
        runCurrent()
        vm.onStartStudyClick()
        advanceUntilIdle()

        assertEquals(0, effects.count { it == HomeEffect.RequestStoreRating })
        assertTrue(ratingGate.isOpenAfterGoal(), "the ask was spent unseen")
    }

    @Test
    fun aSaveThatFailsAfterTheSessionClosedCallsTheRatingOff() = runTest(mainDispatcher) {
        repeat(StoreRatingGate.SESSIONS_BEFORE_ASKING) { ratingGate.recordFinishedSession() }
        ratingGate.noteGoalReached()
        val vm = viewModel()
        val effects = collectEffects(vm)

        vm.onShown()
        runCurrent()
        srsRepo.emitFlushFailure(ErrorReason.Offline)
        advanceUntilIdle()

        assertEquals(0, effects.count { it == HomeEffect.RequestStoreRating })
    }

    private companion object {
        const val DEC_20_2026 = 1_797_724_800_000L
    }
}
