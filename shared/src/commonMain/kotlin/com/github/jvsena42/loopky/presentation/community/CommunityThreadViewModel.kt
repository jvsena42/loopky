package com.github.jvsena42.loopky.presentation.community

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jvsena42.loopky.data.homegate.PubkyEnvironment
import com.github.jvsena42.loopky.data.pubky.toErrorReason
import com.github.jvsena42.loopky.data.repository.CommunityChange
import com.github.jvsena42.loopky.data.repository.CommunityRepository
import com.github.jvsena42.loopky.data.repository.DeckRepository
import com.github.jvsena42.loopky.domain.model.CommunityLimits
import com.github.jvsena42.loopky.domain.model.CommunityPost
import com.github.jvsena42.loopky.domain.model.Deck
import com.github.jvsena42.loopky.domain.model.ErrorReason
import com.github.jvsena42.loopky.domain.model.HiddenAccountException
import com.github.jvsena42.loopky.domain.model.PubkyUri
import com.github.jvsena42.loopky.domain.model.Tag
import com.github.jvsena42.loopky.domain.model.ThreadNode
import com.github.jvsena42.loopky.presentation.importflow.RequestReplyPrompt
import com.github.jvsena42.loopky.util.runSuspendCatching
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
 * One post and its replies. The tree is flattened into [ThreadRow]s for the screens, which indent
 * by depth; a reply at the last level whose own replies were not read links to a thread of its own.
 *
 * A deck request in the Community can be answered from here with one of the reader's own decks,
 * for a deck made outside the app; the reply is previewed before it is posted.
 */
