package com.github.jvsena42.loopky.data.repository.impl

import com.github.jvsena42.loopky.data.nexus.NexusClient
import com.github.jvsena42.loopky.data.nexus.NexusPostDto
import com.github.jvsena42.loopky.data.nexus.NexusPostStream
import com.github.jvsena42.loopky.data.pubky.AccountStamp
import com.github.jvsena42.loopky.data.pubky.CommunityFeedRecord
import com.github.jvsena42.loopky.data.pubky.FeedDto
import com.github.jvsena42.loopky.data.pubky.PubkyClient
import com.github.jvsena42.loopky.data.pubky.PubkyLink
import com.github.jvsena42.loopky.data.pubky.PubkyLinks
import com.github.jvsena42.loopky.data.pubky.SessionProvider
import com.github.jvsena42.loopky.data.pubky.SessionRevalidator
import com.github.jvsena42.loopky.data.pubky.SocialEpochs
import com.github.jvsena42.loopky.data.pubky.SocialLayout
import com.github.jvsena42.loopky.data.pubky.deleteWithSessionRetry
import com.github.jvsena42.loopky.data.pubky.isNotFound
import com.github.jvsena42.loopky.data.pubky.mapConcurrently
import com.github.jvsena42.loopky.data.pubky.putWithSessionRetry
import com.github.jvsena42.loopky.data.pubky.requireSession
import com.github.jvsena42.loopky.data.repository.CommunityChange
import com.github.jvsena42.loopky.data.repository.CommunityRepository
import com.github.jvsena42.loopky.data.repository.DiscoveryRepository
import com.github.jvsena42.loopky.data.repository.IdentityRepository
import com.github.jvsena42.loopky.data.repository.TagRepository
import com.github.jvsena42.loopky.domain.model.CommunityFilter
import com.github.jvsena42.loopky.domain.model.CommunityLimits
import com.github.jvsena42.loopky.domain.model.CommunityPage
import com.github.jvsena42.loopky.domain.model.CommunityPost
import com.github.jvsena42.loopky.domain.model.CommunityPostKind
import com.github.jvsena42.loopky.domain.model.DeckRequests
import com.github.jvsena42.loopky.domain.model.HiddenAccountException
import com.github.jvsena42.loopky.domain.model.PostTag
import com.github.jvsena42.loopky.domain.model.PubkyIdentity
import com.github.jvsena42.loopky.domain.model.PubkyUri
import com.github.jvsena42.loopky.domain.model.ReservedTags
import com.github.jvsena42.loopky.domain.model.Tag
import com.github.jvsena42.loopky.domain.model.TagLabels
import com.github.jvsena42.loopky.domain.model.ThreadNode
import com.github.jvsena42.loopky.util.Log
import com.github.jvsena42.loopky.util.epochMillis
import com.github.jvsena42.loopky.util.runSuspendCatching
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * [CommunityRepository] over the indexer's post streams for reads and the user's homeserver for
 * writes, through [SocialPosts] so both layouts are handled the way every other post Loopky writes is.
 */
