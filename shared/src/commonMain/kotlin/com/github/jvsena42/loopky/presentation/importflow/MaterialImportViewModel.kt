package com.github.jvsena42.loopky.presentation.importflow

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jvsena42.loopky.data.anki.BulkNote
import com.github.jvsena42.loopky.data.repository.CardDraftingRepository
import com.github.jvsena42.loopky.data.repository.DraftingEvent
import com.github.jvsena42.loopky.data.repository.ImportRepository
import com.github.jvsena42.loopky.domain.model.AgentPrompt
import com.github.jvsena42.loopky.domain.model.StudyMaterial
import com.github.jvsena42.loopky.platform.OnDeviceModelError
import com.github.jvsena42.loopky.platform.OnDeviceModelException
import com.github.jvsena42.loopky.platform.OnDeviceModelStatus
import com.github.jvsena42.loopky.util.Log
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
 * Cards from the user's own material, written on the device.
 *
 * The cards go to the swipe queue, never straight to the commit screen: a published deck is public
 * and a small model gets facts wrong, so each one is seen before it leaves the phone.
 */
class MaterialImportViewModel(
    private val cardDrafting: CardDraftingRepository,
    private val importRepository: ImportRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(MaterialImportUiState())
    val state: StateFlow<MaterialImportUiState> = _state.asStateFlow()

    private val _effects = MutableSharedFlow<MaterialImportEffect>(extraBufferCapacity = 4)
    val effects: SharedFlow<MaterialImportEffect> = _effects.asSharedFlow()

    private var work: Job? = null

    init {
        refreshModelStatus()
    }

    /** Also for a return to the screen: the system may have finished its own download since. */
    fun refreshModelStatus() {
        viewModelScope.launch {
            val status = cardDrafting.status()
            _state.update { if (it.downloadPercent != null) it else it.copy(modelStatus = status) }
        }
    }

    fun onTextChanged(text: String) {
        _state.update {
            it.copy(text = text, error = null, skipped = null, sourceName = it.sourceName.takeIf { text.isNotBlank() })
        }
    }

    /** A platform picker handed over a file or a photo, and is getting the words out of it. */
    fun onReadStarted() {
        if (_state.value.isBusy) return
        _state.update { it.copy(isReading = true, error = null, skipped = null) }
    }

    /**
     * Adds to what is there, so several photos of one chapter make one deck. [fileName] is null
     * for a photo just taken, which has no name worth a deck title.
     */
    fun onTextRead(text: String, fileName: String?) {
        // A stopped read still finishes on the platform's side. Its text is no longer wanted.
        if (!_state.value.isReading) return
        if (text.isBlank()) return onReadFailed(MaterialImportError.NoText)
        _state.update {
            val added = StudyMaterial.unixLines(text.take(KEPT_CHARS)).trim()
            val joined = listOf(it.text.trim(), added).filter(String::isNotEmpty).joinToString("\n\n")
            it.copy(text = joined.take(KEPT_CHARS), isReading = false, sourceName = it.sourceName ?: fileName)
        }
    }

    fun onReadFailed(reason: MaterialImportError) {
        if (!_state.value.isReading) return
        _state.update { it.copy(isReading = false, error = reason) }
    }

    fun onDownloadModel() {
        if (_state.value.isBusy) return
        _state.update { it.copy(downloadPercent = 0, error = null) }
        work = viewModelScope.launch {
            runSuspendCatching {
                cardDrafting.download().collect { percent -> _state.update { it.copy(downloadPercent = percent) } }
            }.onFailure { err ->
                Log.e(TAG, "model download: FAILED — ${err.message}", err)
                _state.update { it.copy(error = MaterialImportError.DownloadFailed) }
            }
            val status = cardDrafting.status()
            _state.update { it.copy(downloadPercent = null, modelStatus = status) }
        }
    }

    fun onCreateCards() {
        val current = _state.value
        if (!current.canCreate) return
        _state.update { it.copy(progress = DraftingProgress(), error = null, skipped = null) }
        work = viewModelScope.launch {
            val events = current.agentRequest?.let(cardDrafting::draftTopic) ?: cardDrafting.draft(current.text.trim())
            runSuspendCatching { events.collect(::onDrafting) }
                .onFailure { err ->
                    Log.e(TAG, "draft: FAILED — ${err.message}", err)
                    val reason = (err as? OnDeviceModelException)?.reason ?: OnDeviceModelError.Unknown
                    _state.update { it.copy(progress = null, error = reason.toMaterialError()) }
                }
        }
    }

    private suspend fun onDrafting(event: DraftingEvent) {
        when (event) {
            is DraftingEvent.Progress -> _state.update {
                it.copy(progress = DraftingProgress(event.section, event.sections, event.cards))
            }
            is DraftingEvent.Done -> onDrafted(event)
        }
    }

    private suspend fun onDrafted(done: DraftingEvent.Done) {
        if (done.cards.isEmpty()) {
            _state.update { it.copy(progress = null, error = MaterialImportError.NoCards) }
            return
        }
        importRepository.parseBulkNotes(
            notes = done.cards.map { BulkNote(front = it.front, back = it.back) },
            suggestedTitle = _state.value.sourceName?.let(::titleFromFileName),
        ).getOrThrow()
        if (done.skippedSections == 0) {
            _state.update { it.copy(progress = null) }
            _effects.emit(MaterialImportEffect.NavigateReview)
        } else {
            val skipped = SkippedMaterial(done.cards.size, done.skippedSections, done.sections)
            _state.update { it.copy(progress = null, skipped = skipped) }
        }
    }

    /** Continues to the review after the reader was told part of the material produced nothing. */
    fun onReviewAnyway() {
        _state.value.skipped ?: return
        viewModelScope.launch { _effects.emit(MaterialImportEffect.NavigateReview) }
    }

    fun onStop() {
        work?.cancel()
        _state.update { it.copy(progress = null, downloadPercent = null, isReading = false) }
    }

    fun onCancelClick() {
        work?.cancel()
        importRepository.clear()
        viewModelScope.launch { _effects.emit(MaterialImportEffect.NavigateBack) }
    }

    private companion object {
        const val TAG = "Loopky/MaterialImportVM"

        /** A text field given a 20 MB file runs out of memory. One past the cap, so the screen still says so. */
        const val KEPT_CHARS = StudyMaterial.MAX_CHARS + 1
    }
}

