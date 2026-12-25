package com.github.jvsena42.loopky.data.storage

import com.github.jvsena42.loopky.domain.model.AppTheme
import com.github.jvsena42.loopky.domain.model.ListenSpeed
import com.github.jvsena42.loopky.domain.model.Tag
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import platform.Foundation.NSUserDefaults

/** iOS [AppPreferences] over `NSUserDefaults`, namespaced by [PREFERENCES_NAME]. */
@Suppress("TooManyFunctions") // One getter and one setter per preference.
class IosAppPreferences : AppPreferences {
    private val defaults = NSUserDefaults(suiteName = PREFERENCES_NAME)

    // `boolForKey` cannot distinguish "absent" from "false", and the default here is *true* —
    // so absence is probed with objectForKey first, or a fresh install would start opted out.
    private val _shareOnPubky = MutableStateFlow(
        if (defaults.objectForKey(KEY_SHARE_ON_PUBKY) == null) {
            DEFAULT_SHARE_ON_PUBKY
        } else {
            defaults.boolForKey(KEY_SHARE_ON_PUBKY)
        },
    )
    override val shareOnPubky: Flow<Boolean> = _shareOnPubky.asStateFlow()

    override suspend fun setShareOnPubky(enabled: Boolean) {
        defaults.setBool(enabled, KEY_SHARE_ON_PUBKY)
        _shareOnPubky.update { enabled }
    }

    // No absence probe needed here: the default is the empty string, which is also what
    // `stringForKey` yields for a key that was never written.
    private val _pubkyEnvironment = MutableStateFlow(
        defaults.stringForKey(KEY_PUBKY_ENVIRONMENT) ?: DEFAULT_PUBKY_ENVIRONMENT,
    )
    override val pubkyEnvironment: Flow<String> = _pubkyEnvironment.asStateFlow()

    override suspend fun setPubkyEnvironment(name: String) {
        defaults.setObject(name, KEY_PUBKY_ENVIRONMENT)
        _pubkyEnvironment.update { name }
    }

    // Empty default again, so `stringForKey`'s null-for-absent needs no probe.
    private val _cachedStudySettings = MutableStateFlow(
        defaults.stringForKey(KEY_CACHED_STUDY_SETTINGS) ?: DEFAULT_CACHED_STUDY_SETTINGS,
    )
    override val cachedStudySettings: Flow<String> = _cachedStudySettings.asStateFlow()

    override suspend fun setCachedStudySettings(json: String) {
        defaults.setObject(json, KEY_CACHED_STUDY_SETTINGS)
        _cachedStudySettings.update { json }
    }

    private val _themeMode = MutableStateFlow(
        defaults.stringForKey(KEY_THEME_MODE)?.let(AppTheme::fromNameOrSystem) ?: DEFAULT_THEME_MODE,
    )
    override val themeMode: StateFlow<AppTheme> = _themeMode.asStateFlow()

    override suspend fun setThemeMode(theme: AppTheme) {
        defaults.setObject(theme.name, KEY_THEME_MODE)
        _themeMode.update { theme }
    }

    // The default is false, which is also what `boolForKey` answers for a key never written — so
    // absence needs no probe here, unlike [shareOnPubky].
    private val _nameNudgeDismissed = MutableStateFlow(defaults.boolForKey(KEY_NAME_NUDGE_DISMISSED))
    override val nameNudgeDismissed: Flow<Boolean> = _nameNudgeDismissed.asStateFlow()

    override suspend fun setNameNudgeDismissed(dismissed: Boolean) {
        defaults.setBool(dismissed, KEY_NAME_NUDGE_DISMISSED)
        _nameNudgeDismissed.update { dismissed }
    }

    // Same as [nameNudgeDismissed]: the default is false, which is what `boolForKey` already
    // answers for a key never written.
    private val _avatarNudgeDismissed =
        MutableStateFlow(defaults.boolForKey(KEY_AVATAR_NUDGE_DISMISSED))
    override val avatarNudgeDismissed: Flow<Boolean> = _avatarNudgeDismissed.asStateFlow()

    override suspend fun setAvatarNudgeDismissed(dismissed: Boolean) {
        defaults.setBool(dismissed, KEY_AVATAR_NUDGE_DISMISSED)
        _avatarNudgeDismissed.update { dismissed }
    }

    private val _pendingDeckFollow = MutableStateFlow(
        defaults.stringForKey(KEY_PENDING_DECK_FOLLOW) ?: DEFAULT_PENDING_DECK_FOLLOW,
    )
    override val pendingDeckFollow: Flow<String> = _pendingDeckFollow.asStateFlow()

