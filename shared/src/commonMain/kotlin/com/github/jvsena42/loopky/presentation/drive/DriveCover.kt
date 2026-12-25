package com.github.jvsena42.loopky.presentation.drive

import com.github.jvsena42.loopky.domain.model.Deck
import com.github.jvsena42.loopky.domain.model.MediaRef

/** What to picture a deck by in the car: its image, or the emoji under it until that loads. */
data class DriveCover(
    val deckId: String,
    /** The deck's own author, whose homeserver holds the image of a followed deck. */
    val authorPubky: String,
    val image: MediaRef.Image?,
    val emoji: String?,
)

/** Null for a deck with neither. */
internal fun Deck.driveCover(): DriveCover? {
    val emoji = coverEmoji?.trim()?.ifEmpty { null }
    if (coverImageRef == null && emoji == null) return null
    return DriveCover(id, authorPubky, coverImageRef, emoji)
}
