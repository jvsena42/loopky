package com.github.jvsena42.loopky.data.storage

import com.github.jvsena42.loopky.data.repository.KidsModeRepository
import com.github.jvsena42.loopky.util.epochMillis
import com.github.jvsena42.loopky.util.localDayIndex
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** [lastAskedDay] is a local day index, or [NO_STORE_RATING_DAY]. */
data class StoreRatingHistory(
    val finishedSessions: Int = 0,
    val lastAskedDay: Int = NO_STORE_RATING_DAY,
)

/**
 * Decides when Loopky may ask for a store rating, on both platforms: after
 * [SESSIONS_BEFORE_ASKING] finished study sessions, then at most once every [DAYS_BETWEEN_ASKS]
 * days, and never in Kids mode. A session is finished when it runs out of cards or meets the
 * day's goal: someone working through a big deck may never see its last card.
 *
 * Asking is two steps, because the store may be unreachable or the reader gone by the time it
 * answers: [isOpen] spends nothing, and [markAsked] is called right before the prompt is launched.
 * Neither store says whether the prompt then appeared, or what was answered. Both also apply a
 * quota of their own, which this one stays under.
 */
class StoreRatingGate(
    private val appPreferences: AppPreferences,
    private val kidsMode: KidsModeRepository,
    private val today: () -> Int = { localDayIndex(epochMillis()) },
) {
    private val lock = Mutex()

    /** In memory on purpose: a goal met before a restart must not turn into a prompt at launch. */
    private var goalDay: Int? = null

    suspend fun recordFinishedSession(): Unit = lock.withLock {
        if (kidsMode.isOn.value) return
        val history = appPreferences.storeRatingHistory.first()
        // Only the threshold matters, so there is nothing to count past it.
        if (history.finishedSessions >= SESSIONS_BEFORE_ASKING) return
        appPreferences.setStoreRatingHistory(history.copy(finishedSessions = history.finishedSessions + 1))
    }

    suspend fun isOpen(): Boolean = lock.withLock { isOpenLocked() }

    /** The goal was met in a session that may be left with cards to go, so Home asks instead. */
    suspend fun noteGoalReached(): Unit = lock.withLock {
        if (!kidsMode.isOn.value) goalDay = today()
    }

    /** The session went on to fail at saving, which is no moment to ask about. */
    suspend fun withdrawGoal(): Unit = lock.withLock { goalDay = null }

    /** [isOpen] for Home, which also needs a goal met today that has not been asked about. */
    suspend fun isOpenAfterGoal(): Boolean = lock.withLock { goalDay == today() && isOpenLocked() }

    suspend fun markAsked(): Unit = lock.withLock {
        goalDay = null
        val history = appPreferences.storeRatingHistory.first()
        appPreferences.setStoreRatingHistory(history.copy(lastAskedDay = today()))
    }

    private suspend fun isOpenLocked(): Boolean {
        if (kidsMode.isOn.value) return false
        val history = appPreferences.storeRatingHistory.first()
        if (history.finishedSessions < SESSIONS_BEFORE_ASKING) return false
        // A range, so a day recorded while the clock was set ahead does not shut this for years. It
        // starts at -1 because flying west can put "today" a day before the one recorded.
        return history.lastAskedDay == NO_STORE_RATING_DAY ||
            today() - history.lastAskedDay !in -1 until DAYS_BETWEEN_ASKS
    }

    companion object {
        const val SESSIONS_BEFORE_ASKING = 3

        /** iOS shows its prompt at most three times in 365 days. */
        const val DAYS_BETWEEN_ASKS = 122
    }
}