    override suspend fun setPendingDeckFollow(value: String) {
        defaults.setObject(value, KEY_PENDING_DECK_FOLLOW)
        _pendingDeckFollow.update { value }
    }

    // `integerForKey` answers 0 for a key never written, and day 0 is a real day — so probe.
    private val _backupReminderDay = MutableStateFlow(
        if (defaults.objectForKey(KEY_BACKUP_REMINDER_DAY) == null) {
            NO_BACKUP_REMINDER_DAY
        } else {
            defaults.integerForKey(KEY_BACKUP_REMINDER_DAY).toInt()
        },
    )
    override val backupReminderDay: Flow<Int> = _backupReminderDay.asStateFlow()

    override suspend fun setBackupReminderDay(day: Int) {
        defaults.setInteger(day.toLong(), KEY_BACKUP_REMINDER_DAY)
        _backupReminderDay.update { day }
    }

    private val _recapDismissal = MutableStateFlow(
        defaults.stringForKey(KEY_RECAP_DISMISSAL) ?: DEFAULT_RECAP_DISMISSAL,
    )
    override val recapDismissal: Flow<String> = _recapDismissal.asStateFlow()

    override suspend fun setRecapDismissal(value: String) {
        defaults.setObject(value, KEY_RECAP_DISMISSAL)
        _recapDismissal.update { value }
    }

    private val _updatePromptDay = MutableStateFlow(
        if (defaults.objectForKey(KEY_UPDATE_PROMPT_DAY) == null) {
            NO_UPDATE_PROMPT_DAY
        } else {
            defaults.integerForKey(KEY_UPDATE_PROMPT_DAY).toInt()
        },
    )
    override val updatePromptDay: Flow<Int> = _updatePromptDay.asStateFlow()

    override suspend fun setUpdatePromptDay(day: Int) {
        defaults.setInteger(day.toLong(), KEY_UPDATE_PROMPT_DAY)
        _updatePromptDay.update { day }
    }

    private val _storeRatingHistory = MutableStateFlow(
        StoreRatingHistory(
            // `integerForKey` answers 0 for a key never written, which is the right count here.
            finishedSessions = defaults.integerForKey(KEY_FINISHED_SESSIONS).toInt(),
            lastAskedDay = if (defaults.objectForKey(KEY_STORE_RATING_DAY) == null) {
                NO_STORE_RATING_DAY
            } else {
                defaults.integerForKey(KEY_STORE_RATING_DAY).toInt()
            },
        ),
    )
    override val storeRatingHistory: Flow<StoreRatingHistory> = _storeRatingHistory.asStateFlow()

    override suspend fun setStoreRatingHistory(history: StoreRatingHistory) {
        defaults.setInteger(history.finishedSessions.toLong(), KEY_FINISHED_SESSIONS)
        defaults.setInteger(history.lastAskedDay.toLong(), KEY_STORE_RATING_DAY)
        _storeRatingHistory.update { history }
    }

    // `floatForKey` answers 0 for a key never written, which is not the default — so probe.
    private val _listenSpeed = MutableStateFlow(
        if (defaults.objectForKey(KEY_LISTEN_SPEED) == null) {
            ListenSpeed.DEFAULT
        } else {
            ListenSpeed.sanitized(defaults.floatForKey(KEY_LISTEN_SPEED))
        },
    )
    override val listenSpeed: Flow<Float> = _listenSpeed.asStateFlow()

    override suspend fun setListenSpeed(rate: Float) {
        val sanitized = ListenSpeed.sanitized(rate)
        defaults.setFloat(sanitized, KEY_LISTEN_SPEED)
        _listenSpeed.update { sanitized }
    }

    private val _driveTutorialHeard = MutableStateFlow(defaults.boolForKey(KEY_DRIVE_TUTORIAL_HEARD))
    override val driveTutorialHeard: Flow<Boolean> = _driveTutorialHeard.asStateFlow()

    override suspend fun setDriveTutorialHeard(heard: Boolean) {
        defaults.setBool(heard, KEY_DRIVE_TUTORIAL_HEARD)
        _driveTutorialHeard.update { heard }
    }

    private val _recentTopics = TopicScreen.entries.associateWith {
        MutableStateFlow(decodeRecentTopics(defaults.stringForKey(it.key)))
    }

    override fun recentTopics(screen: TopicScreen): Flow<List<Tag>> = _recentTopics.getValue(screen).asStateFlow()

    override suspend fun setRecentTopics(screen: TopicScreen, topics: List<Tag>) {
        defaults.setObject(encodeRecentTopics(topics), screen.key)
        _recentTopics.getValue(screen).update { topics }
    }
}
