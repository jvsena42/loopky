package com.github.jvsena42.loopky.domain.model

/**
 * Whose community posts a feed shows. The three filters pubky.app's own feed offers and the
 * Community tab keeps: everyone, the accounts you and they both follow, and your own.
 */
enum class CommunityFilter { All, Friends, Me }

/**
 * What a community post is, read from the labels its **author** put on it. A stranger's label
 * decides nothing here, for the reason [ReservedTags.COMMUNITY] gives.
 */
enum class CommunityPostKind {
    Discussion,

    /** Labelled with every one of [DeckRequests.TAGS]. */
    DeckRequest,

    /** Labelled [ReservedTags.DECK]: an announcement of a deck published, followed or cloned. */
    DeckAnnouncement,
}

/**
 * One label on a post: [count] distinct taggers, and whether the reader is one of them. Counts
 * come from the indexer and are approximate, like every tagger count (Architecture.md §7.6).
 */
data class PostTag(
    val tag: Tag,
    val count: Int,
    val mine: Boolean,
)

/**
 * A pubky.app post as the Community tab shows it: a feed entry, or one reply in a thread.
 *
 * [indexedAt] is when the indexer saw the post, in milliseconds, which is also the feed's cursor.
 * [isDeleted] is a post that was removed while it still had replies: the indexer keeps it so the
 * thread holds together, with its text gone.
 */
data class CommunityPost(
    val uri: PubkyUri,
    val id: String,
    val author: PubkyIdentity,
    val content: String,
    val indexedAt: Long,
    val kind: CommunityPostKind,
    val parentUri: PubkyUri?,
    val tags: List<PostTag>,
    val replyCount: Int,
    val isDeleted: Boolean,
    /**
     * Its author labelled it [ReservedTags.COMMUNITY]. Every feed entry is; a thread's root reached
     * by a link may not be, and only a request that is gets answered from Loopky.
     */
    val inCommunity: Boolean = false,
) {
    val authorPubky: String get() = author.pubky

    /**
     * The reader's own words in a deck request, after the localized lead (see [DeckRequests.compose]),
     * or the whole post when it does not have that shape — it may have been written elsewhere.
     */
    val requestText: String
        get() = content.substringAfter(DeckRequests.LEAD_SEPARATOR, missingDelimiterValue = content).trim()

    /** A deck request Loopky can answer: one its author put in the Community. */
    val isAnswerableRequest: Boolean get() = kind == CommunityPostKind.DeckRequest && inCommunity && !isDeleted
}

/**
 * One page of a community feed. [nextCursor] is the `start` of the following page, or null at the
 * end of the feed.
 */
data class CommunityPage(
    val posts: List<CommunityPost>,
    val nextCursor: Long?,
)

/**
 * A post and its replies as a tree, at most [CommunityLimits.MAX_THREAD_DEPTH] levels below the
 * post. [hasMoreBelow] marks a reply at the last level whose own replies were not read: the reader
 * opens it as a thread of its own to see them.
 */
data class ThreadNode(
    val post: CommunityPost,
    val depth: Int,
    val replies: List<ThreadNode>,
    val hasMoreBelow: Boolean,
)

/** The rules a community post is written under, shared by the composer and the repository. */
object CommunityLimits {
    /** `post_short_content_max_length`, the cap Nexus validates a short post against. */
    const val MAX_POST_LENGTH = 2_000

    /** pubky.app nests three levels of replies before it links to a thread of their own. */
    const val MAX_THREAD_DEPTH = 3

    /**
     * Topics on one post, beside [ReservedTags.COMMUNITY]. Each is one more homeserver write, and
     * the same cap a deck announcement uses.
     */
    const val MAX_TOPICS = 5

    fun isValidText(text: String): Boolean =
        text.isNotBlank() && text.trim().length <= MAX_POST_LENGTH && !SignInLinks.isIn(text)
}

/** The account behind a post is blocked, reported by a followee or flagged by moderators. */
class HiddenAccountException(val pubky: String) : IllegalStateException("Account $pubky is hidden")
