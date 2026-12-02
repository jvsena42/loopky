package com.github.jvsena42.loopky.presentation.community

import com.github.jvsena42.loopky.data.homegate.PubkyEnvironment
import com.github.jvsena42.loopky.data.pubky.toErrorReason
import com.github.jvsena42.loopky.data.repository.CommunityRepository
import com.github.jvsena42.loopky.domain.model.CommunityPost
import com.github.jvsena42.loopky.domain.model.PostTag
import com.github.jvsena42.loopky.domain.model.Tag
import com.github.jvsena42.loopky.domain.model.TagLabels
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

/**
 * What the feed and a thread both do to one post: tag it, delete it, open its author. Each
 * ViewModel keeps its own list and hands [replace] the post as it should now look.
 */
internal class CommunityPostActions(
    private val repository: CommunityRepository,
    private val environment: PubkyEnvironment,
    private val scope: CoroutineScope,
    private val effects: MutableSharedFlow<CommunityEffect>,
) {
    private val tagsInFlight = mutableSetOf<Pair<String, String>>()

    /**
     * A Loopky profile opens in the app. Anyone else is offered pubky.app; a failed check offers
     * nothing, since "the indexer is down" is not "they have no Loopky profile".
     */
    fun openAuthor(pubky: String) {
        scope.launch {
            repository.isLoopkyUser(pubky)
                .onSuccess { isLoopky ->
                    effects.emit(
                        if (isLoopky) {
                            CommunityEffect.OpenProfile(pubky)
                        } else {
                            CommunityEffect.OfferPubkyAppProfile(pubky, environment.profileUrl(pubky))
                        },
                    )
                }
                .onFailure { effects.emit(CommunityEffect.ActionFailed(it.toErrorReason())) }
        }
    }

    /** Adds the reader's label, or takes it back when they already wrote it. Shown at once, undone on failure. */
    fun toggleTag(post: CommunityPost, tag: Tag, replace: (CommunityPost) -> Unit) {
        val existing = post.tags.firstOrNull { it.tag == tag }
        if (existing?.mine == true) write(post, tag, adding = false, replace) else write(post, tag, adding = true, replace)
    }

    fun addTag(post: CommunityPost, raw: String, replace: (CommunityPost) -> Unit) {
        val label = TagLabels.normalize(raw) ?: return
        if (post.tags.any { it.tag.value == label && it.mine }) return
        write(post, Tag(label), adding = true, replace)
    }

    private fun write(post: CommunityPost, tag: Tag, adding: Boolean, replace: (CommunityPost) -> Unit) {
        val key = post.uri.value to tag.value
        if (!tagsInFlight.add(key)) return
        replace(post.withTag(tag, adding))
        scope.launch {
            val result = if (adding) repository.addTag(post, tag) else repository.removeTag(post, tag)
            tagsInFlight.remove(key)
            result.onFailure {
                replace(post)
                effects.emit(CommunityEffect.ActionFailed(it.toErrorReason()))
            }
        }
    }

    fun delete(post: CommunityPost) {
        scope.launch {
            repository.delete(post)
                .onSuccess { effects.emit(CommunityEffect.Deleted) }
                .onFailure { effects.emit(CommunityEffect.ActionFailed(it.toErrorReason())) }
        }
    }
}

internal fun CommunityPost.withTag(tag: Tag, adding: Boolean): CommunityPost {
    val existing = tags.firstOrNull { it.tag == tag }
    val next = when {
        adding && existing == null -> tags + PostTag(tag, count = 1, mine = true)
        adding -> tags.map { if (it.tag == tag) it.copy(count = it.count + 1, mine = true) else it }
        existing == null -> tags
        existing.count <= 1 -> tags.filterNot { it.tag == tag }
        else -> tags.map { if (it.tag == tag) it.copy(count = it.count - 1, mine = false) else it }
    }
    return copy(tags = next)
}
