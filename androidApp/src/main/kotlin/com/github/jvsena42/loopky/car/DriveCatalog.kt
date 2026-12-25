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
    private const val PRESS_PREFIX = "press/"

    fun idOf(choice: DriveChoice): String = when (choice) {
        DriveChoice.Everything -> EVERYTHING
        DriveChoice.Tutorial -> TUTORIAL
        is DriveChoice.SingleDeck -> DECK_PREFIX + choice.deckId
    }

    /** A line of the Help tab. A car has no row that is only read, so choosing one plays the guide. */
    fun idOfPress(index: Int): String = PRESS_PREFIX + index

    fun choiceOf(mediaId: String): DriveChoice? = when {
        mediaId == EVERYTHING -> DriveChoice.Everything
        mediaId == TUTORIAL || mediaId.startsWith(PRESS_PREFIX) -> DriveChoice.Tutorial
        mediaId.startsWith(DECK_PREFIX) && mediaId.length > DECK_PREFIX.length ->
            DriveChoice.SingleDeck(mediaId.removePrefix(DECK_PREFIX))
        else -> null
    }
}