private fun OnDeviceModelError.toMaterialError(): MaterialImportError = when (this) {
    OnDeviceModelError.LanguageUnsupported -> MaterialImportError.LanguageUnsupported
    OnDeviceModelError.Refused -> MaterialImportError.Refused
    OnDeviceModelError.Busy -> MaterialImportError.Busy
    OnDeviceModelError.QuotaReached -> MaterialImportError.QuotaReached
    OnDeviceModelError.Unavailable -> MaterialImportError.ModelUnavailable
    OnDeviceModelError.TooLong, OnDeviceModelError.Unknown -> MaterialImportError.Failed
}

data class MaterialImportUiState(
    val text: String = "",
    /** Null until the first check answers. */
    val modelStatus: OnDeviceModelStatus? = null,
    val downloadPercent: Int? = null,
    val isReading: Boolean = false,
    /** The first file read, which names the deck. */
    val sourceName: String? = null,
    val progress: DraftingProgress? = null,
    val skipped: SkippedMaterial? = null,
    val error: MaterialImportError? = null,
) {
    val isBusy: Boolean get() = progress != null || downloadPercent != null || isReading
    val needsDownload: Boolean get() = modelStatus == OnDeviceModelStatus.Downloadable && downloadPercent == null
    val isSystemDownloading: Boolean get() = modelStatus == OnDeviceModelStatus.Downloading && downloadPercent == null
    val isModelUnavailable: Boolean get() = modelStatus == OnDeviceModelStatus.Unavailable
    val canCreate: Boolean
        get() = modelStatus == OnDeviceModelStatus.Ready && text.isNotBlank() && !isBusy &&
            (!isAgentPrompt || agentRequest != null)

    /**
     * The prompt for an AI app, which sits beside this screen, pasted as if it were notes. As notes
     * it would give cards about installing the CLI, so the request inside it is drafted instead.
     */
    val isAgentPrompt: Boolean get() = AgentPrompt.isIn(text)
    val agentRequest: String? get() = if (isAgentPrompt) AgentPrompt.requestIn(text) else null

    /** Past the cap only the beginning is read, which the screen says rather than hides. */
    val isOverLimit: Boolean get() = text.length > StudyMaterial.MAX_CHARS
    val maxChars: Int get() = StudyMaterial.MAX_CHARS
}

/** [section] is 0 before the first one starts. */
data class DraftingProgress(val section: Int = 0, val sections: Int = 0, val cards: Int = 0)

data class SkippedMaterial(val cards: Int, val skippedSections: Int, val sections: Int)

enum class MaterialImportError {
    Unreadable,
    TooLarge,

    /** The file opened and held no words: a picture of a landscape, or a silent recording. */
    NoText,
    ModelUnavailable,
    DownloadFailed,
    LanguageUnsupported,
    Refused,
    Busy,
    QuotaReached,

    /** The model answered, and nothing in the answer was a card. */
    NoCards,
    Failed,
}

sealed interface MaterialImportEffect {
    data object NavigateReview : MaterialImportEffect
    data object NavigateBack : MaterialImportEffect
}
