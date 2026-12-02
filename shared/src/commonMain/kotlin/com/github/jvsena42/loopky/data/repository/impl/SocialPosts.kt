package com.github.jvsena42.loopky.data.repository.impl

import com.github.jvsena42.loopky.data.pubky.PostDto
import com.github.jvsena42.loopky.data.pubky.PostEmbedDto
import com.github.jvsena42.loopky.data.pubky.PostIds
import com.github.jvsena42.loopky.data.pubky.PostKinds
import com.github.jvsena42.loopky.data.pubky.PubkyClient
import com.github.jvsena42.loopky.data.pubky.SessionProvider
import com.github.jvsena42.loopky.data.pubky.SessionRevalidator
import com.github.jvsena42.loopky.data.pubky.SocialEpochs
import com.github.jvsena42.loopky.data.pubky.SocialLayout
import com.github.jvsena42.loopky.data.pubky.SocialPostDto
import com.github.jvsena42.loopky.data.pubky.SocialPostKinds
import com.github.jvsena42.loopky.data.pubky.deleteWithSessionRetry
import com.github.jvsena42.loopky.data.pubky.isNotFound
import com.github.jvsena42.loopky.data.pubky.putWithSessionRetry
import com.github.jvsena42.loopky.data.pubky.requireSession
import com.github.jvsena42.loopky.domain.model.PubkyUri
import com.github.jvsena42.loopky.util.epochMillis
import kotlinx.serialization.encodeToString

/**
 * Writes the signed-in user's pubky.app posts in whichever layout their records are in (#616):
 * `posts/{id}` in v0, `posts/{id}/{editId}.json` in v1, where an edit is a new version beside the
 * old ones rather than an overwrite.
 *
 * Every call runs inside [SocialEpochs.writing], and [inOwnLayout] holds that across a post and
 * the labels written after it: a migration between the two would leave the labels in `social/v1`
 * naming the post by its `pubky.app` address.
 */
internal class SocialPosts(
    private val pubky: PubkyClient,
    private val session: SessionProvider,
    private val revalidator: SessionRevalidator,
    private val epochs: SocialEpochs,
    private val nowMillis: () -> Long = ::epochMillis,
) {
    private fun owner(): String = session.requireSession().identity.pubky

    suspend fun <T> inOwnLayout(block: suspend (SocialLayout) -> T): T = epochs.writing(owner()) { block(it) }

    /**
     * A `link` post embedding [link], or a short one without. [parent] makes it a reply. The id is
     * a microsecond timestamp ([PostIds]); two posts inside one millisecond would share it, which
     * takes two taps a millisecond apart.
     */
    suspend fun write(content: String, link: String? = null, parent: PubkyUri? = null): WrittenPost {
        val owner = owner()
        return epochs.writing(owner) { layout ->
            val postId = PostIds.create(nowMillis() * MICROS_PER_MILLI)
            val file = layout.postVersion(owner, postId)
            pubky.putWithSessionRetry(file, body(layout, content, link, parent), session, revalidator).getOrThrow()
            WrittenPost(file = file, reference = PubkyUri(layout.post(owner, postId)))
        }
    }

    /**
     * Replaces the text of the user's own post [postId], keeping it a reply to [parent] when it was
     * one. Loopky edits only the short posts it writes, so the kind stays `short`.
     */
    suspend fun edit(postId: String, content: String, parent: PubkyUri?) {
        val owner = owner()
        epochs.writing(owner) { layout ->
            val file = when (layout) {
                SocialLayout.Legacy -> layout.post(owner, postId)
                SocialLayout.SocialV1 -> {
                    val head = versionsOf(layout, owner, postId).maxOrNull()
                    val editId = PostIds.above(head, nowMillis() * MICROS_PER_MILLI)
                    "${layout.post(owner, postId)}/$editId.json"
                }
            }
            pubky.putWithSessionRetry(file, body(layout, content, link = null, parent), session, revalidator).getOrThrow()
        }
    }

    /** Deletes the user's own post [postId], every version of it in v1. Already gone counts as done. */
    suspend fun delete(postId: String) {
        val owner = owner()
        epochs.writing(owner) { layout ->
            val files = when (layout) {
                SocialLayout.Legacy -> listOf(layout.post(owner, postId))
                SocialLayout.SocialV1 -> versionsOf(layout, owner, postId).map { "${layout.post(owner, postId)}/$it.json" }
            }
            for (file in files) {
                pubky.deleteWithSessionRetry(file, session, revalidator).onFailure { if (!it.isNotFound()) throw it }
            }
        }
    }

    /** The edit ids stored under a v1 post, `posts/{id}/{editId}.json` read back as `editId`. */
    private suspend fun versionsOf(layout: SocialLayout, owner: String, postId: String): List<String> {
        val root = "${layout.post(owner, postId)}/"
        return pubky.listAllEntries(root)
            .getOrElse { if (it.isNotFound()) emptyList() else throw it }
            .map { it.removePrefix(root).removeSuffix(".json") }
            .filter { it.length == PostIds.ID_LENGTH }
    }

    private fun body(layout: SocialLayout, content: String, link: String?, parent: PubkyUri?): String = when (layout) {
        SocialLayout.Legacy -> loopkyJson.encodeToString(
            PostDto(
                content = content,
                kind = if (link != null) PostKinds.LINK else PostKinds.SHORT,
                parent = parent?.value,
                embed = link?.let { PostEmbedDto(kind = PostKinds.LINK, uri = it) },
            ),
        )
        SocialLayout.SocialV1 -> loopkyJson.encodeToString(
            SocialPostDto(
                content = content,
                kind = if (link != null) SocialPostKinds.LINK else SocialPostKinds.NOTE,
                parent = parent?.value,
                embed = link,
            ),
        )
    }

    /** Where a post was written, and the address tags, replies and embeds name it by. */
    data class WrittenPost(val file: String, val reference: PubkyUri)

    private companion object {
        /** pubky-app-specs post ids are microsecond timestamps; commonMain's clock is millis. */
        const val MICROS_PER_MILLI = 1_000L
    }
}