// Each collaborator is a distinct source the feed joins: the indexer, the homeserver, the tag,
// identity and follow repositories, and the three lists that hide an account.
@Suppress("LongParameterList", "TooManyFunctions")
class CommunityRepositoryImpl(
    private val pubky: PubkyClient,
    private val session: SessionProvider,
    private val revalidator: SessionRevalidator,
    private val nexus: NexusClient,
    private val tagRepository: TagRepository,
    private val identityRepository: IdentityRepository,
    private val discoveryRepository: DiscoveryRepository,
    private val blockedAccounts: BlockedAccounts,
    private val friendReports: FriendReports,
    private val moderatorFlags: ModeratorFlags,
    private val epochs: SocialEpochs,
    private val nowMillis: () -> Long = ::epochMillis,
) : CommunityRepository {

    private val posts = SocialPosts(pubky, session, revalidator, epochs, nowMillis)

    private val _changes = MutableSharedFlow<CommunityChange>(extraBufferCapacity = 8)
    override val changes: SharedFlow<CommunityChange> = _changes.asSharedFlow()

    override fun accountBlocked(pubky: String) {
        _changes.tryEmit(CommunityChange.Blocked(pubky))
    }

    private val loopkyUsers = mutableMapOf<String, Boolean>()
    private val cacheLock = Mutex()
    private val cacheAccount = AccountStamp(session)
    private var feedRecordWritten = false

    private fun me(): String? = session.current()?.identity?.pubky

    override suspend fun feed(filter: CommunityFilter, topic: Tag?, cursor: Long?): Result<CommunityPage> =
        runSuspendCatching {
            val stream = streamFor(filter)
            val hidden = hiddenAccounts()
            val topicLabel = topic?.let { TagLabels.fold(it.value) }
            val kept = mutableListOf<CommunityPost>()
            var start = cursor
            var next: Long? = cursor
            var reads = 0
            while (kept.size < MIN_PAGE && reads < MAX_REFILL_READS) {
                val raw = nexus.streamPosts(stream, listOf(COMMUNITY_LABEL), me(), start, PAGE_READ).getOrThrow()
                reads++
                if (raw.isEmpty()) {
                    next = null
                    break
                }
                // A reply labelled on pubky.app would read as a top-level post here, and only under All.
                // A deleted post with replies stays indexed as a placeholder: its thread shows it,
                // the feed does not.
                val candidates = raw.filter {
                    it.details.author !in hidden &&
                        !it.details.deleted &&
                        it.relationships.replied == null &&
                        (topicLabel == null || it.hasLabel(topicLabel))
                }
                kept += candidates.toPosts().filter { it.inCommunity }
                start = raw.last().details.indexed_at - 1
                next = start
            }
            CommunityPage(posts = kept.distinctBy { it.uri }, nextCursor = next)
        }.onFailure { Log.w(TAG, "feed($filter): FAILED — ${it.message}", it) }

    private fun streamFor(filter: CommunityFilter): NexusPostStream = when (filter) {
        CommunityFilter.All -> NexusPostStream.All
        CommunityFilter.Friends -> NexusPostStream.Following(session.requireSession().identity.pubky)
        CommunityFilter.Me -> NexusPostStream.Author(session.requireSession().identity.pubky)
    }

    /**
     * Which of [KIND_LABELS] the post's author wrote. A stream entry lists only the post's top five
     * labels and each label's first few taggers, so a label cut from either list is asked about
     * directly: anyone can add labels that outrank the author's, and one cut by them must not move
     * the post out of the feed or turn a request into a discussion.
     */
    private suspend fun authorLabels(post: NexusPostDto): Set<String> =
        KIND_LABELS.filterTo(mutableSetOf()) { label ->
            val tag = post.tags.firstOrNull { it.label == label }
            when {
                tag != null && post.details.author in tag.taggers -> true
                tag != null && tag.taggers_count <= tag.taggers.size -> false
                tag == null && !post.labelsTruncated() -> false
                else -> nexus.isPostTaggedBy(post.details.author, post.details.id, label, post.details.author)
                    .getOrDefault(false)
            }
        }

    override suspend fun thread(uri: PubkyUri): Result<ThreadNode> = runSuspendCatching {
        val (author, id) = requireNotNull(postKey(uri)) { "Not a post: ${uri.value}" }
        val root = nexus.post(author, id, me()).getOrThrow()
        val hidden = hiddenAccounts()
        if (author in hidden) throw HiddenAccountException(author)
        val rootPost = listOf(root).toPosts().single()
        ThreadNode(
            post = rootPost,
            depth = 0,
            replies = repliesOf(root, depth = 1, hidden = hidden),
            hasMoreBelow = false,
        )
    }.onFailure { Log.w(TAG, "thread: FAILED — ${it.message}", it) }

    private suspend fun repliesOf(parent: NexusPostDto, depth: Int, hidden: Set<String>): List<ThreadNode> {
        if (parent.counts.replies == 0) return emptyList()
        val raw = nexus.streamPosts(
            NexusPostStream.Replies(parent.details.author, parent.details.id),
            viewerId = me(),
            limit = NexusClient.MAX_POST_STREAM_LIMIT,
            ascending = true,
        ).getOrThrow()
            .filter { it.details.author !in hidden }
            .filterNot { it.details.deleted && it.counts.replies == 0 }
        val replies = raw.toPosts()
        return raw.zip(replies).mapConcurrently { (dto, post) ->
            val deeper = depth < CommunityLimits.MAX_THREAD_DEPTH
            ThreadNode(
                post = post,
                depth = depth,
                replies = if (deeper) repliesOf(dto, depth + 1, hidden) else emptyList(),
                hasMoreBelow = !deeper && dto.counts.replies > 0,
            )
        }
    }

    override suspend fun publish(text: String, topics: List<Tag>): Result<CommunityPost> = runSuspendCatching {
        require(CommunityLimits.isValidText(text)) { "Post text is empty, too long or carries a sign-in link" }
        val content = text.trim()
        val labels = TagLabels.normalizeAll(topics.map { it.value }).take(CommunityLimits.MAX_TOPICS).map(::Tag)
        val reference = posts.inOwnLayout {
            val written = posts.write(content)
            // The label is the delivery, as on a deck request: a post without it reaches nobody, so
            // it is deleted again rather than left as an ordinary post the user did not mean to write.
            tagRepository.putReservedTag(written.reference, ReservedTags.COMMUNITY).onFailure { err ->
                pubky.deleteWithSessionRetry(written.file, session, revalidator)
                    .onFailure { Log.w(TAG, "publish: rollback FAILED — ${it.message}") }
                throw err
            }
            for (topic in labels) {
                tagRepository.putTag(written.reference, topic)
                    .onFailure { Log.w(TAG, "publish: topic '${topic.value}' FAILED — ${it.message}") }
            }
            written.reference
        }
        ownPost(reference, content, parent = null, topics = labels)
            .also { _changes.tryEmit(CommunityChange.Published(it)) }
    }.onFailure { Log.w(TAG, "publish: FAILED — ${it.message}", it) }

    override suspend fun reply(parent: PubkyUri, text: String): Result<CommunityPost> = runSuspendCatching {
        require(CommunityLimits.isValidText(text)) { "Reply text is empty, too long or carries a sign-in link" }
        val content = text.trim()
        val written = posts.write(content, parent = parent)
        ownPost(written.reference, content, parent = parent, topics = emptyList())
            .also { _changes.tryEmit(CommunityChange.Replied(parent, it)) }
    }.onFailure { Log.w(TAG, "reply: FAILED — ${it.message}", it) }

    override suspend fun edit(post: CommunityPost, text: String): Result<CommunityPost> = runSuspendCatching {
        requireOwn(post)
        // An announcement is a link post with the deck embedded; an edit writes a plain one.
        require(post.kind != CommunityPostKind.DeckAnnouncement) { "An announcement is not edited" }
        require(CommunityLimits.isValidText(text)) { "Post text is empty, too long or carries a sign-in link" }
        posts.edit(post.id, text.trim(), post.parentUri)
        post.copy(content = text.trim()).also { _changes.tryEmit(CommunityChange.Edited(it)) }
    }.onFailure { Log.w(TAG, "edit: FAILED — ${it.message}", it) }

    override suspend fun delete(post: CommunityPost): Result<Unit> = runSuspendCatching {
        requireOwn(post)
        posts.delete(post.id)
        _changes.tryEmit(CommunityChange.Deleted(post.uri, post.parentUri))
        Unit
    }.onFailure { Log.w(TAG, "delete: FAILED — ${it.message}", it) }

    override suspend fun announcementsOf(deckId: String): Result<List<CommunityPost>> = runSuspendCatching {
        val owner = session.requireSession().identity.pubky
        val found = mutableListOf<NexusPostDto>()
        var start: Long? = null
        repeat(MAX_REFILL_READS) {
            val raw = nexus.streamPosts(
                NexusPostStream.Author(owner),
                tags = listOf(ReservedTags.DECK.value),
                viewerId = owner,
                start = start,
                limit = NexusClient.MAX_POST_STREAM_LIMIT,
            ).getOrThrow()
            found += raw.filter { !it.details.deleted && it.details.content.linksDeck(owner, deckId) }
            if (raw.size < NexusClient.MAX_POST_STREAM_LIMIT) return@runSuspendCatching found.toAnnouncements()
            start = raw.last().details.indexed_at - 1
        }
        found.toAnnouncements()
    }.onFailure { Log.w(TAG, "announcementsOf: FAILED — ${it.message}", it) }

    private suspend fun List<NexusPostDto>.toAnnouncements(): List<CommunityPost> =
        toPosts().filter { it.kind == CommunityPostKind.DeckAnnouncement }

    override suspend fun addTag(post: CommunityPost, tag: Tag): Result<Unit> = tagRepository.putTag(post.uri, tag)

    override suspend fun removeTag(post: CommunityPost, tag: Tag): Result<Unit> = tagRepository.removeTag(post.uri, tag)

    override suspend fun isLoopkyUser(pubky: String): Result<Boolean> = runSuspendCatching {
        if (pubky == me()) return@runSuspendCatching true
        cached { loopkyUsers[pubky] }?.let { return@runSuspendCatching it }
        nexus.isTaggedBy(pubky, ReservedTags.USER.value, tagger = pubky).getOrThrow()
            .also { answer -> cached { loopkyUsers[pubky] = answer } }
    }

    /** Runs [block] over this account's caches, emptied first when another account signed in. */
    private suspend fun <T> cached(block: () -> T): T = cacheLock.withLock {
        if (cacheAccount.changed()) {
            loopkyUsers.clear()
            feedRecordWritten = false
        }
        cacheAccount.mark()
        block()
    }

    override suspend fun ensureFeedRecord(): Result<Unit> = runSuspendCatching {
        val current = session.requireSession()
        val owner = current.identity.pubky
        if (cached { feedRecordWritten }) return@runSuspendCatching
        epochs.writing(owner) { layout ->
            val path = CommunityFeedRecord.path(layout, owner, CommunityFeedRecord.id(layout, ::hashId))
            val existing = when (layout) {
                SocialLayout.Legacy -> pubky.get(path)
                SocialLayout.SocialV1 -> pubky.getWithSession(path, current.sessionSecret)
            }
            existing.onFailure { err ->
                if (!err.isNotFound()) throw err
                val body = CommunityFeedRecord.body(nowMillis() * MICROS_PER_MILLI)
                pubky.putWithSessionRetry(path, loopkyJson.encodeToString(FeedDto.serializer(), body), session, revalidator)
                    .getOrThrow()
                Log.d(TAG, "ensureFeedRecord: wrote ${layout.epoch} feed")
            }
        }
        cached { feedRecordWritten = true }
    }.onFailure { Log.w(TAG, "ensureFeedRecord: FAILED — ${it.message}") }

    private fun hashId(uri: String, label: String): String = pubky.createTagId(uri, label).getOrThrow()

    private fun requireOwn(post: CommunityPost) {
        require(post.authorPubky == session.requireSession().identity.pubky) { "Not your post" }
    }

    /** What a freshly written post looks like, before the indexer has it. */
    private suspend fun ownPost(reference: PubkyUri, content: String, parent: PubkyUri?, topics: List<Tag>): CommunityPost {
        val owner = session.requireSession().identity.pubky
        return CommunityPost(
            uri = reference,
            id = reference.value.substringAfterLast('/'),
            author = profileOf(owner),
            content = content,
            indexedAt = nowMillis(),
            kind = CommunityPostKind.Discussion,
            parentUri = parent,
            tags = topics.map { PostTag(it, count = 1, mine = true) },
            replyCount = 0,
            isDeleted = false,
            inCommunity = parent == null,
        )
    }

    /**
     * Blocks, accounts pubky.app's moderators flagged, and — for a signed-in reader — accounts a
     * followee reported. No part failing may fail the read; each hides nobody instead.
     */
    private suspend fun hiddenAccounts(): Set<String> = coroutineScope {
        val flagged = async { moderatorFlags.flagged() }
        val reported = async {
            if (session.current() == null) return@async emptySet()
            val following = runSuspendCatching { discoveryRepository.following().toSet() }.getOrElse { emptySet() }
            friendReports.hiddenFor(following)
        }
        blockedAccounts.loadOrEmpty() + flagged.await() + reported.await()
    }

    private suspend fun profileOf(pubky: String): PubkyIdentity =
        identityRepository.fetchProfile(pubky).getOrNull()
            ?: PubkyIdentity(pubky, displayName = null, avatarUrl = null, bio = null)

    private suspend fun List<NexusPostDto>.toPosts(): List<CommunityPost> {
        val authors = map { it.details.author }.distinct().mapConcurrently { it to profileOf(it) }.toMap()
        return mapConcurrently { dto -> dto.toPost(authors.getValue(dto.details.author), authorLabels(dto)) }
    }

    private companion object {
        const val TAG = "Loopky/CommunityRepo"
        val COMMUNITY_LABEL = ReservedTags.COMMUNITY.value
        val KIND_LABELS = REQUEST_LABELS + ReservedTags.DECK.value + COMMUNITY_LABEL

        /** One indexer read; the feed filters on this side, so a read is wider than a screenful. */
        const val PAGE_READ = 30

        /** A page shorter than this is refilled from the next window, up to [MAX_REFILL_READS]. */
        const val MIN_PAGE = 10

        /**
         * Reads one feed page may spend. A topic few posts carry would otherwise walk the whole
         * stream before returning anything.
         */
        const val MAX_REFILL_READS = 4
        const val MICROS_PER_MILLI = 1_000L
    }
}

