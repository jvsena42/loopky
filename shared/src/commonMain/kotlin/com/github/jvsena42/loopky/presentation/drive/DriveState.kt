package com.github.jvsena42.loopky.presentation.drive

import com.github.jvsena42.loopky.domain.model.ErrorReason
import com.github.jvsena42.loopky.domain.model.SrsGrade

/** What a drive session can be asked to play. */
sealed interface DriveChoice {
    /** Every due and new card, across the decks that can be read aloud. */
    data object Everything : DriveChoice
    data class SingleDeck(val deckId: String) : DriveChoice

    /** The spoken guide to the media buttons, on its own. */
    data object Tutorial : DriveChoice
}

enum class DriveMode {
    Idle,
    Loading,
    Tutorial,

    /** The prompt is being read, or the driver is thinking. Next hears the answer. */
    Question,

    /** The answer is being read, or a grade is awaited. Next and Previous grade. */
    Answer,
    Finished,

    /** Nothing in the chosen decks is due, or none of it can be read aloud. */
    NothingDue,
    SignedOut,

    /** The phone has no voice for any of the chosen decks' languages. */
    VoiceMissing,
    Failed,
}

data class DriveState(
    val mode: DriveMode = DriveMode.Idle,
    val isPlaying: Boolean = false,
    /** Of the card being read; blank before the first one. */
    val deckTitle: String = "",
    /** Of the same card's deck. */
    val cover: DriveCover? = null,
    val position: Int = 0,
    val total: Int = 0,
    val reviewed: Int = 0,
    val error: ErrorReason? = null,
)

/**
 * Everything Loopky says in its own words rather than a card's. Supplied by the platform, which
 * holds the translations, along with the language they are in.
 */
data class DriveScript(
    val languageTag: String,
    val tutorial: String,
    val gradeNames: Map<SrsGrade, String>,
    /** Said only when the cards take long enough to arrive that silence would worry the driver. */
    val loading: String,
    val finished: (reviewed: Int) -> String,
    /** Said when a session cannot run, because a driver will not read the reason off the screen. */
    val problems: Map<DriveMode, String>,
)