@Suppress("TooManyFunctions")
class CommunityThreadViewModel(
    private val uri: PubkyUri,
    private val communityRepository: CommunityRepository,
    private val deckRepository: DeckRepository,
    environment: PubkyEnvironment,
) : ViewModel() {
    private val _state = MutableStateFlow<CommunityThreadUiState>(CommunityThreadUiState.Loading)
    val state: StateFlow<CommunityThreadUiState> = _state.asStateFlow()

    private val _effects = MutableSharedFlow<CommunityEffect>(extraBufferCapacity = 4)
    val effects: SharedFlow<CommunityEffect> = _effects.asSharedFlow()

    private val actions = CommunityPostActions(communityRepository, environment, viewModelScope, _effects)
    private val decks = DeckLinkPreviews(deckRepository, viewModelScope)

    /** Linked decks, by [deckLinkKey]; filled as their cards are drawn. */
    val deckPreviews: StateFlow<Map<String, DeckLinkPreview>> = decks.previews
    private var loadJob: Job? = null

    init {
        load()
        viewModelScope.launch { communityRepository.changes.collect(::apply) }
    }

    fun onRetry() {
        _state.update { CommunityThreadUiState.Loading }
        load()
    }

    fun onRefresh() {
        _state.update { (it as? CommunityThreadUiState.Content)?.copy(isRefreshing = true) ?: it }
        decks.refresh()
        load()
    }

    private fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            communityRepository.thread(uri)
                .onSuccess { root ->
                    _state.update { current ->
                        val previous = current as? CommunityThreadUiState.Content
                        CommunityThreadUiState.Content(
                            root = root,
                            deckPicker = previous?.deckPicker,
                            deckAnswer = previous?.deckAnswer,
                        )
                    }
                }
                .onFailure { err ->
                    _state.update { current ->
                        if (current is CommunityThreadUiState.Content) {
                            current.copy(isRefreshing = false)
                        } else if (err is HiddenAccountException) {
                            CommunityThreadUiState.Hidden
                        } else {
                            CommunityThreadUiState.Error(err.toErrorReason())
                        }
                    }
                }
        }
    }

    fun onOpenSubthread(post: CommunityPost) {
        _effects.tryEmit(CommunityEffect.OpenThread(post.uri))
    }

    fun onAuthorClick(pubky: String) = actions.openAuthor(pubky)

    fun onDeckLinkShown(authorPubky: String, deckId: String) = decks.request(authorPubky, deckId)

    fun onDeckClick(authorPubky: String, deckId: String) {
        _effects.tryEmit(CommunityEffect.OpenDeck(authorPubky, deckId))
    }

    fun onMakeDeck() {
        val root = content()?.root?.post ?: return
        if (root.isAnswerableRequest) _effects.tryEmit(CommunityEffect.MakeDeck(root.uri))
    }

    /** For Swift: a `Tag` handed back across the bridge arrives as an unreadable object. */
    fun onToggleTagLabel(post: CommunityPost, label: String) = onToggleTag(post, Tag(label))

    fun onToggleTag(post: CommunityPost, tag: Tag) = actions.toggleTag(post, tag, ::update)

    fun onAddTag(post: CommunityPost, raw: String) = actions.addTag(post, raw, ::update)

    fun onDelete(post: CommunityPost) = actions.delete(post)

    /** A report from this thread blocked [pubky]. */
    fun onAuthorBlocked(pubky: String) = communityRepository.accountBlocked(pubky)

    /** "Answer with one of your decks": the reader's own decks to pick from. */
    fun onAnswerWithDeck() {
        val content = content() ?: return
        if (!content.root.post.isAnswerableRequest) return
        _state.update { (it as? CommunityThreadUiState.Content)?.copy(deckPicker = DeckPicker(isLoading = true)) ?: it }
        viewModelScope.launch {
            val decks = runSuspendCatching { deckRepository.listOwned() }
            _state.update { s ->
                val c = s as? CommunityThreadUiState.Content ?: return@update s
                if (c.deckPicker == null) return@update c
                c.copy(
                    deckPicker = decks.fold(
                        onSuccess = { DeckPicker(decks = it.sortedByDescending { d -> d.updatedAt }) },
                        onFailure = { DeckPicker(error = it.toErrorReason()) },
                    ),
                )
            }
        }
    }

    fun onDeckPickerDismiss() {
        _state.update { (it as? CommunityThreadUiState.Content)?.copy(deckPicker = null) ?: it }
    }

    /** Picked: show the reply exactly as it will be posted before anything is written. */
    fun onDeckPicked(deck: Deck) {
        _state.update { s ->
            val c = s as? CommunityThreadUiState.Content ?: return@update s
            c.copy(deckPicker = null, deckAnswer = RequestReplyPrompt(c.root.post.uri, deck.title, deck.webUrl))
        }
    }

    fun onDeckAnswerDismiss() {
        _state.update { s ->
            val c = s as? CommunityThreadUiState.Content ?: return@update s
            if (c.deckAnswer?.isPosting == true) c else c.copy(deckAnswer = null)
        }
    }

    /** [lead] is the platform's localized line, the same one the import flow's reply uses. */
    fun onDeckAnswerConfirm(lead: String) {
        var prompt: RequestReplyPrompt? = null
        _state.update { s ->
            val c = s as? CommunityThreadUiState.Content ?: return@update s
            val open = c.deckAnswer?.takeIf { !it.isPosting } ?: return@update s
            prompt = open
            c.copy(deckAnswer = open.copy(isPosting = true))
        }
        val taken = prompt ?: return
        viewModelScope.launch {
            communityRepository.reply(taken.request, RequestReplyPrompt.compose(lead, taken.deckUrl))
                .onSuccess {
                    _state.update { (it as? CommunityThreadUiState.Content)?.copy(deckAnswer = null) ?: it }
                }
                .onFailure { err ->
                    _state.update { s ->
                        (s as? CommunityThreadUiState.Content)?.copy(deckAnswer = taken) ?: s
                    }
                    _effects.emit(CommunityEffect.ActionFailed(err.toErrorReason()))
                }
        }
    }

    private fun content(): CommunityThreadUiState.Content? = _state.value as? CommunityThreadUiState.Content

    private fun replace(post: CommunityPost) = update(post.uri) { post }

    private fun update(target: PubkyUri, change: (CommunityPost) -> CommunityPost) =
        updateTree { it.map { node -> if (node.uri == target) change(node) else node } }

    private fun updateTree(transform: (ThreadNode) -> ThreadNode?) {
        _state.update { s ->
            val c = s as? CommunityThreadUiState.Content ?: return@update s
            c.copy(root = transform(c.root) ?: c.root)
        }
    }

    private fun apply(change: CommunityChange) {
        when (change) {
            is CommunityChange.Edited -> replace(change.post)
            is CommunityChange.Replied -> updateTree { it.withReply(change.parent, change.reply) }
            is CommunityChange.Deleted -> {
                if (change.uri == uri) {
                    _effects.tryEmit(CommunityEffect.ThreadGone)
                    return
                }
                updateTree { it.without(change.uri) }
            }
            is CommunityChange.Blocked -> {
                val root = content()?.root ?: return
                if (root.post.authorPubky == change.pubky) {
                    _state.update { CommunityThreadUiState.Hidden }
                } else {
                    updateTree { it.withoutAuthor(change.pubky) }
                }
            }
            is CommunityChange.Published -> Unit
        }
    }
}

