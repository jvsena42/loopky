package com.github.jvsena42.loopky.data.repository.impl

import com.github.jvsena42.loopky.data.homegate.PubkyEnvironment
import com.github.jvsena42.loopky.data.nexus.NexusClient
import com.github.jvsena42.loopky.data.nexus.NexusResourceSorting
import com.github.jvsena42.loopky.data.pubky.toDto
import com.github.jvsena42.loopky.data.report.ReportClient
import com.github.jvsena42.loopky.data.repository.TagRepository
import com.github.jvsena42.loopky.data.repository.TaggedSubject
import com.github.jvsena42.loopky.domain.model.PubkyUri
import com.github.jvsena42.loopky.domain.model.ReservedTags
import com.github.jvsena42.loopky.domain.model.Tag
import com.github.jvsena42.loopky.testing.CountingRevalidator
import com.github.jvsena42.loopky.testing.FakeAppPreferences
import com.github.jvsena42.loopky.testing.FakeHttpFetcher
import com.github.jvsena42.loopky.testing.FakePubkyClient
import com.github.jvsena42.loopky.testing.RecordingTagRepository
import com.github.jvsena42.loopky.testing.TEST_PUBKY
import com.github.jvsena42.loopky.testing.deckRepository
import com.github.jvsena42.loopky.testing.identityRepository
import com.github.jvsena42.loopky.testing.signedInProvider
import com.github.jvsena42.loopky.testing.testDeck
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Edge cases of [DiscoveryRepositoryImpl.recommendedDecks] the main suite does not pin. */
class DiscoveryRepositoryRecommendedEdgeTest {

    private val pubky = FakePubkyClient()
    private val session = signedInProvider()
    private val revalidator = CountingRevalidator()
    private val tagRepo = RecordingTagRepository()

    /** Throws for the labels in [failing], answers from [tagRepo] otherwise. */
    private class FailingTags(private val inner: RecordingTagRepository, val failing: Set<Tag>) :
        TagRepository by inner {
        override suspend fun taggedSubjects(
            tag: Tag,
            limit: Int,
            skip: Int,
            sorting: NexusResourceSorting,
        ): List<TaggedSubject> {
            if (tag in failing) error("nexus down for ${tag.value}")
            return inner.taggedSubjects(tag, limit, skip, sorting)
        }
    }

    private fun repo(tags: TagRepository = tagRepo) = DiscoveryRepositoryImpl(
        pubky = pubky,
        session = session,
        revalidator = revalidator,
        deckRepository = deckRepository(
            pubky,
            session,
            CardRepositoryImpl(pubky, session, revalidator, Dispatchers.Unconfined),
            revalidator,
            RecordingTagRepository(),
        ),
        tagRepository = tags,
        identityRepository = identityRepository(pubky = pubky, sessionProvider = session, tagRepository = tagRepo),
        nexus = NexusClient(http = FakeHttpFetcher(), baseUrl = "https://nexus.test"),
        preferences = FakeAppPreferences(),
        reportClient = ReportClient(FakeHttpFetcher(), "https://pubky.test"),
        environment = PubkyEnvironment.Staging,
    )

    @Test
    fun aBlockedAuthorsDeckIsNotRecommended() = runTest {
        publish("spammer", "spam", followers = 99)
        publish("b", "fine", followers = 1)
        indexed(ReservedTags.DECK, "spammer" to "spam", "b" to "fine")
        val repo = repo()
        repo.blockUser("spammer").getOrThrow()

        assertEquals(listOf("fine"), repo.recommendedDecks(null).map { it.deck.id })
    }

    @Test
    fun theSignedInUsersOwnDeckIsNotRecommended() = runTest {
        publish(TEST_PUBKY, "mine", followers = 50)
        publish("b", "theirs", followers = 1)
        indexed(ReservedTags.DECK, TEST_PUBKY to "mine", "b" to "theirs")

        assertEquals(listOf("theirs"), repo().recommendedDecks(null).map { it.deck.id })
    }

    @Test
    fun anEntryNotTaggedByItsAuthorIsNotRecommended() = runTest {
        publish("victim", "forged", followers = 40)
        publish("b", "honest", followers = 1)
        tagRepo.subjectsByTag = tagRepo.subjectsByTag + (
            ReservedTags.DECK to listOf(
                TaggedSubject(uri = manifestUri("victim", "forged"), taggers = listOf("attacker"), taggersCount = 1),
                TaggedSubject(uri = manifestUri("b", "honest"), taggers = listOf("b"), taggersCount = 1),
            )
            )

        assertEquals(listOf("honest"), repo().recommendedDecks(null).map { it.deck.id })
    }

