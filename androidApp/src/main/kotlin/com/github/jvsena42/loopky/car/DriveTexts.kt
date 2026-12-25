package com.github.jvsena42.loopky.car

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.github.jvsena42.loopky.R
import com.github.jvsena42.loopky.domain.model.SrsGrade
import com.github.jvsena42.loopky.presentation.drive.DriveChoice
import com.github.jvsena42.loopky.presentation.drive.DriveDeck
import com.github.jvsena42.loopky.presentation.drive.DriveMode
import com.github.jvsena42.loopky.presentation.drive.DriveScript
import com.github.jvsena42.loopky.presentation.drive.DriveState

/** Everything the car shows or says in the app's language. */
class DriveTexts(private val context: Context) {

    val studyTab: String get() = context.getString(R.string.drive_tab_study)
    val helpTab: String get() = context.getString(R.string.drive_tab_help)
    val hard: String get() = context.getString(R.string.srs_grade_hard)
    val signedOut: String get() = context.getString(R.string.drive_signed_out)
    val failed: String get() = context.getString(R.string.drive_failed)
    val noDecks: String get() = context.getString(R.string.drive_no_decks)

    fun script(): DriveScript = DriveScript(
        languageTag = context.getString(R.string.drive_voice_language),
        tutorial = context.getString(R.string.drive_tutorial_spoken),
        gradeNames = mapOf(
            SrsGrade.Again to context.getString(R.string.srs_grade_again),
            SrsGrade.Hard to context.getString(R.string.srs_grade_hard),
            SrsGrade.Good to context.getString(R.string.srs_grade_good),
            SrsGrade.Easy to context.getString(R.string.srs_grade_easy),
        ),
        loading = context.getString(R.string.drive_loading),
        finished = { reviewed ->
            listOfNotNull(
                context.getString(R.string.drive_finished),
                context.resources.getQuantityString(R.plurals.cards_reviewed, reviewed, reviewed)
                    .takeIf { reviewed > 0 },
            ).joinToString(" ")
        },
        problems = listOf(
            DriveMode.NothingDue,
            DriveMode.SignedOut,
            DriveMode.VoiceMissing,
            DriveMode.Failed,
        ).associateWith { requireNotNull(problemOf(it)) },
    )

    fun titleOf(choice: DriveChoice): String = when (choice) {
        DriveChoice.Tutorial -> context.getString(R.string.drive_tutorial_title)
        DriveChoice.Everything, is DriveChoice.SingleDeck -> context.getString(R.string.drive_everything)
    }

    fun statusOf(state: DriveState): String? = when (state.mode) {
        DriveMode.Question -> context.getString(R.string.drive_question, state.position, state.total)
        DriveMode.Answer -> context.getString(R.string.drive_answer, state.position, state.total)
        DriveMode.Loading -> context.getString(R.string.drive_loading)
        DriveMode.Finished -> context.getString(R.string.drive_finished)
        DriveMode.Tutorial -> context.getString(R.string.drive_tutorial_title)
        DriveMode.Idle -> null
        else -> problemOf(state.mode)
    }

    fun countOf(deck: DriveDeck): String? = deck.counts?.let {
        val cards = it.due + it.new
        context.resources.getQuantityString(R.plurals.card_count, cards, cards)
    }

    /** The phone's driving guide, as the rows of the car's Help tab. */
    fun presses(): List<DrivePress> {
        val question = context.getString(R.string.drive_guide_question_section)
        val answer = context.getString(R.string.drive_guide_answer_section)
        return listOf(
            press(question, R.drawable.ic_drive_press_next, R.string.drive_guide_next, R.string.drive_guide_hear_answer),
            press(
                question,
                R.drawable.ic_drive_press_previous,
                R.string.drive_guide_previous,
                R.string.drive_guide_hear_question,
            ),
            press(
                answer,
                R.drawable.ic_drive_press_next,
                R.string.drive_guide_next,
                R.string.srs_grade_good,
                R.string.drive_guide_knew,
            ),
            press(
                answer,
                R.drawable.ic_drive_press_next,
                R.string.drive_guide_next_twice,
                R.string.srs_grade_easy,
                R.string.drive_guide_easy,
            ),
            press(
                answer,
                R.drawable.ic_drive_press_previous,
                R.string.drive_guide_previous,
                R.string.srs_grade_again,
                R.string.drive_guide_missed,
            ),
            press(
                answer,
                R.drawable.ic_drive_press_previous,
                R.string.drive_guide_previous_twice,
                R.string.drive_guide_hear_card,
            ),
            press(answer, R.drawable.ic_drive_press_hard, R.string.srs_grade_hard),
            press(
                context.getString(R.string.drive_guide_any_time_section),
                R.drawable.ic_drive_press_pause,
                R.string.drive_guide_pause,
                R.string.drive_guide_pause_meaning,
            ),
        )
    }

    private fun press(
        section: String,
        @DrawableRes icon: Int,
        @StringRes title: Int,
        @StringRes vararg meaning: Int,
    ) = DrivePress(
        section = section,
        icon = iconUri(icon),
        title = context.getString(title),
        meaning = meaning.joinToString(" · ") { context.getString(it) }.ifEmpty { null },
    )

    /** By name: a car's media screen crashes on the shorter form that carries the id. */
    fun iconUri(@DrawableRes icon: Int): Uri = Uri.Builder()
        .scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
        .authority(context.packageName)
        .appendPath(context.resources.getResourceTypeName(icon))
        .appendPath(context.resources.getResourceEntryName(icon))
        .build()

    private fun problemOf(mode: DriveMode): String? = when (mode) {
        DriveMode.NothingDue -> context.getString(R.string.drive_nothing_due)
        DriveMode.SignedOut -> signedOut
        DriveMode.VoiceMissing -> context.getString(R.string.drive_voice_missing)
        DriveMode.Failed -> failed
        else -> null
    }
}

/** One button press and what it does. */
class DrivePress(val section: String, val icon: Uri, val title: String, val meaning: String?)
