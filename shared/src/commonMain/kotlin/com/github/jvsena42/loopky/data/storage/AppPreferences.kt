package com.github.jvsena42.loopky.data.storage

import com.github.jvsena42.loopky.domain.model.AppTheme
import com.github.jvsena42.loopky.domain.model.ListenSpeed
import com.github.jvsena42.loopky.domain.model.Tag
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json

/**
 * Device-local, non-secret user preferences. Deliberately separate from [SecureSessionStore]:
 * that one exists for the signed-in session and pays keystore/keychain costs for it, and a
 * boolean the user flipped in Settings has no business sharing that door.
 *
 * Backed by `SharedPreferences` on Android and `NSUserDefaults` on iOS — the platform's plain
 * settings store, which is what these are.
 *
 * Device-local by choice for v1. If a preference ever has to survive a reinstall or reach a
 * second device it belongs in a `/pub/loopky/settings.json` record instead, and this interface is
 * the seam that would move.
 */
@Suppress("TooManyFunctions") // One getter and one setter per preference.
interface AppPreferences {
    /**
     * Whether Loopky may **ask** to announce a deck on Pubky — see
     * [com.github.jvsena42.loopky.data.repository.DiscoveryRepository.announceDeck].
     *
     * Not a visibility control. Publishing a deck already writes it publicly to the homeserver;
     * there are no private decks (spec §11). This governs only whether a post goes out to the
     * user's followers saying the deck exists.
     *
     * On by default, and **off means off**: no prompt, and nothing written. There is no
     * post-silently mode.
     *
     * Emits the current value immediately and again on every change.
     */
    val shareOnPubky: Flow<Boolean>

    suspend fun setShareOnPubky(enabled: Boolean)

    /**
     * Which Pubky environment to talk to, as a [com.github.jvsena42.loopky.data.homegate.PubkyEnvironment]
     * name, or blank to use the build's own default.
     *
     * **Debug builds only.** A release ships pointed at production and offers no way to change it,
     * for the same reason the Nexus URL is not overridable in release (#42).
     *
     * Read once at Koin start-up, not collected: the Homegate client is a singleton that captures
     * its base URL when constructed, so a change here applies on the next launch. The Settings row
     * that writes it says so.
     *
     * Emits the current value immediately and again on every change.
     */
    val pubkyEnvironment: Flow<String>

    suspend fun setPubkyEnvironment(name: String)

    /**
     * The last study settings successfully read from or written to the homeserver, as the JSON of
     * the record's `study` section — or blank if none has been.
     *
     * A **cache, not the setting**. The real record lives at `/pub/loopky/settings.json` (see
     * `SettingsRepository`), because scheduling preferences produce review state that already
     * syncs. This copy exists so a session that starts offline still schedules with the user's own
     * intervals instead of silently reverting to the built-in defaults — and it is never allowed
     * to authorize a *write*, which would let one bad read overwrite the real record.
     *
     * Emits the current value immediately and again on every change.
     */
    val cachedStudySettings: Flow<String>

    suspend fun setCachedStudySettings(json: String)

    /**
     * Light, dark, or whatever the device is doing — see [AppTheme].
     *
     * A `StateFlow` rather than a `Flow`, alone among these, because the app's root reads it to
     * decide the palette it paints the very first frame in. A `Flow` collected into Compose or
     * SwiftUI needs an initial value to hand back before the first emission, and that value is a
     * guess: on a light device with Dark chosen it is one frame of white.
     */
    val themeMode: StateFlow<AppTheme>

    suspend fun setThemeMode(theme: AppTheme)

    /**
     * Whether the reader has waved away the "add a name" prompt on their own profile.
     *
     * Device-local rather than a profile field, because it records what this person did with a
     * prompt, not who they are — and the prompt has to stay dismissed for someone who signs in on
     * a phone with no intention of naming themselves. Publishing a name retires it on its own; the
     * flag is only for the reader who never will.
     *
     * Emits the current value immediately and again on every change.
     */
    val nameNudgeDismissed: Flow<Boolean>

    suspend fun setNameNudgeDismissed(dismissed: Boolean)

    /**
     * Whether the reader has waved away the "add a photo" prompt on their own profile.
     *
     * Device-local for the same reason as [nameNudgeDismissed], and separate from it because the
     * two prompts are refused for different reasons: a photo cannot be set in Loopky at all, so
     * "not now" here often means "not until I am at a browser".
     *
     * Emits the current value immediately and again on every change.
     */
    val avatarNudgeDismissed: Flow<Boolean>

    suspend fun setAvatarNudgeDismissed(dismissed: Boolean)

    /**
     * The deck a visitor was previewing when they left for sign-in, as `"{authorPubky}/{deckId}"`,
     * or blank. Followed on their behalf once a session exists — see
     * [com.github.jvsena42.loopky.data.repository.DeckRepository.followPendingAfterSignIn] — and
     * cleared on sign-out, so it can never follow a deck into somebody else's account.
     *
     * Emits the current value immediately and again on every change.
     */
    val pendingDeckFollow: Flow<String>

    suspend fun setPendingDeckFollow(value: String)

