package com.github.jvsena42.loopky.presentation.community

import com.github.jvsena42.loopky.data.pubky.toErrorReason
import com.github.jvsena42.loopky.data.repository.DeckRepository
import com.github.jvsena42.loopky.domain.model.ErrorReason
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What a deck card in a post shows for one linked deck. */
sealed interface DeckLinkPreview {
    data object Loading : DeckLinkPreview

    data class Ready(val title: String, val coverEmoji: String?, val cardCount: Int) : DeckLinkPreview

    /** The homeserver answered that there is no such deck, so the card opens nothing. */
    data object Deleted : DeckLinkPreview

    /** The read failed, which says nothing about the deck: the card still opens the link, without a title. */
    data object Unavailable : DeckLinkPreview
}

/** How [DeckLinkPreviews] keys a linked deck, so a screen can look its preview up. */
fun deckLinkKey(authorPubky: String, deckId: String): String = "$authorPubky/$deckId"

/**
 * The decks a screen's posts link to, each fetched once, the first time a card for it is drawn.
 * Keyed by [deckLinkKey], so the same deck linked from two posts is one read.
 */
internal class DeckLinkPreviews(
    private val deckRepository: DeckRepository,
    private val scope: CoroutineScope,
) {
    private val _previews = MutableStateFlow<Map<String, DeckLinkPreview>>(emptyMap())
    val previews: StateFlow<Map<String, DeckLinkPreview>> = _previews.asStateFlow()

    fun request(authorPubky: String, deckId: String) {
        val key = deckLinkKey(authorPubky, deckId)
        var claimed = false
        _previews.update { current ->
            if (key in current) {
                current
            } else {
                claimed = true
                current + (key to DeckLinkPreview.Loading)
            }
        }
        if (claimed) read(authorPubky, deckId)
    }

    /**
     * Reads every known deck again, keeping what each card shows until its answer arrives: a deck
     * can be deleted, or a failed read recover, while the screen stays alive.
     */
    fun refresh() {
        _previews.value.keys.forEach { key -> read(key.substringBefore('/'), key.substringAfter('/')) }
    }

    private fun read(authorPubky: String, deckId: String) {
        scope.launch {
            val preview = deckRepository.fetchRemote(authorPubky, deckId).fold(
                onSuccess = { DeckLinkPreview.Ready(it.title, it.coverEmoji, it.cardCount) },
                onFailure = {
                    if (it.toErrorReason() == ErrorReason.NotFound) DeckLinkPreview.Deleted else DeckLinkPreview.Unavailable
                },
            )
            _previews.update { it + (deckLinkKey(authorPubky, deckId) to preview) }
        }
    }
}