sealed interface CommunityThreadUiState {
    data object Loading : CommunityThreadUiState

    /** The post's author is blocked, flagged or reported: nothing of theirs is shown. */
    data object Hidden : CommunityThreadUiState
    data class Error(val reason: ErrorReason) : CommunityThreadUiState
    data class Content(
        val root: ThreadNode,
        val isRefreshing: Boolean = false,
        /** Open while the reader picks a deck to answer the request with. */
        val deckPicker: DeckPicker? = null,
        /** The reply's preview, once a deck is picked. */
        val deckAnswer: RequestReplyPrompt? = null,
    ) : CommunityThreadUiState {
        val rows: List<ThreadRow> get() = root.flatten()
    }
}

data class DeckPicker(
    val isLoading: Boolean = false,
    val decks: List<Deck> = emptyList(),
    val error: ErrorReason? = null,
)

/** One line of a thread as drawn: the post, how far in, and whether its replies are elsewhere. */
data class ThreadRow(
    val post: CommunityPost,
    val depth: Int,
    val hasMoreBelow: Boolean,
)

internal fun ThreadNode.flatten(): List<ThreadRow> =
    listOf(ThreadRow(post, depth, hasMoreBelow)) + replies.flatMap { it.flatten() }

private fun ThreadNode.map(transform: (CommunityPost) -> CommunityPost): ThreadNode =
    copy(post = transform(post), replies = replies.map { it.map(transform) })

/** Appends [reply] under [parent], or marks a last-level node as having more below. */
internal fun ThreadNode.withReply(parent: PubkyUri, reply: CommunityPost): ThreadNode {
    if (post.uri == parent) {
        val bumped = post.copy(replyCount = post.replyCount + 1)
        if (depth >= CommunityLimits.MAX_THREAD_DEPTH) return copy(post = bumped, hasMoreBelow = true)
        val node = ThreadNode(reply, depth + 1, replies = emptyList(), hasMoreBelow = false)
        return copy(post = bumped, replies = replies.filterNot { it.post.uri == reply.uri } + node)
    }
    return copy(replies = replies.map { it.withReply(parent, reply) })
}

/** Drops the reply at [target]; one with replies of its own stays, emptied, as the indexer keeps it. */
/** Drops [pubky]'s replies, and every reply under them, from the tree. */
internal fun ThreadNode.withoutAuthor(pubky: String): ThreadNode = copy(
    replies = replies.filterNot { it.post.authorPubky == pubky }.map { it.withoutAuthor(pubky) },
)

internal fun ThreadNode.without(target: PubkyUri): ThreadNode {
    val kept = replies.mapNotNull { child ->
        when {
            child.post.uri != target -> child.without(target)
            child.replies.isEmpty() && !child.hasMoreBelow -> null
            else -> child.copy(post = child.post.copy(content = "", isDeleted = true))
        }
    }
    // A reply gone for good leaves its parent's count; a placeholder still counts, as on the indexer.
    val removed = replies.size - kept.size
    return copy(post = post.copy(replyCount = (post.replyCount - removed).coerceAtLeast(0)), replies = kept)
}
