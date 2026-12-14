package com.github.jvsena42.loopky.presentation.community

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jvsena42.loopky.data.homegate.PubkyEnvironment
import com.github.jvsena42.loopky.data.pubky.toErrorReason
import com.github.jvsena42.loopky.data.repository.CommunityChange
import com.github.jvsena42.loopky.data.repository.CommunityRepository
import com.github.jvsena42.loopky.data.repository.DeckRepository
import com.github.jvsena42.loopky.data.repository.TagRepository
import com.github.jvsena42.loopky.data.storage.AppPreferences
import com.github.jvsena42.loopky.data.storage.TopicScreen
import com.github.jvsena42.loopky.data.storage.withRecent
import com.github.jvsena42.loopky.domain.model.CommunityFilter
import com.github.jvsena42.loopky.domain.model.CommunityPost
import com.github.jvsena42.loopky.domain.model.ErrorReason
import com.github.jvsena42.loopky.domain.model.PubkyUri
import com.github.jvsena42.loopky.domain.model.Tag
import com.github.jvsena42.loopky.util.Log
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The Community tab's feed: one of three filters, optionally narrowed to a topic, paged from the
 * indexer. The user's own writes are laid over it from [CommunityRepository.changes], because the
 * indexer takes a few seconds to see them.
 */
@Suppress("TooManyFunctions")
class CommunityFeedViewModel(
    private val communityRepository: CommunityRepository,
    private val tagRepository: TagRepository,
    deckRepository: DeckRepository,
    environment: PubkyEnvironment,
    private val preferences: AppPreferences,
) : ViewModel() {
    private val _state = MutableStateFlow(CommunityFeedUiState())
    val state: StateFlow<CommunityFeedUiState> = _state.asStateFlow()

    private val _effects = MutableSharedFlow<CommunityEffect>(extraBufferCapacity = 4)
    val effects: SharedFlow<CommunityEffect> = _effects.asSharedFlow()

    private val actions = CommunityPostActions(communityRepository, environment, viewModelScope, _effects)
    private val decks = DeckLinkPreviews(deckRepository, viewModelScope)

    /** Linked decks, by [deckLinkKey]; filled as their cards are drawn. */
    val deckPreviews: StateFlow<Map<String, DeckLinkPreview>> = decks.previews

    private var loadJob: Job? = null
    private var started = false

    init {
        viewModelScope.launch { communityRepository.changes.collect(::apply) }
        viewModelScope.launch {
            preferences.recentTopics(TopicScreen.Community).collect { recent ->
                _state.update { it.copy(recentTopics = recent) }
            }
        }
    }

    /** First appearance: the feed, the topic chips, and the user's pubky.app feed record. */
    fun onStart() {
        if (started) return
        started = true
        load(reset = true)
        viewModelScope.launch {
            tagRepository.trendingDeckTags()
                .onSuccess { tags -> _state.update { it.copy(trendingTopics = tags) } }
                .onFailure { Log.w(TAG, "topics: FAILED — ${it.message}") }
        }
        viewModelScope.launch { communityRepository.ensureFeedRecord() }
    }

    fun onFilterSelected(filter: CommunityFilter) {
        if (filter == _state.value.filter) return
        _state.update { it.copy(filter = filter) }
        load(reset = true)
    }

    /** For Swift: a `Tag` handed back across the bridge arrives as an unreadable object. */
    fun onTopicLabelSelected(label: String?) = onTopicSelected(label?.let(::Tag))

    /** Null clears the topic; picking the selected one again clears it too. */
    fun onTopicSelected(topic: Tag?) {
        val next = topic?.takeIf { it != _state.value.topic }
        _state.update { it.copy(topic = next) }
        load(reset = true)
        if (next != null) {
            viewModelScope.launch {
                preferences.setRecentTopics(TopicScreen.Community, _state.value.recentTopics.withRecent(next))
            }
        }
    }

    fun onRefresh() {
        _state.update { it.copy(isRefreshing = true) }
        decks.refresh()
        load(reset = true)
    }

    fun onRetry() = load(reset = true)

    /** The list's end came into view. */
    fun onLoadMore() {
        val current = _state.value
        val busy = current.isLoading || current.isLoadingMore || loadJob?.isActive == true
        if (current.nextCursor == null || busy) return
        load(reset = false)
    }

    private fun load(reset: Boolean) {
        loadJob?.cancel()
        val snapshot = _state.value
        val cursor = if (reset) null else snapshot.nextCursor
        _state.update {
            if (reset) {
                it.copy(isLoading = !it.isRefreshing, posts = if (it.isRefreshing) it.posts else emptyList(), error = null)
            } else {
                it.copy(isLoadingMore = true, loadMoreFailed = false)
            }
        }
        loadJob = viewModelScope.launch {
            communityRepository.feed(snapshot.filter, snapshot.topic, cursor)
                .onSuccess { page ->
                    _state.update { s ->
                        val merged = if (reset) page.posts else s.posts + page.posts
                        s.copy(
                            posts = merged.distinctBy { it.uri },
                            nextCursor = page.nextCursor,
                            isLoading = false,
                            isLoadingMore = false,
                            isRefreshing = false,
                            hasLoaded = true,
                        )
                    }
                }
                .onFailure { err ->
                    _state.update { s ->
                        if (reset && s.posts.isEmpty()) {
                            s.copy(
                                isLoading = false,
                                isRefreshing = false,
                                isLoadingMore = false,
                                error = err.toErrorReason(),
                            )
                        } else {
                            s.copy(isLoading = false, isRefreshing = false, isLoadingMore = false, loadMoreFailed = !reset)
                        }
                    }
                    if (reset && _state.value.posts.isNotEmpty()) _effects.emit(CommunityEffect.LoadFailed)
                }
        }
    }

    fun onPostClick(post: CommunityPost) {
        _effects.tryEmit(CommunityEffect.OpenThread(post.uri))
    }

    fun onAuthorClick(pubky: String) = actions.openAuthor(pubky)

    fun onDeckLinkShown(authorPubky: String, deckId: String) = decks.request(authorPubky, deckId)

    fun onDeckClick(authorPubky: String, deckId: String) {
        _effects.tryEmit(CommunityEffect.OpenDeck(authorPubky, deckId))
    }

    fun onMakeDeck(post: CommunityPost) {
        if (post.isAnswerableRequest) _effects.tryEmit(CommunityEffect.MakeDeck(post.uri))
    }

    /** For Swift: a `Tag` handed back across the bridge arrives as an unreadable object. */
    fun onToggleTagLabel(post: CommunityPost, label: String) = onToggleTag(post, Tag(label))

    fun onToggleTag(post: CommunityPost, tag: Tag) = actions.toggleTag(post, tag, ::update)

    /** A label the reader typed; folded and refused when reserved, like every other tag write. */
    fun onAddTag(post: CommunityPost, raw: String) = actions.addTag(post, raw, ::update)

    fun onDelete(post: CommunityPost) = actions.delete(post)

    /** The reader just blocked [pubky] from a report or the author's menu. */
    fun onAuthorBlocked(pubky: String) = communityRepository.accountBlocked(pubky)

    private fun replace(post: CommunityPost) = update(post.uri) { post }

    private fun update(uri: PubkyUri, change: (CommunityPost) -> CommunityPost) {
        _state.update { s -> s.copy(posts = s.posts.map { if (it.uri == uri) change(it) else it }) }
    }

    private fun apply(change: CommunityChange) {
        when (change) {
            is CommunityChange.Published -> _state.update { s ->
                val fits = s.filter != CommunityFilter.Friends &&
                    (s.topic == null || change.post.tags.any { it.tag == s.topic })
                if (fits) s.copy(posts = listOf(change.post) + s.posts.filterNot { it.uri == change.post.uri }) else s
            }
            is CommunityChange.Edited -> replace(change.post)
            is CommunityChange.Deleted -> _state.update { s ->
                s.copy(
                    posts = s.posts.filterNot { it.uri == change.uri }.map {
                        if (it.uri == change.parent) it.copy(replyCount = (it.replyCount - 1).coerceAtLeast(0)) else it
                    },
                )
            }
            is CommunityChange.Blocked -> _state.update { s ->
                s.copy(posts = s.posts.filterNot { it.authorPubky == change.pubky })
            }
            is CommunityChange.Replied -> _state.update { s ->
                s.copy(posts = s.posts.map { if (it.uri == change.parent) it.copy(replyCount = it.replyCount + 1) else it })
            }
        }
    }

    private companion object {
        const val TAG = "Loopky/CommunityFeedVM"
    }
}

