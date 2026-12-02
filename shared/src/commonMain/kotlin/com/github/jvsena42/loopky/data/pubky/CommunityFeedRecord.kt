package com.github.jvsena42.loopky.data.pubky

import com.github.jvsena42.loopky.domain.model.ReservedTags
import kotlinx.serialization.Serializable

/**
 * The saved feed Loopky writes so the Community tab also shows up as a custom feed in pubky.app:
 * every post labelled [ReservedTags.COMMUNITY], from anyone, newest first.
 *
 * Its id is content-derived from the feed's settings, so there is exactly one such record per
 * account and per layout, and anything else under `feeds/` is another app's. The derivations are
 * each spec's own, byte for byte, because pubky.app validates an id against them:
 *
 * - `pubky-app-specs` 0.x: blake3 of the settings object as `serde_json` writes it, at
 *   `/pub/pubky.app/feeds/{id}`, public.
 * - `pubky-social-specs` 1.x: blake3 of `{reach}:{layout}:{sort}:{content}:{tags}:{domain_tags}`,
 *   at `/priv/social/v1/feeds/{id}.json`, private.
 *
 * Both hashes go through the FFI's tag-id function, which is blake3 of `"{uri}:{label}"` and
 * nothing more: splitting the input at its first colon hands it back whole.
 */
internal object CommunityFeedRecord {
    const val NAME = "Loopky community"

    /** A Lucide icon name, which 1.x requires on a new feed. */
    const val ICON = "messages-square"

    private const val REACH = "all"
    private const val LAYOUT = "columns"
    private const val SORT = "recent"
    private val LABEL = ReservedTags.COMMUNITY.value

    /** `serde_json::to_string(&PubkyAppFeedConfig)`: field order as declared, `content` written as `null`. */
    val V0_ID_INPUT = """{"tags":["$LABEL"],"reach":"$REACH","layout":"$LAYOUT","sort":"$SORT","content":null}"""

    /** `PubkySocialFeed::get_id_data`: empty `content` and `domain_tags`. */
    val V1_ID_INPUT = "$REACH:$LAYOUT:$SORT::$LABEL:"

    fun idInput(layout: SocialLayout): String = when (layout) {
        SocialLayout.Legacy -> V0_ID_INPUT
        SocialLayout.SocialV1 -> V1_ID_INPUT
    }

    /** The record's id in [layout], from [hashId] — `PubkyClient.createTagId`. */
    fun id(layout: SocialLayout, hashId: (String, String) -> String): String {
        val input = idInput(layout)
        val colon = input.indexOf(':')
        return hashId(input.substring(0, colon), input.substring(colon + 1))
    }

    fun path(layout: SocialLayout, owner: String, id: String): String = when (layout) {
        SocialLayout.Legacy -> "pubky://$owner/pub/pubky.app/feeds/$id"
        SocialLayout.SocialV1 -> "pubky://$owner/priv/social/v1/feeds/$id.json"
    }

    fun feedsRoot(layout: SocialLayout, owner: String): String = when (layout) {
        SocialLayout.Legacy -> "pubky://$owner/pub/pubky.app/feeds/"
        SocialLayout.SocialV1 -> "pubky://$owner/priv/social/v1/feeds/"
    }

    /** [createdAtMicros] is a microsecond timestamp in both specs. */
    fun body(createdAtMicros: Long): FeedDto = FeedDto(
        feed = FeedConfigDto(tags = listOf(LABEL), reach = REACH, layout = LAYOUT, sort = SORT),
        name = NAME,
        icon = ICON,
        created_at = createdAtMicros,
    )
}

/** A saved feed, the same shape in both specs. `content` is left out: a missing one is "every kind". */
@Serializable
@Suppress("ConstructorParameterNaming")
internal data class FeedDto(
    val feed: FeedConfigDto,
    val name: String,
    val icon: String? = null,
    val created_at: Long,
)

@Serializable
internal data class FeedConfigDto(
    val tags: List<String>? = null,
    val reach: String,
    val layout: String,
    val sort: String,
)