private val REQUEST_LABELS = DeckRequests.TAGS.map { it.value }.toSet()

/** Labels shown as chips: a reserved one or a request's is said by the post's badge instead. */
private fun isTopicLabel(label: String): Boolean = !ReservedTags.isReserved(label) && label !in REQUEST_LABELS

private fun String.linksDeck(author: String, deckId: String): Boolean =
    split(WHITESPACE).any { PubkyLinks.parse(it) == PubkyLink.Deck(author, deckId) }

private val WHITESPACE = Regex("\\s+")

private fun NexusPostDto.hasLabel(label: String): Boolean = tags.any { it.label == label }

/** Whether the entry's label list was cut: the stream returns a post's top five labels only. */
private fun NexusPostDto.labelsTruncated(): Boolean =
    counts.unique_tags > tags.size || (counts.unique_tags == 0 && tags.size >= STREAM_LABEL_LIMIT)

private const val STREAM_LABEL_LIMIT = 5

private fun kindOf(authorLabels: Set<String>): CommunityPostKind = when {
    authorLabels.containsAll(REQUEST_LABELS) -> CommunityPostKind.DeckRequest
    ReservedTags.DECK.value in authorLabels -> CommunityPostKind.DeckAnnouncement
    else -> CommunityPostKind.Discussion
}

