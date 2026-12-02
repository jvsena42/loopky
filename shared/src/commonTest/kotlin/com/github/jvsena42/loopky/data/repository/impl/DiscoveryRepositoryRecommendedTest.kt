package com.github.jvsena42.loopky.data.repository.impl

import com.github.jvsena42.loopky.data.homegate.PubkyEnvironment
import com.github.jvsena42.loopky.data.nexus.NexusClient
import com.github.jvsena42.loopky.data.pubky.toDto
import com.github.jvsena42.loopky.data.report.ReportClient
import com.github.jvsena42.loopky.data.repository.TaggedSubject
import com.github.jvsena42.loopky.domain.model.PubkyUri
import com.github.jvsena42.loopky.domain.model.ReservedTags
import com.github.jvsena42.loopky.domain.model.Tag
import com.github.jvsena42.loopky.testing.CountingRevalidator
import com.github.jvsena42.loopky.testing.FakeAppPreferences
import com.github.jvsena42.loopky.testing.FakeHttpFetcher
import com.github.jvsena42.loopky.testing.FakePubkyClient
import com.github.jvsena42.loopky.testing.RecordingTagRepository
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

/**
 * The empty Study tab's recommendations: the device language's decks, most-followed first, with the
 * rest of the network topping the list up when the language has too few.
 */
class DiscoveryRepositoryRecommendedTest {

    private val pubky = FakePubkyClient()
    private val session = signedInProvider()
    private val revalidator = CountingRevalidator()
    private val tagRepo = RecordingTagRepository()
    private val repo = DiscoveryRepositoryImpl(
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
        tagRepository = tagRepo,
        identityRepository = identityRepository(pubky = pubky, sessionProvider = session, tagRepository = tagRepo),
        nexus = NexusClient(http = FakeHttpFetcher(), baseUrl = "https://nexus.test"),
        preferences = FakeAppPreferences(),
        reportClient = ReportClient(FakeHttpFetcher(), "https://pubky.test"),
        environment = PubkyEnvironment.Staging,
    )

    @Test
    fun languageDecksAreRankedByFollowers() = runTest {
        publish("a", "few", followers = 1)
        publish("b", "many", followers = 7)
        publish("c", "none", followers = null)
        indexed(Tag("portuguese"), "a" to "few", "b" to "many", "c" to "none")

        val ranked = repo.recommendedDecks("pt-BR", limit = 3)

        assertEquals(listOf("many", "few", "none"), ranked.map { it.deck.id })
        assertEquals(listOf(7, 1, 0), ranked.map { it.followerCount })
        // The language index and the follower index, and not the whole network: the language filled the list.
        assertEquals(setOf(Tag("portuguese"), ReservedTags.FOLLOWED), tagRepo.taggedRequests.map { it.first }.toSet())
    }

    @Test
    fun theRestOfTheNetworkTopsUpAShortLanguageList() = runTest {
        publish("a", "local", followers = 1)
        publish("b", "global-popular", followers = 50)
        publish("c", "global-quiet", followers = 2)
        indexed(Tag("portuguese"), "a" to "local")
        indexed(ReservedTags.DECK, "a" to "local", "b" to "global-popular", "c" to "global-quiet")

        val ranked = repo.recommendedDecks("pt-BR", limit = 3)

        // The language's deck stays first even though a global one has more followers.
        assertEquals(listOf("local", "global-popular", "global-quiet"), ranked.map { it.deck.id })
    }

    @Test
    fun noLanguageRanksTheWholeNetwork() = runTest {
        publish("a", "quiet", followers = 1)
        publish("b", "popular", followers = 4)
        indexed(ReservedTags.DECK, "a" to "quiet", "b" to "popular")

        assertEquals(listOf("popular", "quiet"), repo.recommendedDecks(null).map { it.deck.id })
    }

    @Test
    fun anEmptyDeckIsNotRecommended() = runTest {
        publish("a", "empty", followers = 9, cardCount = 0)
        publish("b", "full", followers = 1)
        indexed(ReservedTags.DECK, "a" to "empty", "b" to "full")

        assertEquals(listOf("full"), repo.recommendedDecks(null).map { it.deck.id })
    }

    /** On production the most-followed Portuguese deck sat 55th of 57 in the newest-first index. */
    @Test
    fun theMostFollowedDeckLeadsWhereverItSitsInTheIndex() = runTest {
        val newest = (1..150).map { "new$it" }
        newest.forEach { publish("a", it, followers = null) }
        publish("b", "oldest-popular", followers = 13)
        indexed(Tag("portuguese"), *(newest.map { "a" to it } + ("b" to "oldest-popular")).toTypedArray())

        val ranked = repo.recommendedDecks("pt-BR", limit = 6)

        assertEquals("oldest-popular", ranked.first().deck.id)
        assertEquals(13, ranked.first().followerCount)
        assertEquals(6, ranked.size)
    }

    /** The indexer keeps five labels per subject; a deck with more lost its follower count to the total. */
    @Test
    fun aCutOffFollowerLabelIsReadExactlyRatherThanFromTheTotal() = runTest {
        publish("a", "many-tags", followers = null)
        publish("b", "followed", followers = 3)
        val manyTags = manifestUri("a", "many-tags")
        tagRepo.subjectsByTag = tagRepo.subjectsByTag + (
            ReservedTags.FOLLOWED to tagRepo.subjectsByTag[ReservedTags.FOLLOWED].orEmpty() +
                TaggedSubject(uri = manyTags, taggers = emptyList(), taggersCount = 9, countIsForLabel = false)
            )
        tagRepo.counts = mapOf(manyTags to mapOf(ReservedTags.FOLLOWED to 1))
        indexed(ReservedTags.DECK, "a" to "many-tags", "b" to "followed")

        val ranked = repo.recommendedDecks(null)

        assertEquals(listOf("followed" to 3, "many-tags" to 1), ranked.map { it.deck.id to it.followerCount })
    }

    @Test
    fun anUnreachableIndexerRecommendsNothingRatherThanThrowing() = runTest {
        // No subjects at all: the fake answers empty, which is the shape a failed read degrades to.
        assertTrue(repo.recommendedDecks("de").isEmpty())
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
