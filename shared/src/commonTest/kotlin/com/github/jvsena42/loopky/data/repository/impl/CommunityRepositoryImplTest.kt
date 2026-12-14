package com.github.jvsena42.loopky.data.repository.impl

import com.github.jvsena42.loopky.data.nexus.NexusClient
import com.github.jvsena42.loopky.data.pubky.CommunityFeedRecord
import com.github.jvsena42.loopky.data.pubky.FeedDto
import com.github.jvsena42.loopky.data.pubky.PostDto
import com.github.jvsena42.loopky.data.pubky.SocialEpochs
import com.github.jvsena42.loopky.data.pubky.SocialLayout
import com.github.jvsena42.loopky.data.repository.CommunityChange
import com.github.jvsena42.loopky.domain.model.CommunityFilter
import com.github.jvsena42.loopky.domain.model.CommunityPostKind
import com.github.jvsena42.loopky.domain.model.HiddenAccountException
import com.github.jvsena42.loopky.domain.model.PubkyUri
import com.github.jvsena42.loopky.domain.model.ReservedTags
import com.github.jvsena42.loopky.domain.model.Tag
import com.github.jvsena42.loopky.testing.CountingRevalidator
import com.github.jvsena42.loopky.testing.FakeDiscoveryRepository
import com.github.jvsena42.loopky.testing.FakeHttpFetcher
import com.github.jvsena42.loopky.testing.FakeIdentityRepository
import com.github.jvsena42.loopky.testing.FakePubkyClient
import com.github.jvsena42.loopky.testing.RecordingTagRepository
import com.github.jvsena42.loopky.testing.SIGN_IN_LINK
import com.github.jvsena42.loopky.testing.TEST_PUBKY
import com.github.jvsena42.loopky.testing.communityPost
import com.github.jvsena42.loopky.testing.signedInProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CommunityRepositoryImplTest {

    private val pubky = FakePubkyClient()
    private val session = signedInProvider()
    private val http = FakeHttpFetcher()
    private val nexus = NexusClient(http = http, baseUrl = NEXUS)
    private val tagRepo = RecordingTagRepository()
    private val epochs = SocialEpochs(pubky)
    private val repo = CommunityRepositoryImpl(
        pubky = pubky,
        session = session,
        revalidator = CountingRevalidator(),
        nexus = nexus,
        tagRepository = tagRepo,
        identityRepository = FakeIdentityRepository(),
        discoveryRepository = FakeDiscoveryRepository(),
        blockedAccounts = BlockedAccounts(pubky, session, epochs),
        friendReports = FriendReports(nexus, session),
        moderatorFlags = ModeratorFlags(nexus, botPubky = "bot"),
        epochs = epochs,
        nowMillis = { 1_700_000_000_000L },
    )

    private fun allStream(start: Long? = null) = buildString {
        append("$NEXUS/v0/stream/posts?source=all&tags=loopky-community&viewer_id=$TEST_PUBKY")
        start?.let { append("&start=$it") }
        append("&limit=30")
    }

    @Test
    fun `only posts their author labelled enter the feed`() = runTest {
        http.respond(
            allStream(),
            posts(
                post("a1", author = "alice", taggers = listOf("alice")),
                post("b1", author = "bob", taggers = listOf("mallory")),
            ),
        )
        http.respond(allStream(start = 899), "[]")

        val page = repo.feed(CommunityFilter.All).getOrThrow()

        assertEquals(listOf("a1"), page.posts.map { it.id })
        assertTrue(page.posts.single().inCommunity)
    }

    @Test
    fun `a crowded label is asked about rather than read from the first taggers`() = runTest {
        http.respond(
            allStream(),
            posts(post("a1", author = "alice", taggers = listOf("x", "y"), taggersCount = 40)),
        )
        http.respond(allStream(start = 899), "[]")
        http.respond(
            "$NEXUS/v0/post/alice/a1/taggers/loopky-community?limit=1&viewer_id=alice",
            """{"users":[],"relationship":true}""",
        )

        assertEquals(listOf("a1"), repo.feed(CommunityFilter.All).getOrThrow().posts.map { it.id })
    }

    @Test
    fun `a blocked author's posts are left out`() = runTest {
        pubky.store["pubky://$TEST_PUBKY/pub/pubky.app/mutes/bob"] = """{"created_at":1}"""
        http.respond(
            allStream(),
            posts(post("a1", author = "alice", taggers = listOf("alice")), post("b1", author = "bob", taggers = listOf("bob"))),
        )
        http.respond(allStream(start = 899), "[]")

        assertEquals(listOf("a1"), repo.feed(CommunityFilter.All).getOrThrow().posts.map { it.id })
    }

    @Test
    fun `a topic keeps only posts carrying it and the feed ends on an empty read`() = runTest {
        http.respond(
            allStream(),
            posts(
                post("a1", author = "alice", taggers = listOf("alice"), extra = listOf("japanese")),
                post("a2", author = "alice", taggers = listOf("alice"), indexedAt = 800),
            ),
        )
        http.respond(allStream(start = 799), "[]")

        val page = repo.feed(CommunityFilter.All, topic = Tag("Japanese")).getOrThrow()

        assertEquals(listOf("a1"), page.posts.map { it.id })
        assertNull(page.nextCursor)
        assertEquals(listOf(Tag("japanese")), page.posts.single().tags.map { it.tag })
    }

    @Test
    fun `the friends filter reads everyone the reader follows`() = runTest {
        val url = "$NEXUS/v0/stream/posts?source=following&observer_id=$TEST_PUBKY&tags=loopky-community" +
            "&viewer_id=$TEST_PUBKY&limit=30"
        http.respond(url, "[]")

        assertTrue(repo.feed(CommunityFilter.Friends).getOrThrow().posts.isEmpty())
        assertEquals(url, http.requestedUrls.first { "stream/posts" in it })
    }

    @Test
    fun `a request labelled by its author reads as a request`() = runTest {
        http.respond(
            allStream(),
            posts(post("a1", author = "alice", taggers = listOf("alice"), extra = listOf("loopky", "deck-request"))),
        )
        http.respond(allStream(start = 899), "[]")

        val post = repo.feed(CommunityFilter.All).getOrThrow().posts.single()

        assertEquals(CommunityPostKind.DeckRequest, post.kind)
        assertTrue(post.isAnswerableRequest)
        assertTrue(post.tags.isEmpty(), "request labels are the badge, not chips")
    }

    @Test
    fun `publishing labels the post for the community and its topics`() = runTest {
        val changes = mutableListOf<CommunityChange>()
        backgroundScope.launch { repo.changes.collect { changes += it } }
        runCurrent()

        val post = repo.publish("  What helps you remember kanji?  ", listOf(Tag("Japanese"), Tag("loopky-deck"))).getOrThrow()

        val (path, body) = pubky.puts.last()
        assertEquals(post.uri.value, path)
        assertEquals("What helps you remember kanji?", loopkyJson.decodeFromString<PostDto>(body).content)
        assertEquals(listOf(post.uri to ReservedTags.COMMUNITY), tagRepo.putReservedTags)
        assertEquals(listOf(post.uri to Tag("japanese")), tagRepo.putTags)
        runCurrent()
        assertEquals(listOf<CommunityChange>(CommunityChange.Published(post)), changes)
    }

    @Test
    fun `a post whose community label fails is deleted again`() = runTest {
        tagRepo.failWith = IllegalStateException("tags are down")

        assertTrue(repo.publish("Hello", emptyList()).isFailure)
        assertEquals(listOf(pubky.puts.last().first), pubky.deletes)
    }

    @Test
    fun `a reply is written under its parent and never labelled`() = runTest {
        val parent = PubkyUri("pubky://alice/pub/pubky.app/posts/0034A")

        repo.reply(parent, "Spaced repetition").getOrThrow()

        assertEquals(parent.value, loopkyJson.decodeFromString<PostDto>(pubky.puts.last().second).parent)
        assertTrue(tagRepo.putReservedTags.isEmpty())
        assertTrue(tagRepo.putTags.isEmpty())
    }

    @Test
    fun `text carrying a sign-in link is refused before anything is written`() = runTest {
        assertTrue(repo.publish("look $SIGN_IN_LINK", emptyList()).isFailure)
        assertTrue(pubky.puts.isEmpty())
    }

    @Test
    fun `someone else's post cannot be edited or deleted`() = runTest {
        http.respond(allStream(), posts(post("a1", author = "alice", taggers = listOf("alice"))))
        http.respond(allStream(start = 899), "[]")
        val theirs = repo.feed(CommunityFilter.All).getOrThrow().posts.single()

        assertTrue(repo.edit(theirs, "mine now").isFailure)
        assertTrue(repo.delete(theirs).isFailure)
        assertTrue(pubky.puts.isEmpty())
        assertTrue(pubky.deletes.isEmpty())
    }

    @Test
    fun `the feed record is written once at the spec's id`() = runTest {
        repo.ensureFeedRecord().getOrThrow()
        repo.ensureFeedRecord().getOrThrow()

        val id = CommunityFeedRecord.id(SocialLayout.Legacy) { u, l -> pubky.createTagId(u, l).getOrThrow() }
        val writes = pubky.puts.filter { "/feeds/" in it.first }
        assertEquals(listOf(CommunityFeedRecord.path(SocialLayout.Legacy, TEST_PUBKY, id)), writes.map { it.first })
        val feed = loopkyJson.decodeFromString<FeedDto>(writes.single().second)
        assertEquals(listOf("loopky-community"), feed.feed.tags)
        assertEquals(1_700_000_000_000_000L, feed.created_at)
    }

    @Test
    fun `an existing feed record is left alone`() = runTest {
        val id = CommunityFeedRecord.id(SocialLayout.Legacy) { u, l -> pubky.createTagId(u, l).getOrThrow() }
        pubky.store[CommunityFeedRecord.path(SocialLayout.Legacy, TEST_PUBKY, id)] = "{}"

        repo.ensureFeedRecord().getOrThrow()

        assertTrue(pubky.puts.isEmpty())
    }

    @Test
    fun `a Loopky profile is one its owner labelled`() = runTest {
        http.respond("$NEXUS/v0/user/alice/taggers/loopky-user?limit=1&viewer_id=alice", """{"users":[],"relationship":true}""")
        http.respond("$NEXUS/v0/user/bob/taggers/loopky-user?limit=1&viewer_id=bob", """{"users":[],"relationship":false}""")

        assertTrue(repo.isLoopkyUser("alice").getOrThrow())
        assertFalse(repo.isLoopkyUser("bob").getOrThrow())
        assertTrue(repo.isLoopkyUser("carol").isFailure, "an unreachable indexer is not a no")
    }

    @Test
    fun `a thread nests replies three levels and marks what lies below`() = runTest {
        http.respond(
            "$NEXUS/v0/post/alice/r?limit_tags=20&limit_taggers=20&viewer_id=$TEST_PUBKY",
            post("r", "alice", listOf("alice"), replies = 1),
        )
        val levels = listOf("r" to "l1", "l1" to "l2", "l2" to "l3")
        for ((parent, child) in levels) {
            http.respond(
                "$NEXUS/v0/stream/posts?source=post_replies&author_id=alice&post_id=$parent&viewer_id=$TEST_PUBKY" +
                    "&order=ascending&limit=50",
                posts(post(child, "alice", emptyList(), replies = 1)),
            )
        }

        val root = repo.thread(PubkyUri("pubky://alice/pub/pubky.app/posts/r")).getOrThrow()

        val l3 = root.replies.single().replies.single().replies.single()
        assertEquals(3, l3.depth)
        assertTrue(l3.hasMoreBelow)
        assertTrue(l3.replies.isEmpty())
    }

    @Test
    fun `a community label cut from the stream's top five is asked about`() = runTest {
        val topics = listOf("spanish", "vocabulary", "travel", "rust", "python")
        http.respond(
            allStream(),
            posts(post("a1", author = "alice", taggers = emptyList(), taggersCount = 0, extra = topics, uniqueTags = 6)),
        )
        http.respond(allStream(start = 899), "[]")
        http.respond(
            "$NEXUS/v0/post/alice/a1/taggers/loopky-community?limit=1&viewer_id=alice",
            """{"users":[],"relationship":true}""",
        )

        val post = repo.feed(CommunityFilter.All).getOrThrow().posts.single()

        assertTrue(post.inCommunity)
        assertEquals(CommunityPostKind.Discussion, post.kind)
    }

    @Test
    fun `a request whose labels were outranked still reads as a request`() = runTest {
        val noise = listOf("zeta", "yak", "xylophone", "wolf")
        http.respond(
            allStream(),
            posts(post("a1", author = "alice", taggers = listOf("alice"), extra = noise, uniqueTags = 7)),
        )
        http.respond(allStream(start = 899), "[]")
        for (label in listOf("loopky", "deck-request")) {
            http.respond(
                "$NEXUS/v0/post/alice/a1/taggers/$label?limit=1&viewer_id=alice",
                """{"users":[],"relationship":true}""",
            )
        }

        assertEquals(CommunityPostKind.DeckRequest, repo.feed(CommunityFilter.All).getOrThrow().posts.single().kind)
    }

    @Test
    fun `a labelled reply stays out of the feed`() = runTest {
        http.respond(
            allStream(),
            posts(
                post("a1", author = "alice", taggers = listOf("alice")),
                post("a2", author = "alice", taggers = listOf("alice"), repliedTo = "pubky://bob/pub/pubky.app/posts/b"),
            ),
        )
        http.respond(allStream(start = 799), "[]")

        assertEquals(listOf("a1"), repo.feed(CommunityFilter.All).getOrThrow().posts.map { it.id })
    }

    @Test
    fun `a deleted post kept for its replies stays out of the feed`() = runTest {
        http.respond(
            allStream(),
            posts(
                post("a1", author = "alice", taggers = listOf("alice")),
                post("a2", author = "alice", taggers = listOf("alice"), replies = 1, deleted = true),
            ),
        )
        http.respond(allStream(start = 799), "[]")

        assertEquals(listOf("a1"), repo.feed(CommunityFilter.All).getOrThrow().posts.map { it.id })
    }

    @Test
    fun `a blocked author's thread is refused`() = runTest {
        pubky.store["pubky://$TEST_PUBKY/pub/pubky.app/mutes/bob"] = """{"created_at":1}"""
        http.respond(
            "$NEXUS/v0/post/bob/r?limit_tags=20&limit_taggers=20&viewer_id=$TEST_PUBKY",
            post("r", "bob", listOf("bob")),
        )

        val result = repo.thread(PubkyUri("pubky://bob/pub/pubky.app/posts/r"))

        assertTrue(result.exceptionOrNull() is HiddenAccountException)
    }

    @Test
    fun `an announcement is not edited`() = runTest {
        val announcement = communityPost(id = "a", author = TEST_PUBKY, kind = CommunityPostKind.DeckAnnouncement)

        assertTrue(repo.edit(announcement, "new text").isFailure)
        assertTrue(pubky.puts.isEmpty())
    }

    @Test
    fun `a deck's announcements are the user's own posts that link to it`() = runTest {
        fun announcing(id: String, deckId: String, author: String = TEST_PUBKY) = post(
            id,
            author = author,
            taggers = listOf(author),
            extra = listOf("loopky-deck"),
            content = "I published it\\n\\npubky://$author/pub/loopky/decks/$deckId/manifest.json",
        )
        http.respond(
            "$NEXUS/v0/stream/posts?source=author&author_id=$TEST_PUBKY&tags=loopky-deck&viewer_id=$TEST_PUBKY&limit=50",
            posts(announcing("a1", "deck1"), announcing("a2", "deck12"), announcing("a3", "deck1")),
        )

        assertEquals(listOf("a1", "a3"), repo.announcementsOf("deck1").getOrThrow().map { it.id })
    }

    private companion object {
        const val NEXUS = "https://nexus.test"

        fun posts(vararg json: String) = json.joinToString(",", "[", "]")

        @Suppress("LongParameterList")
        fun post(
            id: String,
            author: String,
            taggers: List<String>,
            taggersCount: Int = taggers.size,
            extra: List<String> = emptyList(),
            indexedAt: Long = 1_000L - (id.last().digitToIntOrNull() ?: 0) * 100L,
            replies: Int = 0,
            uniqueTags: Int = 1,
            repliedTo: String? = null,
            deleted: Boolean = false,
            content: String = "text $id",
        ): String {
            val community = if (taggers.isEmpty() && taggersCount == 0) {
                emptyList()
            } else {
                listOf(tag("loopky-community", taggers, taggersCount))
            }
            val tags = (community + extra.map { tag(it, listOf(author), 1) }).joinToString(",", "[", "]")
            return """{"details":{"content":"$content","id":"$id","indexed_at":$indexedAt,"author":"$author",""" +
                """"kind":"short","uri":"pubky://$author/pub/pubky.app/posts/$id","deleted":$deleted},""" +
                """"counts":{"tags":1,"unique_tags":$uniqueTags,"replies":$replies,"reposts":0},"tags":$tags,""" +
                """"relationships":{"replied":${repliedTo?.let { "\"$it\"" } ?: "null"}}}"""
        }

        fun tag(label: String, taggers: List<String>, count: Int) =
            """{"label":"$label","taggers":${taggers.joinToString(",", "[", "]") { "\"$it\"" }},""" +
                """"taggers_count":$count,"relationship":false}"""
    }
}