    /**
     * The local day ([com.github.jvsena42.loopky.util.localDayIndex]) the "back up your key"
     * reminder last appeared on, or [NO_BACKUP_REMINDER_DAY]. Recorded when it is *shown*, not
     * when it is dismissed, so killing the app over it does not bring it back the same day.
     */
    val backupReminderDay: Flow<Int>

    suspend fun setBackupReminderDay(day: Int)

    /**
     * Whose recap banner was dismissed, and for which year, as `"<year>:<pubky>"` — or empty.
     * Both halves matter: a bare flag would silence next December's banner, and a bare year
     * would silence it for the next account to sign in on this device.
     */
    val recapDismissal: Flow<String>

    suspend fun setRecapDismissal(value: String)

    /**
     * The local day the "update available" prompt last appeared on, or [NO_UPDATE_PROMPT_DAY].
     * Read and written through [UpdatePromptGate].
     */
    val updatePromptDay: Flow<Int>

    suspend fun setUpdatePromptDay(day: Int)

    /** What [StoreRatingGate] remembers on this device, which is its only reader and writer. */
    val storeRatingHistory: Flow<StoreRatingHistory>

    suspend fun setStoreRatingHistory(history: StoreRatingHistory)

    /**
     * The speed Listen starts every card at, as a [ListenSpeed] multiplier. Device-local: it is a reading-comfort choice, not a scheduling one, so it has no
     * business in the synced study settings.
     *
     * Emits the current value immediately and again on every change.
     */
    val listenSpeed: Flow<Float>

    suspend fun setListenSpeed(rate: Float)

    /** Whether the spoken guide to studying with the car's buttons has played through once. */
    val driveTutorialHeard: Flow<Boolean>

    suspend fun setDriveTutorialHeard(heard: Boolean)

    /**
     * The topic chips last picked on [screen], most recent first, at most [RECENT_TOPICS_LIMIT].
     * Device-local and per screen: Discover filters decks and Community filters posts, and a topic
     * picked in one says little about the other.
     *
     * Emits the current value immediately and again on every change.
     */
    fun recentTopics(screen: TopicScreen): Flow<List<Tag>>

    suspend fun setRecentTopics(screen: TopicScreen, topics: List<Tag>)
}

enum class TopicScreen(internal val key: String) {
    Discover("recent_discover_topics"),
    Community("recent_community_topics"),
}

const val RECENT_TOPICS_LIMIT = 8

/** Puts [topic] first, without duplicates, and drops the oldest past [RECENT_TOPICS_LIMIT]. */
fun List<Tag>.withRecent(topic: Tag): List<Tag> = (listOf(topic) + (this - topic)).take(RECENT_TOPICS_LIMIT)

internal fun encodeRecentTopics(topics: List<Tag>): String = Json.encodeToString(topics.map { it.value })

/** Anything unreadable is no history rather than an error: it only orders a row of chips. */
internal fun decodeRecentTopics(raw: String?): List<Tag> =
    raw?.let { runCatching { Json.decodeFromString<List<String>>(it) }.getOrNull() }
        .orEmpty()
        .filter { it.isNotBlank() }
        .map(::Tag)
        .take(RECENT_TOPICS_LIMIT)

internal const val PREFERENCES_NAME = "loopky.preferences"
internal const val KEY_SHARE_ON_PUBKY = "share_on_pubky"
internal const val DEFAULT_SHARE_ON_PUBKY = true
internal const val KEY_PUBKY_ENVIRONMENT = "pubky_environment"
internal const val DEFAULT_PUBKY_ENVIRONMENT = ""
internal const val KEY_CACHED_STUDY_SETTINGS = "cached_study_settings"
internal const val DEFAULT_CACHED_STUDY_SETTINGS = ""
internal const val KEY_THEME_MODE = "theme_mode"
internal val DEFAULT_THEME_MODE = AppTheme.System
internal const val KEY_NAME_NUDGE_DISMISSED = "name_nudge_dismissed"
internal const val DEFAULT_NAME_NUDGE_DISMISSED = false
internal const val KEY_AVATAR_NUDGE_DISMISSED = "avatar_nudge_dismissed"
internal const val DEFAULT_AVATAR_NUDGE_DISMISSED = false
internal const val KEY_PENDING_DECK_FOLLOW = "pending_deck_follow"
internal const val DEFAULT_PENDING_DECK_FOLLOW = ""
internal const val KEY_BACKUP_REMINDER_DAY = "backup_reminder_day"
const val NO_BACKUP_REMINDER_DAY = Int.MIN_VALUE
internal const val KEY_UPDATE_PROMPT_DAY = "update_prompt_day"
const val NO_UPDATE_PROMPT_DAY = Int.MIN_VALUE
internal const val KEY_FINISHED_SESSIONS = "finished_sessions"
internal const val KEY_STORE_RATING_DAY = "store_rating_day"
const val NO_STORE_RATING_DAY = Int.MIN_VALUE
internal const val KEY_RECAP_DISMISSAL = "recap_dismissal"
internal const val DEFAULT_RECAP_DISMISSAL = ""
internal const val KEY_LISTEN_SPEED = "listen_speed"
internal const val KEY_DRIVE_TUTORIAL_HEARD = "drive_tutorial_heard"
