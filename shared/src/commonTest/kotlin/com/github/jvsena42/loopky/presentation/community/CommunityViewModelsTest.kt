package com.github.jvsena42.loopky.presentation.community

import com.github.jvsena42.loopky.data.homegate.PubkyEnvironment
import com.github.jvsena42.loopky.data.pubky.PubkyError
import com.github.jvsena42.loopky.data.storage.TopicScreen
import com.github.jvsena42.loopky.domain.model.CommunityFilter
import com.github.jvsena42.loopky.domain.model.CommunityPage
import com.github.jvsena42.loopky.domain.model.CommunityPostKind
import com.github.jvsena42.loopky.domain.model.HiddenAccountException
import com.github.jvsena42.loopky.domain.model.PostTag
import com.github.jvsena42.loopky.domain.model.PubkyUri
import com.github.jvsena42.loopky.domain.model.Tag
import com.github.jvsena42.loopky.domain.model.ThreadNode
import com.github.jvsena42.loopky.testing.COMMUNITY_AUTHOR
import com.github.jvsena42.loopky.testing.FakeAppPreferences
import com.github.jvsena42.loopky.testing.FakeCommunityRepository
import com.github.jvsena42.loopky.testing.FakeDeckRepository
import com.github.jvsena42.loopky.testing.RecordingTagRepository
import com.github.jvsena42.loopky.testing.communityPost
import com.github.jvsena42.loopky.testing.testDeck
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CommunityViewModelsTest {
    private val community = FakeCommunityRepository()
    private val tags = RecordingTagRepository()
    private val decks = FakeDeckRepository()
    private val preferences = FakeAppPreferences()
    private val main = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun feed() = CommunityFeedViewModel(community, tags, decks, PubkyEnvironment.Staging, preferences)

    private fun page(vararg ids: String, next: Long? = null) =
        Result.success(CommunityPage(ids.map { communityPost(it) }, next))

    // ── feed ────────────────────────────────────────────────────────────

    @Test
    fun `the feed loads once and writes the feed record`() = runTest(main) {
        community.pages[Triple(CommunityFilter.All, null, null)] = page("a", "b")
        val vm = feed()

        vm.onStart()
        vm.onStart()
        advanceUntilIdle()

        assertEquals(listOf("a", "b"), vm.state.value.posts.map { it.id })
        assertEquals(1, community.feedReads.size)
        assertEquals(1, community.feedRecordCalls)
    }

    @Test
    fun `the next page appends and an empty cursor stops paging`() = runTest(main) {
        community.pages[Triple(CommunityFilter.All, null, null)] = page("a", next = 10)
        community.pages[Triple(CommunityFilter.All, null, 10L)] = page("b")
        val vm = feed()
        vm.onStart()
        advanceUntilIdle()

        vm.onLoadMore()
        advanceUntilIdle()
        vm.onLoadMore()
        advanceUntilIdle()

        assertEquals(listOf("a", "b"), vm.state.value.posts.map { it.id })
        assertEquals(2, community.feedReads.size)
    }

    @Test
    fun `topics picked earlier lead the chips on the next visit`() = runTest(main) {
        tags.deckTags = listOf(Tag("math"), Tag("japanese"), Tag("kanji"))
        val vm = feed()
        vm.onStart()
        advanceUntilIdle()
        vm.onTopicSelected(Tag("kanji"))
        advanceUntilIdle()
        vm.onTopicSelected(Tag("japanese"))
        advanceUntilIdle()
        vm.onTopicSelected(Tag("japanese"))
        advanceUntilIdle()

        assertEquals(listOf(Tag("japanese"), Tag("kanji")), preferences.recentTopicsValue(TopicScreen.Community))
        val next = feed()
        next.onStart()
        advanceUntilIdle()
        assertEquals(listOf(Tag("japanese"), Tag("kanji"), Tag("math")), next.state.value.topics)
    }

    @Test
    fun `switching filter or topic reads that feed from the top`() = runTest(main) {
        val vm = feed()
        vm.onStart()
        advanceUntilIdle()

        vm.onFilterSelected(CommunityFilter.Me)
        advanceUntilIdle()
        vm.onTopicSelected(Tag("japanese"))
        advanceUntilIdle()
        vm.onTopicSelected(Tag("japanese"))
        advanceUntilIdle()

        assertEquals(
            listOf(
                Triple<CommunityFilter, Tag?, Long?>(CommunityFilter.All, null, null),
                Triple(CommunityFilter.Me, null, null),
                Triple(CommunityFilter.Me, Tag("japanese"), null),
                Triple(CommunityFilter.Me, null, null),
            ),
            community.feedReads,
        )
    }

    @Test
    fun `a failed first load is an error and a retry clears it`() = runTest(main) {
        community.pages[Triple(CommunityFilter.All, null, null)] = Result.failure(IllegalStateException("down"))
        val vm = feed()
        vm.onStart()
        advanceUntilIdle()
        assertNotNull(vm.state.value.error)

        community.pages[Triple(CommunityFilter.All, null, null)] = page("a")
        vm.onRetry()
        advanceUntilIdle()

        assertNull(vm.state.value.error)
        assertEquals(listOf("a"), vm.state.value.posts.map { it.id })
    }

    @Test
    fun `a new post shows at the top before the indexer has it`() = runTest(main) {
        community.pages[Triple(CommunityFilter.All, null, null)] = page("a")
        val vm = feed()
        vm.onStart()
        advanceUntilIdle()

        community.publish("hello", emptyList())
        advanceUntilIdle()

        assertEquals(listOf("new1", "a"), vm.state.value.posts.map { it.id })
    }

    @Test
    fun `a tag shows at once and is taken back when the write fails`() = runTest(main) {
        community.pages[Triple(CommunityFilter.All, null, null)] = page("a")
        val vm = feed()
        vm.onStart()
        advanceUntilIdle()
        val post = vm.state.value.posts.single()

        community.writeFailure = IllegalStateException("down")
        vm.onAddTag(post, "Kanji Tips")
        assertEquals(listOf(PostTag(Tag("kanji-tips"), 1, true)), vm.state.value.posts.single().tags)
        advanceUntilIdle()

        assertTrue(vm.state.value.posts.single().tags.isEmpty())
    }

    @Test
    fun `a reserved label is never written`() = runTest(main) {
        community.pages[Triple(CommunityFilter.All, null, null)] = page("a")
        val vm = feed()
        vm.onStart()
        advanceUntilIdle()

        vm.onAddTag(vm.state.value.posts.single(), "loopky-community")
        advanceUntilIdle()

        assertTrue(community.tagWrites.isEmpty())
    }

    @Test
    fun `an author with a Loopky profile opens it and anyone else is offered pubky app`() = runTest(main) {
        community.loopkyUsers["alice"] = Result.success(true)
        community.loopkyUsers["bob"] = Result.success(false)
        community.loopkyUsers["carol"] = Result.failure(IllegalStateException("down"))
        val vm = feed()
        val effects = mutableListOf<CommunityEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.collect { effects += it } }

        vm.onAuthorClick("alice")
        vm.onAuthorClick("bob")
        vm.onAuthorClick("carol")
        advanceUntilIdle()

        assertEquals(CommunityEffect.OpenProfile("alice"), effects[0])
        val offer = assertIs<CommunityEffect.OfferPubkyAppProfile>(effects[1])
        assertEquals(PubkyEnvironment.Staging.profileUrl("bob"), offer.url)
        assertIs<CommunityEffect.ActionFailed>(effects[2])
    }

    @Test
    fun `make this deck is offered only on a request in the community`() = runTest(main) {
        val vm = feed()
        val effects = mutableListOf<CommunityEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.collect { effects += it } }
        val request = communityPost("r", kind = CommunityPostKind.DeckRequest)
        val outside = communityPost("o", kind = CommunityPostKind.DeckRequest, inCommunity = false)

        vm.onMakeDeck(request)
        vm.onMakeDeck(outside)
        vm.onMakeDeck(communityPost("d"))
        advanceUntilIdle()

        assertEquals(listOf<CommunityEffect>(CommunityEffect.MakeDeck(request.uri)), effects)
    }

    // ── thread ──────────────────────────────────────────────────────────

    private val rootUri = communityPost("root").uri

    private fun thread(root: ThreadNode = ThreadNode(communityPost("root"), 0, emptyList(), false)): CommunityThreadViewModel {
        community.threads[rootUri] = Result.success(root)
        return CommunityThreadViewModel(rootUri, community, decks, PubkyEnvironment.Staging)
    }

    @Test
    fun `a reply appears under its parent at once`() = runTest(main) {
        val vm = thread()
        advanceUntilIdle()

        community.reply(rootUri, "first")
        advanceUntilIdle()

        val rows = assertIs<CommunityThreadUiState.Content>(vm.state.value).rows
        assertEquals(listOf(0, 1), rows.map { it.depth })
        assertEquals(1, rows.first().post.replyCount)
    }

    @Test
    fun `a reply past the last level links on instead of nesting`() {
        val l3 = ThreadNode(communityPost("l3", parent = rootUri), 3, emptyList(), false)

        val after = l3.withReply(l3.post.uri, communityPost("l4", parent = l3.post.uri))

        assertTrue(after.hasMoreBelow)
        assertTrue(after.replies.isEmpty())
    }

    @Test
    fun `a deleted reply with replies of its own stays as a placeholder`() {
        val leaf = ThreadNode(communityPost("leaf"), 2, emptyList(), false)
        val mid = ThreadNode(communityPost("mid"), 1, listOf(leaf), false)
        val root = ThreadNode(communityPost("root"), 0, listOf(mid), false)

        val withoutMid = root.without(mid.post.uri)
        val withoutLeaf = root.without(leaf.post.uri)

        assertTrue(withoutMid.replies.single().post.isDeleted)
        assertTrue(withoutLeaf.replies.single().replies.isEmpty())
    }

    @Test
    fun `answering a request with a deck previews before it posts`() = runTest(main) {
        decks.decks["d1"] = testDeck("d1", title = "Hiragana")
        val vm = thread(ThreadNode(communityPost("root", kind = CommunityPostKind.DeckRequest), 0, emptyList(), false))
        advanceUntilIdle()

        vm.onAnswerWithDeck()
        advanceUntilIdle()
        val picker = assertNotNull(assertIs<CommunityThreadUiState.Content>(vm.state.value).deckPicker)
        vm.onDeckPicked(picker.decks.single())

        val preview = assertNotNull(assertIs<CommunityThreadUiState.Content>(vm.state.value).deckAnswer)
        assertTrue(community.replies.isEmpty())

        vm.onDeckAnswerConfirm("Here is one:")
        vm.onDeckAnswerConfirm("Here is one:")
        advanceUntilIdle()

        assertEquals(listOf(rootUri to "Here is one:\n\n${preview.deckUrl}"), community.replies)
        assertNull(assertIs<CommunityThreadUiState.Content>(vm.state.value).deckAnswer)
    }

    @Test
    fun `a request outside the community is not answered`() = runTest(main) {
        val vm = thread(
            ThreadNode(communityPost("root", kind = CommunityPostKind.DeckRequest, inCommunity = false), 0, emptyList(), false),
        )
        advanceUntilIdle()

        vm.onAnswerWithDeck()
        advanceUntilIdle()

        assertNull(assertIs<CommunityThreadUiState.Content>(vm.state.value).deckPicker)
    }

    // ── composer ────────────────────────────────────────────────────────

    @Test
    fun `a new post carries its topics and an edit keeps its own`() = runTest(main) {
        tags.deckTags = listOf(Tag("japanese"), Tag("math"))
        val vm = CommunityComposerViewModel(community, tags)

        vm.start(ComposerMode.NewPost)
        advanceUntilIdle()
        vm.onTextChange("How do you study?")
        vm.onToggleTopic(Tag("math"))
        vm.onTopicInputChange("Study Tips")
        vm.onAddTopicInput()
        vm.onSubmit()
        advanceUntilIdle()

        assertEquals(listOf("How do you study?" to listOf(Tag("math"), Tag("study-tips"))), community.published)
        assertTrue(vm.state.value.isSent)
        assertEquals(listOf(Tag("japanese")), vm.state.value.suggestedTopics)
    }

    @Test
    fun `several tags typed with commas are added at once`() {
        val vm = CommunityComposerViewModel(community, tags)
        vm.start(ComposerMode.NewPost)

        vm.onTopicInputChange("#Kanji, study tips，jlpt")
        vm.onAddTopicInput()

        assertEquals(listOf(Tag("kanji"), Tag("study-tips"), Tag("jlpt")), vm.state.value.topics)
        assertEquals("", vm.state.value.topicInput)
    }

    @Test
    fun `typing a comma adds the tags before it and keeps the rest in the field`() {
        val vm = CommunityComposerViewModel(community, tags)
        vm.start(ComposerMode.NewPost)

        vm.onTopicInputChange("kanji, jap")

        assertEquals(listOf(Tag("kanji")), vm.state.value.topics)
        assertEquals("jap", vm.state.value.topicInput)
    }

    @Test
    fun `a refused tag stays in the field while the others are added`() {
        val vm = CommunityComposerViewModel(community, tags)
        vm.start(ComposerMode.NewPost)

        vm.onTopicInputChange("kanji, loopky-community, a, b, c, d")
        vm.onAddTopicInput()

        assertEquals(listOf(Tag("kanji"), Tag("a"), Tag("b"), Tag("c"), Tag("d")), vm.state.value.topics)
        assertEquals("loopky-community", vm.state.value.topicInput)
        assertEquals(TopicInputError.Reserved, vm.state.value.topicError)
    }

    @Test
    fun `a tag over twenty characters is flagged while typing and kept`() {
        val vm = CommunityComposerViewModel(community, tags)
        vm.start(ComposerMode.NewPost)

        vm.onTopicInputChange("a".repeat(21))
        assertEquals(TopicInputError.TooLong, vm.state.value.topicError)
        vm.onAddTopicInput()

        assertEquals(emptyList(), vm.state.value.topics)
        assertEquals("a".repeat(21), vm.state.value.topicInput)
        vm.onTopicInputChange("kanji")
        assertNull(vm.state.value.topicError)
    }

    @Test
    fun `a sixth tag is refused as too many`() {
        val vm = CommunityComposerViewModel(community, tags)
        vm.start(ComposerMode.NewPost)

        vm.onTopicInputChange("a, b, c, d, e, f")
        vm.onAddTopicInput()

        assertEquals("f", vm.state.value.topicInput)
        assertEquals(TopicInputError.TooMany, vm.state.value.topicError)
    }

    @Test
    fun `an unchanged edit cannot be submitted`() {
        val vm = CommunityComposerViewModel(community, tags)
        val post = communityPost("a", content = "same")

        vm.start(ComposerMode.Edit(post))

        assertFalse(vm.state.value.canSubmit)
        assertFalse(vm.state.value.showsTopics)
        vm.onTextChange("changed")
        assertTrue(vm.state.value.canSubmit)
    }

    @Test
    fun `a sixth topic is refused`() {
        val vm = CommunityComposerViewModel(community, tags)
        vm.start(ComposerMode.NewPost)

        (1..6).forEach { vm.onToggleTopic(Tag("t$it")) }

        assertEquals(5, vm.state.value.topics.size)
        assertFalse(vm.state.value.canAddTopic)
    }

    @Test
    fun `a reply goes to its parent`() = runTest(main) {
        val vm = CommunityComposerViewModel(community, tags)
        val parent = PubkyUri("pubky://alice/pub/pubky.app/posts/p")

        vm.start(ComposerMode.Reply(parent))
        vm.onTextChange("Agreed")
        vm.onSubmit()
        advanceUntilIdle()

        assertEquals(listOf(parent to "Agreed"), community.replies)
    }

    // ── deck links ──────────────────────────────────────────────────────

    @Test
    fun `a linked deck is read once however many cards show it`() = runTest(main) {
        decks.decks["d1"] = testDeck("d1", authorPubky = "alice", title = "Hiragana")
        val vm = feed()

        vm.onDeckLinkShown("alice", "d1")
        vm.onDeckLinkShown("alice", "d1")
        advanceUntilIdle()
        vm.onDeckLinkShown("alice", "missing")
        advanceUntilIdle()

        val previews = vm.deckPreviews.value
        assertEquals(DeckLinkPreview.Ready("Hiragana", null, 0), previews[deckLinkKey("alice", "d1")])
        assertEquals(DeckLinkPreview.Deleted, previews[deckLinkKey("alice", "missing")])
    }

    @Test
    fun `a read that failed does not call the deck deleted`() = runTest(main) {
        decks.fetchRemoteError = PubkyError("HTTP transport error: timed out")
        val vm = feed()

        vm.onDeckLinkShown("alice", "d1")
        advanceUntilIdle()

        assertEquals(DeckLinkPreview.Unavailable, vm.deckPreviews.value[deckLinkKey("alice", "d1")])
    }

    @Test
    fun `pulling to refresh reads the linked decks again`() = runTest(main) {
        decks.decks["d1"] = testDeck("d1", authorPubky = "alice", title = "Hiragana")
        val vm = feed()
        vm.onDeckLinkShown("alice", "d1")
        advanceUntilIdle()

        decks.decks.remove("d1")
        vm.onRefresh()
        advanceUntilIdle()

        assertEquals(DeckLinkPreview.Deleted, vm.deckPreviews.value[deckLinkKey("alice", "d1")])
    }

    // ── review fixes ────────────────────────────────────────────────────

    @Test
    fun `a failed label is undone without undoing another that landed`() = runTest(main) {
        community.pages[Triple(CommunityFilter.All, null, null)] = page("a")
        community.tagFailures["math"] = IllegalStateException("down")
        val vm = feed()
        vm.onStart()
        advanceUntilIdle()
        val post = vm.state.value.posts.single()

        vm.onAddTag(post, "math")
        vm.onAddTag(post, "kanji")
        advanceUntilIdle()

        assertEquals(listOf(Tag("kanji")), vm.state.value.posts.single().tags.map { it.tag })
    }

    @Test
    fun `an emptied page with a cursor is not the empty state`() = runTest(main) {
        community.pages[Triple(CommunityFilter.All, null, null)] = Result.success(CommunityPage(emptyList(), 500L))
        val vm = feed()
        vm.onStart()
        advanceUntilIdle()

        assertFalse(vm.state.value.isEmpty)
    }

    @Test
    fun `deleting the root closes the thread once and a reply only reports`() = runTest(main) {
        val reply = ThreadNode(communityPost("re", parent = rootUri), 1, emptyList(), false)
        val vm = thread(ThreadNode(communityPost("root", replyCount = 1), 0, listOf(reply), false))
        val effects = mutableListOf<CommunityEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.collect { effects += it } }
        advanceUntilIdle()

        vm.onDelete(reply.post)
        advanceUntilIdle()
        assertEquals(listOf<CommunityEffect>(CommunityEffect.PostDeleted), effects)
        val root = assertIs<CommunityThreadUiState.Content>(vm.state.value).rows.single().post
        assertEquals(0, root.replyCount)

        effects.clear()
        vm.onDelete(communityPost("root"))
        advanceUntilIdle()
        assertEquals(1, effects.count { it == CommunityEffect.ThreadGone })
        assertEquals(1, effects.count { it == CommunityEffect.PostDeleted })
    }

    @Test
    fun `a deleted reply lowers its post's count in the feed`() = runTest(main) {
        community.pages[Triple(CommunityFilter.All, null, null)] = Result.success(
            CommunityPage(listOf(communityPost("root", replyCount = 2)), null),
        )
        val vm = feed()
        vm.onStart()
        advanceUntilIdle()

        vm.onDelete(communityPost("re", parent = rootUri))
        advanceUntilIdle()

        assertEquals(1, vm.state.value.posts.single().replyCount)
    }

    @Test
    fun `a block made in a thread leaves the feed too`() = runTest(main) {
        community.pages[Triple(CommunityFilter.All, null, null)] = Result.success(
            CommunityPage(listOf(communityPost("a"), communityPost("b", author = "mallory")), null),
        )
        val feedVm = feed()
        feedVm.onStart()
        val reply = ThreadNode(communityPost("re", author = "mallory", parent = rootUri), 1, emptyList(), false)
        val threadVm = thread(ThreadNode(communityPost("root", replyCount = 1), 0, listOf(reply), false))
        advanceUntilIdle()

        threadVm.onAuthorBlocked("mallory")
        advanceUntilIdle()

        assertEquals(listOf("a"), feedVm.state.value.posts.map { it.id })
        val rows = assertIs<CommunityThreadUiState.Content>(threadVm.state.value).rows
        assertEquals(listOf("root"), rows.map { it.post.id })
    }

    @Test
    fun `blocking the root's author hides the thread`() = runTest(main) {
        val vm = thread()
        advanceUntilIdle()

        vm.onAuthorBlocked(COMMUNITY_AUTHOR)
        advanceUntilIdle()

        assertEquals(CommunityThreadUiState.Hidden, vm.state.value)
    }

    @Test
    fun `a hidden author's thread shows nothing of theirs`() = runTest(main) {
        community.threads[rootUri] = Result.failure(HiddenAccountException(COMMUNITY_AUTHOR))
        val vm = CommunityThreadViewModel(rootUri, community, decks, PubkyEnvironment.Staging)
        advanceUntilIdle()

        assertEquals(CommunityThreadUiState.Hidden, vm.state.value)
    }
}
