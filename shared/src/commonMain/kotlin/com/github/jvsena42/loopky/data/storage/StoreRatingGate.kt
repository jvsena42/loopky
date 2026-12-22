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
 * Neither store says whether its prompt appeared or what was answered, so the day is spent on
 * *asking*. Both also apply a quota of their own, which this one stays under.
 */
class StoreRatingGate(
    private val appPreferences: AppPreferences,
    private val kidsMode: KidsModeRepository,
    private val today: () -> Int = { localDayIndex(epochMillis()) },
) {
    private val lock = Mutex()

    /** In memory on purpose: a goal met before a restart must not turn into a prompt at launch. */
    private var goalJustReached = false

    suspend fun recordFinishedSession(): Unit = lock.withLock {
        if (kidsMode.isOn.value) return
        val history = appPreferences.storeRatingHistory.first()
        // Only the threshold matters, so there is nothing to count past it.
        if (history.finishedSessions >= SESSIONS_BEFORE_ASKING) return
        appPreferences.setStoreRatingHistory(history.copy(finishedSessions = history.finishedSessions + 1))
    }

    /** Call it only when the prompt would be shown right away: true spends the ask. */
    suspend fun tryAcquire(): Boolean = lock.withLock {
        if (kidsMode.isOn.value) return false
        val history = appPreferences.storeRatingHistory.first()
        if (history.finishedSessions < SESSIONS_BEFORE_ASKING) return false
        val day = today()
        val lastAsked = history.lastAskedDay
        if (lastAsked != NO_STORE_RATING_DAY && day - lastAsked < DAYS_BETWEEN_ASKS) return false
        appPreferences.setStoreRatingHistory(history.copy(lastAskedDay = day))
        true
    }

    /** The goal was met in a session that may be left with cards to go, so Home asks instead. */
    suspend fun noteGoalReached(): Unit = lock.withLock { goalJustReached = true }

    /** [tryAcquire] for Home: also needs a goal met since the last time it asked here. */
    suspend fun tryAcquireAfterGoal(): Boolean {
        val isOwed = lock.withLock { goalJustReached.also { goalJustReached = false } }
        return isOwed && tryAcquire()
    }

    companion object {
        const val SESSIONS_BEFORE_ASKING = 3

        /** iOS shows its prompt at most three times in 365 days. */
        const val DAYS_BETWEEN_ASKS = 122
    }
}