/** [authorLabels] are the reserved labels the post's own author wrote, as [authorLabels] resolved them. */
internal fun NexusPostDto.toPost(author: PubkyIdentity, authorLabels: Set<String>): CommunityPost = CommunityPost(
    uri = PubkyUri(details.uri),
    id = details.id,
    author = author,
    content = if (details.deleted) "" else details.content,
    indexedAt = details.indexed_at,
    kind = kindOf(authorLabels),
    parentUri = relationships.replied?.let(::PubkyUri),
    tags = tags.filter { isTopicLabel(it.label) && it.taggers_count > 0 }
        .map { PostTag(Tag(it.label), count = it.taggers_count, mine = it.relationship) },
    replyCount = counts.replies,
    isDeleted = details.deleted,
    inCommunity = ReservedTags.COMMUNITY.value in authorLabels,
)

/** `(author, postId)` of a post URI in either layout: `pubky://{author}/…/posts/{id}`. */
internal fun postKey(uri: PubkyUri): Pair<String, String>? {
    val value = uri.value
    if (!value.startsWith("pubky://")) return null
    val author = value.removePrefix("pubky://").substringBefore('/')
    val marker = "/posts/"
    if (author.isEmpty() || marker !in value) return null
    val id = value.substringAfter(marker).substringBefore('/')
    return if (id.isEmpty()) null else author to id
}