data class CommunityFeedUiState(
    val filter: CommunityFilter = CommunityFilter.All,
    val topic: Tag? = null,
    val trendingTopics: List<Tag> = emptyList(),
    /** Topics picked on earlier visits, most recent first. */
    val recentTopics: List<Tag> = emptyList(),
    val posts: List<CommunityPost> = emptyList(),
    val nextCursor: Long? = null,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val loadMoreFailed: Boolean = false,
    val isRefreshing: Boolean = false,
    val hasLoaded: Boolean = false,
    val error: ErrorReason? = null,
) {
    /**
     * The chips: the selected topic, the recently picked ones, Discover's topics, then any label on
     * a loaded post that is not one of them, so a topic people actually use in the Community can be
     * picked even before it trends among decks.
     */
    val topics: List<Tag>
        get() = (
            listOfNotNull(topic) + recentTopics + trendingTopics + posts.flatMap { p -> p.tags.map { it.tag } }
            ).distinct()

    /** Nothing here and nothing further: a page the filters emptied still has a cursor to follow. */
    val isEmpty: Boolean get() = hasLoaded && !isLoading && posts.isEmpty() && error == null && nextCursor == null
}

/** What the Community screens ask their platform to do. */
sealed interface CommunityEffect {
    data class OpenThread(val uri: PubkyUri) : CommunityEffect
    data class OpenProfile(val pubky: String) : CommunityEffect

    /** [pubky] has no Loopky profile: ask whether to open [url], their pubky.app profile. */
    data class OfferPubkyAppProfile(val pubky: String, val url: String) : CommunityEffect
    data class OpenDeck(val authorPubky: String, val deckId: String) : CommunityEffect

    /** "Make this deck" on [request]: the Anki + AI import, answering it. */
    data class MakeDeck(val request: PubkyUri) : CommunityEffect
    data object LoadFailed : CommunityEffect
    data class ActionFailed(val reason: ErrorReason) : CommunityEffect

    /** The reader's delete went through. */
    data object PostDeleted : CommunityEffect

    /** The open thread's root was deleted: the thread screen closes. */
    data object ThreadGone : CommunityEffect
}