    @Test
    fun aDeckInBothTheLanguageAndGlobalIndexAppearsOnce() = runTest {
        publish("a", "pt1", followers = 10)
        publish("b", "pt2", followers = 5)
        publish("c", "other", followers = 1)
        indexed(Tag("portuguese"), "a" to "pt1", "b" to "pt2")
        indexed(ReservedTags.DECK, "a" to "pt1", "b" to "pt2", "c" to "other")

        val ids = repo().recommendedDecks("pt-BR", limit = 6).map { it.deck.id }

        assertEquals(listOf("pt1", "pt2", "other"), ids)
    }

    @Test
    fun aDuplicateIndexEntryIsRecommendedOnce() = runTest {
        publish("a", "twice", followers = 3)
        tagRepo.subjectsByTag = tagRepo.subjectsByTag + (
            ReservedTags.DECK to List(3) {
                TaggedSubject(uri = manifestUri("a", "twice"), taggers = listOf("a"), taggersCount = 1)
            }
            )

        assertEquals(listOf("twice"), repo().recommendedDecks(null).map { it.deck.id })
    }

    @Test
    fun pagingReadsAtMostFiveHundredSubjectsPerLabel() = runTest {
        tagRepo.subjectsByTag = mapOf(
            ReservedTags.DECK to List(1_000) {
                TaggedSubject(uri = manifestUri("a", "d$it"), taggers = listOf("a"), taggersCount = 1)
            },
        )

        repo().recommendedDecks(null)

        val skips = tagRepo.taggedWindows.filter { it.first == ReservedTags.DECK }.map { it.third }
        assertEquals(listOf(0, 100, 200, 300, 400), skips)
        assertTrue(tagRepo.taggedSortings.all { it == NexusResourceSorting.Timeline })
    }

    @Test
    fun pagingStopsAtTheFirstEmptyPage() = runTest {
        indexed(ReservedTags.DECK, *(0 until 130).map { "a" to "d$it" }.toTypedArray())

        repo().recommendedDecks(null)

        val skips = tagRepo.taggedWindows.filter { it.first == ReservedTags.DECK }.map { it.third }
        assertEquals(listOf(0, 100, 200), skips)
    }

    /** Followers beyond the 500 newest follow-index entries count as zero. */
    @Test
    fun aDeckFollowedOnlyPastTheFollowIndexCapStillRanksByItsFollowers() = runTest {
        publish("c", "quiet", followers = 2)
        (0 until 499).forEach { publish("a", "noise$it", followers = 1, cardCount = 0) }
        publish("b", "popular", followers = 40)
        // "popular" was followed long ago, so it sits 501st in the newest-first follow index.
        tagRepo.subjectsByTag = tagRepo.subjectsByTag + (
            ReservedTags.FOLLOWED to tagRepo.subjectsByTag[ReservedTags.FOLLOWED].orEmpty()
                .sortedBy { if (it.uri.value.contains("/popular/")) 1 else 0 }
            )
        indexed(ReservedTags.DECK, "c" to "quiet", "b" to "popular")

        assertEquals(listOf("popular", "quiet"), repo().recommendedDecks(null).map { it.deck.id })
    }

    @Test
    fun aFailedFollowerIndexStillRecommendsNewestFirst() = runTest {
        publish("a", "newest", followers = 1)
        publish("b", "middle", followers = 50)
        publish("c", "oldest", followers = 3)
        indexed(ReservedTags.DECK, "a" to "newest", "b" to "middle", "c" to "oldest")

        val ranked = repo(FailingTags(tagRepo, setOf(ReservedTags.FOLLOWED))).recommendedDecks(null)

        assertEquals(listOf("newest", "middle", "oldest"), ranked.map { it.deck.id })
        assertEquals(listOf(0, 0, 0), ranked.map { it.followerCount })
    }

    @Test
    fun aFailedLanguageIndexFallsBackToTheWholeNetwork() = runTest {
        publish("a", "global", followers = 2)
        indexed(Tag("portuguese"), "a" to "global")
        indexed(ReservedTags.DECK, "a" to "global")

        val ranked = repo(FailingTags(tagRepo, setOf(Tag("portuguese")))).recommendedDecks("pt-BR")

        assertEquals(listOf("global"), ranked.map { it.deck.id })
    }

    @Test
    fun everyIndexFailingRecommendsNothingWithoutThrowing() = runTest {
        val all = setOf(ReservedTags.FOLLOWED, ReservedTags.DECK, Tag("portuguese"))

        assertTrue(repo(FailingTags(tagRepo, all)).recommendedDecks("pt-BR").isEmpty())
    }

    @Test
    fun aFailedCutOffRecountCountsAsZero() = runTest {
        publish("a", "cut", followers = null)
        publish("b", "plain", followers = 1)
        tagRepo.subjectsByTag = tagRepo.subjectsByTag + (
            ReservedTags.FOLLOWED to tagRepo.subjectsByTag[ReservedTags.FOLLOWED].orEmpty() +
                TaggedSubject(uri = manifestUri("a", "cut"), taggers = emptyList(), taggersCount = 30, countIsForLabel = false)
            )
        // No per-uri counts: taggerCounts answers an empty map, so the label's count is missing.
        indexed(ReservedTags.DECK, "a" to "cut", "b" to "plain")

        val ranked = repo().recommendedDecks(null)

        assertEquals(listOf("plain" to 1, "cut" to 0), ranked.map { it.deck.id to it.followerCount })
    }

