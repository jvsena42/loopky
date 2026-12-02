package com.github.jvsena42.loopky.presentation.community

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jvsena42.loopky.data.pubky.toErrorReason
import com.github.jvsena42.loopky.data.repository.CommunityRepository
import com.github.jvsena42.loopky.data.repository.TagRepository
import com.github.jvsena42.loopky.domain.model.CommunityLimits
import com.github.jvsena42.loopky.domain.model.CommunityPost
import com.github.jvsena42.loopky.domain.model.ErrorReason
import com.github.jvsena42.loopky.domain.model.PubkyUri
import com.github.jvsena42.loopky.domain.model.ReservedTags
import com.github.jvsena42.loopky.domain.model.SignInLinks
import com.github.jvsena42.loopky.domain.model.Tag
import com.github.jvsena42.loopky.domain.model.TagLabels
import com.github.jvsena42.loopky.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The sheet that writes a new Community post, a reply, or an edit of the reader's own post. Topics
 * are offered only on a new post: a reply never enters the feed, and an edit keeps its labels.
 */
class CommunityComposerViewModel(
    private val communityRepository: CommunityRepository,
    private val tagRepository: TagRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(CommunityComposerUiState())
    val state: StateFlow<CommunityComposerUiState> = _state.asStateFlow()

    private var suggestionsLoaded = false

    /**
     * A fresh sheet. The ViewModel outlives a dismissed sheet, so every opening starts here; one
     * still posting is left alone, or its result would land on a sheet that no longer asked.
     */
    fun start(mode: ComposerMode, topic: Tag? = null) {
        if (_state.value.isPosting) return
        _state.update {
            CommunityComposerUiState(
                mode = mode,
                text = (mode as? ComposerMode.Edit)?.post?.content.orEmpty(),
                topics = listOfNotNull(topic.takeIf { mode is ComposerMode.NewPost }),
                suggestions = it.suggestions,
            )
        }
        if (mode is ComposerMode.NewPost && !suggestionsLoaded) loadSuggestions()
    }

    /** For Swift: a `Tag` handed back across the bridge arrives as an unreadable object. */
    fun startWithTopicLabel(mode: ComposerMode, label: String?) = start(mode, label?.let(::Tag))

    private fun loadSuggestions() {
        suggestionsLoaded = true
        viewModelScope.launch {
            tagRepository.trendingDeckTags()
                .onSuccess { tags -> _state.update { it.copy(suggestions = tags) } }
                .onFailure {
                    suggestionsLoaded = false
                    Log.w(TAG, "suggestions: FAILED — ${it.message}")
                }
        }
    }

    fun onTextChange(text: String) {
        _state.update { if (it.isPosting || it.isSent) it else it.copy(text = text, error = null) }
    }

    /** For Swift: a `Tag` handed back across the bridge arrives as an unreadable object. */
    fun onToggleTopicLabel(label: String) = onToggleTopic(Tag(label))

    fun onToggleTopic(topic: Tag) {
        _state.update { s ->
            when {
                topic in s.topics -> s.copy(topics = s.topics - topic)
                s.topics.size >= CommunityLimits.MAX_TOPICS -> s
                else -> s.copy(topics = s.topics + topic)
            }
        }
    }

    /** A comma adds the tags typed before it, as pubky.app's tag field does; the rest stays to type. */
    fun onTopicInputChange(text: String) {
        val last = text.indexOfLast { TAG_SEPARATORS.matches(it.toString()) }
        if (last < 0) {
            _state.update { it.copy(topicInput = text, topicError = refusal(text).takeIf { e -> e == TopicInputError.TooLong }) }
        } else {
            addTopics(text.substring(0, last), tail = text.substring(last + 1).trimStart())
        }
    }

    /** Every comma-separated tag in the field, folded; a reserved, over-long or surplus one stays there. */
    fun onAddTopicInput() {
        addTopics(_state.value.topicInput, tail = "")
    }

    private fun addTopics(raw: String, tail: String) {
        _state.update { s ->
            var topics = s.topics
            val refused = mutableListOf<String>()
            var error: TopicInputError? = null
            raw.split(TAG_SEPARATORS).map { it.trim().removePrefix("#") }.filter { it.isNotEmpty() }.forEach { part ->
                val label = TagLabels.normalize(part)
                val reason = when {
                    label == null -> refusal(part)
                    Tag(label) in topics -> null
                    topics.size >= CommunityLimits.MAX_TOPICS -> TopicInputError.TooMany
                    else -> {
                        topics = topics + Tag(label)
                        null
                    }
                }
                if (reason != null) {
                    refused += part
                    error = error ?: reason
                }
            }
            s.copy(
                topics = topics,
                topicInput = (refused + listOfNotNull(tail.ifEmpty { null })).joinToString(", "),
                topicError = error,
            )
        }
    }

    /** Why [raw] cannot be a tag, or null when it can, or folds to nothing and is just dropped. */
    private fun refusal(raw: String): TopicInputError? {
        val folded = TagLabels.fold(raw.trim().removePrefix("#"))
        return when {
            folded.isEmpty() -> null
            TagLabels.lengthOf(folded) > TagLabels.MAX_LENGTH -> TopicInputError.TooLong
            ReservedTags.isReserved(folded) -> TopicInputError.Reserved
            else -> null
        }
    }

    fun onSubmit() {
        val current = _state.value
        if (!current.canSubmit) return
        _state.update { it.copy(isPosting = true, error = null) }
        viewModelScope.launch {
            val result = when (val mode = current.mode) {
                ComposerMode.NewPost -> communityRepository.publish(current.text, current.topics)
                is ComposerMode.Reply -> communityRepository.reply(mode.parent, current.text)
                is ComposerMode.Edit -> communityRepository.edit(mode.post, current.text)
            }
            result
                .onSuccess { _state.update { it.copy(isPosting = false, isSent = true) } }
                .onFailure { err -> _state.update { it.copy(isPosting = false, error = err.toErrorReason()) } }
        }
    }

    private companion object {
        const val TAG = "Loopky/CommunityComposerVM"
        val TAG_SEPARATORS = Regex("[,，、\n]")
    }
}

