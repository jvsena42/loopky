package com.github.jvsena42.loopky.car

import com.github.jvsena42.loopky.presentation.drive.DriveChoice

/** The ids a car sees, and the [DriveChoice] each playable one stands for. */
object DriveCatalog {
    const val ROOT = "root"
    const val TAB_STUDY = "tab/study"
    const val TAB_HELP = "tab/help"

    private const val EVERYTHING = "everything"
    private const val TUTORIAL = "tutorial"
    private const val DECK_PREFIX = "deck/"

    fun idOf(choice: DriveChoice): String = when (choice) {
        DriveChoice.Everything -> EVERYTHING
        DriveChoice.Tutorial -> TUTORIAL
        is DriveChoice.SingleDeck -> DECK_PREFIX + choice.deckId
    }

    fun choiceOf(mediaId: String): DriveChoice? = when {
        mediaId == EVERYTHING -> DriveChoice.Everything
        mediaId == TUTORIAL -> DriveChoice.Tutorial
        mediaId.startsWith(DECK_PREFIX) && mediaId.length > DECK_PREFIX.length ->
            DriveChoice.SingleDeck(mediaId.removePrefix(DECK_PREFIX))
        else -> null
    }
}