    @Test
    fun underscoreLocaleReadsTheLanguageIndex() = runTest {
        repo().recommendedDecks("pt_BR")
        assertTrue(Tag("portuguese") in tagRepo.taggedRequests.map { it.first })
    }

    @Test
    fun scriptSubtagLocaleReadsTheLanguageIndex() = runTest {
        repo().recommendedDecks("zh-Hant")
        assertTrue(Tag("chinese") in tagRepo.taggedRequests.map { it.first })
    }

    /** `und` is BCP-47 for "undetermined"; it names no language and should not be read as a label. */
    @Test
    fun undeterminedLocaleReadsNoLanguageIndex() = runTest {
        repo().recommendedDecks("und")
        assertEquals(
            setOf(ReservedTags.FOLLOWED, ReservedTags.DECK),
            tagRepo.taggedRequests.map { it.first }.toSet(),
        )
    }

    @Test
    fun blankLocaleReadsNoLanguageIndex() = runTest {
        repo().recommendedDecks("")
        assertEquals(
            setOf(ReservedTags.FOLLOWED, ReservedTags.DECK),
            tagRepo.taggedRequests.map { it.first }.toSet(),
        )
    }

    @Test
    fun equalFollowerCountsKeepTheIndexsNewestFirstOrder() = runTest {
        publish("a", "n1", followers = 2)
        publish("a", "n2", followers = 2)
        publish("a", "n3", followers = 2)
        indexed(ReservedTags.DECK, "a" to "n1", "a" to "n2", "a" to "n3")

        assertEquals(listOf("n1", "n2", "n3"), repo().recommendedDecks(null).map { it.deck.id })
    }

    @Test
    fun theLimitIsHonouredAcrossLanguageAndGlobal() = runTest {
        (0 until 4).forEach { publish("a", "pt$it", followers = 1) }
        (0 until 10).forEach { publish("b", "g$it", followers = 1) }
        indexed(Tag("portuguese"), *(0 until 4).map { "a" to "pt$it" }.toTypedArray())
        indexed(ReservedTags.DECK, *(0 until 10).map { "b" to "g$it" }.toTypedArray())

        val ids = repo().recommendedDecks("pt-BR", limit = 6).map { it.deck.id }

        assertEquals(6, ids.size)
        assertEquals(listOf("pt0", "pt1", "pt2", "pt3"), ids.take(4))
    }

    @Test
    fun unreadableManifestsAreSkippedAndTheNextBatchFills() = runTest {
        // Six most-followed entries whose manifests do not exist, then two real ones.
        val ghosts = (0 until 6).map { "ghost$it" }
        ghosts.forEach { id ->
            tagRepo.subjectsByTag = tagRepo.subjectsByTag + (
                ReservedTags.FOLLOWED to tagRepo.subjectsByTag[ReservedTags.FOLLOWED].orEmpty() +
                    TaggedSubject(uri = manifestUri("g", id), taggers = emptyList(), taggersCount = 90)
                )
        }
        publish("b", "real1", followers = 2)
        publish("b", "real2", followers = 1)
        indexed(ReservedTags.DECK, *(ghosts.map { "g" to it } + listOf("b" to "real1", "b" to "real2")).toTypedArray())

        assertEquals(listOf("real1", "real2"), repo().recommendedDecks(null).map { it.deck.id })
    }

    private fun publish(author: String, deckId: String, followers: Int?, cardCount: Int = 10) {
        val dto = testDeck(id = deckId, authorPubky = author, title = deckId, cardCount = cardCount).toDto()
        pubky.store[manifestUri(author, deckId).value] = loopkyJson.encodeToString(dto)
        if (followers != null) {
            val followed =
                TaggedSubject(uri = manifestUri(author, deckId), taggers = emptyList(), taggersCount = followers)
            tagRepo.subjectsByTag = tagRepo.subjectsByTag +
                (ReservedTags.FOLLOWED to tagRepo.subjectsByTag[ReservedTags.FOLLOWED].orEmpty() + followed)
        }
    }

    private fun indexed(tag: Tag, vararg decks: Pair<String, String>) {
        tagRepo.subjectsByTag = tagRepo.subjectsByTag + (
            tag to decks.map { (author, deckId) ->
                TaggedSubject(uri = manifestUri(author, deckId), taggers = listOf(author), taggersCount = 1)
            }
            )
    }

    private fun manifestUri(author: String, deckId: String) =
        PubkyUri("pubky://$author/pub/loopky/decks/$deckId/manifest.json")
}