sealed interface ComposerMode {
    data object NewPost : ComposerMode
    data class Reply(val parent: PubkyUri) : ComposerMode
    data class Edit(val post: CommunityPost) : ComposerMode
}

data class CommunityComposerUiState(
    val mode: ComposerMode = ComposerMode.NewPost,
    val text: String = "",
    val topics: List<Tag> = emptyList(),
    val topicInput: String = "",
    /** Why the last tag typed was not added; it stays in the field to fix. */
    val topicError: TopicInputError? = null,
    val suggestions: List<Tag> = emptyList(),
    val isPosting: Boolean = false,
    /** Written: the host closes the sheet. */
    val isSent: Boolean = false,
    val error: ErrorReason? = null,
) {
    val length: Int get() = text.trim().length
    val isTooLong: Boolean get() = length > CommunityLimits.MAX_POST_LENGTH

    /** A pasted sign-in link is refused: posting one would hand the reader's session to anyone. */
    val hasSignInLink: Boolean get() = SignInLinks.isIn(text)
    val showsTopics: Boolean get() = mode is ComposerMode.NewPost
    val canAddTopic: Boolean get() = topics.size < CommunityLimits.MAX_TOPICS
    val isUnchanged: Boolean get() = (mode as? ComposerMode.Edit)?.post?.content?.trim() == text.trim()

    /** Discover's topics not yet picked, as chips under the field. */
    val suggestedTopics: List<Tag> get() = suggestions.filterNot { it in topics }

    val canSubmit: Boolean
        get() = !isPosting && !isSent && CommunityLimits.isValidText(text) && !isUnchanged
}

enum class TopicInputError { TooLong, Reserved, TooMany }
