package com.github.jvsena42.loopky.testing

import com.github.jvsena42.loopky.data.repository.CommunityChange
import com.github.jvsena42.loopky.data.repository.CommunityRepository
import com.github.jvsena42.loopky.domain.model.CommunityFilter
import com.github.jvsena42.loopky.domain.model.CommunityPage
import com.github.jvsena42.loopky.domain.model.CommunityPost
import com.github.jvsena42.loopky.domain.model.CommunityPostKind
import com.github.jvsena42.loopky.domain.model.PostTag
import com.github.jvsena42.loopky.domain.model.PubkyIdentity
import com.github.jvsena42.loopky.domain.model.PubkyUri
import com.github.jvsena42.loopky.domain.model.Tag
import com.github.jvsena42.loopky.domain.model.ThreadNode
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/** Answers from what a test put in [pages] and [threads]; records every write. */
class FakeCommunityRepository : CommunityRepository {
    /** Keyed by `(filter, topic, cursor)`. A missing key is an empty last page. */
    val pages = mutableMapOf<Triple<CommunityFilter, Tag?, Long?>, Result<CommunityPage>>()
    val threads = mutableMapOf<PubkyUri, Result<ThreadNode>>()
    val loopkyUsers = mutableMapOf<String, Result<Boolean>>()
    val feedReads = mutableListOf<Triple<CommunityFilter, Tag?, Long?>>()
    val published = mutableListOf<Pair<String, List<Tag>>>()
    val replies = mutableListOf<Pair<PubkyUri, String>>()
    val edits = mutableListOf<Pair<CommunityPost, String>>()
    val deleted = mutableListOf<PubkyUri>()
    val tagWrites = mutableListOf<Triple<PubkyUri, Tag, Boolean>>()
    var writeFailure: Throwable? = null

    /** Label writes that fail, by label; the rest succeed. */
    val tagFailures = mutableMapOf<String, Throwable>()
    var feedRecordCalls = 0

    private val _changes = MutableSharedFlow<CommunityChange>(extraBufferCapacity = 16)
    override val changes: SharedFlow<CommunityChange> = _changes

    override fun accountBlocked(pubky: String) {
        _changes.tryEmit(CommunityChange.Blocked(pubky))
    }

    override suspend fun feed(filter: CommunityFilter, topic: Tag?, cursor: Long?): Result<CommunityPage> {
        val key = Triple(filter, topic, cursor)
        feedReads += key
        return pages[key] ?: Result.success(CommunityPage(emptyList(), nextCursor = null))
    }

    override suspend fun thread(uri: PubkyUri): Result<ThreadNode> =
        threads[uri] ?: Result.failure(IllegalStateException("no thread"))

    private fun <T> write(block: () -> T): Result<T> = writeFailure?.let { Result.failure(it) } ?: Result.success(block())

    override suspend fun publish(text: String, topics: List<Tag>): Result<CommunityPost> = write {
        published += text to topics
        communityPost(id = "new${published.size}", content = text, tags = topics.map { PostTag(it, 1, true) })
            .also { _changes.tryEmit(CommunityChange.Published(it)) }
    }

    override suspend fun reply(parent: PubkyUri, text: String): Result<CommunityPost> = write {
        replies += parent to text
        communityPost(id = "reply${replies.size}", content = text, parent = parent)
            .also { _changes.tryEmit(CommunityChange.Replied(parent, it)) }
    }

    override suspend fun edit(post: CommunityPost, text: String): Result<CommunityPost> = write {
        edits += post to text
        post.copy(content = text).also { _changes.tryEmit(CommunityChange.Edited(it)) }
    }

    override suspend fun delete(post: CommunityPost): Result<Unit> = write {
        deleted += post.uri
        _changes.tryEmit(CommunityChange.Deleted(post.uri, post.parentUri))
        Unit
    }

    /** Keyed by deck id. */
    val announcements = mutableMapOf<String, Result<List<CommunityPost>>>()

    override suspend fun announcementsOf(deckId: String): Result<List<CommunityPost>> =
        announcements[deckId] ?: Result.success(emptyList())

    override suspend fun addTag(post: CommunityPost, tag: Tag): Result<Unit> {
        tagFailures[tag.value]?.let { return Result.failure(it) }
        return write {
            tagWrites += Triple(post.uri, tag, true)
            Unit
        }
    }

    override suspend fun removeTag(post: CommunityPost, tag: Tag): Result<Unit> = write {
        tagWrites += Triple(post.uri, tag, false)
        Unit
    }

    override suspend fun isLoopkyUser(pubky: String): Result<Boolean> = loopkyUsers[pubky] ?: Result.success(false)

    override suspend fun ensureFeedRecord(): Result<Unit> {
        feedRecordCalls++
        return Result.success(Unit)
    }
}

const val COMMUNITY_AUTHOR = "author"

fun communityPost(
    id: String,
    content: String = "post $id",
    author: String = COMMUNITY_AUTHOR,
    parent: PubkyUri? = null,
    tags: List<PostTag> = emptyList(),
    kind: CommunityPostKind = CommunityPostKind.Discussion,
    replyCount: Int = 0,
    inCommunity: Boolean = parent == null,
) = CommunityPost(
    uri = PubkyUri("pubky://$author/pub/pubky.app/posts/$id"),
    id = id,
    author = PubkyIdentity(author, displayName = null, avatarUrl = null, bio = null),
    content = content,
    indexedAt = 0,
    kind = kind,
    parentUri = parent,
    tags = tags,
    replyCount = replyCount,
    isDeleted = false,
    inCommunity = inCommunity,
)
