package com.github.jvsena42.loopky.presentation.drive

import com.github.jvsena42.loopky.data.pubky.toErrorReason
import com.github.jvsena42.loopky.data.repository.CachedDecks
import com.github.jvsena42.loopky.data.repository.DeckRepository
import com.github.jvsena42.loopky.data.repository.IdentityRepository
import com.github.jvsena42.loopky.data.repository.SrsRepository
import com.github.jvsena42.loopky.domain.model.Deck
import com.github.jvsena42.loopky.domain.model.DeckCounts
import com.github.jvsena42.loopky.domain.model.ErrorReason
import com.github.jvsena42.loopky.util.Log
import com.github.jvsena42.loopky.util.runSuspendCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** [counts] is null when it could not be read in time, which is not the same as nothing due. */
data class DriveDeck(val id: String, val title: String, val counts: DeckCounts?, val cover: DriveCover? = null)

sealed interface DriveDecks {
    data object SignedOut : DriveDecks
    data class Failed(val reason: ErrorReason) : DriveDecks
    data class Loaded(val decks: List<DriveDeck>) : DriveDecks
}

/** The decks a car can offer: the ones that declared both languages, so each side has a voice. */
class DriveLibrary(
    private val identityRepository: IdentityRepository,
    private val deckRepository: DeckRepository,
    private val srsRepository: SrsRepository,
) {
    private var loading: Loading? = null

    /** One read of the library, which outlives the wait for it. */
    private class Loading(
        val pubky: String,
        val decks: Deferred<Result<List<Deck>>>,
        val counts: Deferred<Map<String, DeckCounts>?>,
    ) {
        /** Answered without, so its result is for the next call to pick up. */
        var isLate = false
    }

    /**
     * Both halves are bounded: a car expects its list within ten seconds, on a road's network. What
     * is not there in time goes on loading in [scope] rather than being cancelled, or a large deck
     * would start over at every try and never get counted. [onLate] then says to ask again.
     * To be called from one thread.
     */
    suspend fun decks(scope: CoroutineScope, onLate: () -> Unit): DriveDecks {
        // The car can start this process, and then nothing else has read the stored session.
        val pubky = identityRepository.signedIn() ?: run {
            loading = null
            return DriveDecks.SignedOut
        }
        val current = loading?.takeIf { it.pubky == pubky } ?: load(pubky, scope)
        loading = current
        val fresh = withTimeoutOrNull(LISTING_TIMEOUT) { current.decks.await() }
        val counts = fresh?.let { withTimeoutOrNull(COUNTS_TIMEOUT) { current.counts.await() } }
        if (current.counts.isCompleted) {
            if (!current.isLate && loading === current) loading = null
        } else if (!current.isLate) {
            current.isLate = true
            scope.launch { finish(current, onLate) }
        }
        return runSuspendCatching {
            // Cached manifests carry no chunk table, so there is no counting their cards.
            (fresh?.getOrThrow() ?: listCached().filter { it.isOffered })
                .map { DriveDeck(it.id, it.title, counts?.get(it.id), it.driveCover()) }
                .sortedByDescending { it.counts?.due ?: 0 }
        }.fold(
            onSuccess = { DriveDecks.Loaded(it) },
            onFailure = {
                Log.e(TAG, "decks: FAILED — ${it.message}", it)
                DriveDecks.Failed(it.toErrorReason())
            },
        )
    }

    /** The decks have changed, so whatever is loading or was loaded late is out of date. */
    fun forgetLoading() {
        loading = null
    }

    private fun load(pubky: String, scope: CoroutineScope): Loading {
        val decks = scope.async {
            runSuspendCatching {
                checkNotNull(withTimeoutOrNull(GIVE_UP_AFTER) { listFresh() }) { "The deck listing never came" }
                    .filter { it.isOffered }
            }
        }
        val counts = scope.async {
            decks.await().getOrNull()?.let { withTimeoutOrNull(GIVE_UP_AFTER) { countsFor(it) } }
        }
        return Loading(pubky, decks, counts)
    }

    /** A late failure is dropped: the list on screen is better than an error in its place. */
    private suspend fun finish(late: Loading, onLate: () -> Unit) {
        late.counts.join()
        if (loading !== late) return
        if (late.decks.await().isSuccess) {
            onLate()
            // A car may ask more than once per refresh, and each has to find it.
            delay(LATE_RESULT_KEPT)
        }
        if (loading === late) loading = null
    }

    /**
     * The deck a spoken request names, or null when nothing matches. A blank query is not a
     * request for a deck, so it is the caller's to answer.
     */
    suspend fun find(query: String): DriveDeck? {
        val wanted = query.trim()
        if (wanted.isEmpty()) return null
        identityRepository.signedIn() ?: return null
        // Not [decks]: a driver who has just spoken is waiting, and nobody is shown the counts.
        return runSuspendCatching {
            deckRepository.listCached()?.all()?.matching(wanted)
                ?: withTimeoutOrNull(LISTING_TIMEOUT) { listFresh() }?.matching(wanted)
        }
            .onFailure { Log.e(TAG, "find: FAILED — ${it.message}", it) }
            .getOrNull()
    }

    private fun List<Deck>.matching(wanted: String): DriveDeck? {
        val offered = filter { it.isOffered && it.title.isNotBlank() }
        val match = offered.firstOrNull { it.title.equals(wanted, ignoreCase = true) }
            ?: offered.firstOrNull { it.title.contains(wanted, ignoreCase = true) }
            ?: offered.firstOrNull { wanted.contains(it.title, ignoreCase = true) }
        return match?.let { DriveDeck(it.id, it.title, counts = null, it.driveCover()) }
    }

    private val Deck.isOffered: Boolean get() = speechReady && !incomplete

    private suspend fun countsFor(decks: List<Deck>): Map<String, DeckCounts>? =
        runSuspendCatching { srsRepository.countsToday(decks) }
            .onFailure { Log.e(TAG, "countsFor: FAILED — ${it.message}", it) }
            .getOrNull()

    private suspend fun listFresh(): List<Deck> {
        val owned = deckRepository.listOwned()
        val followed = runSuspendCatching { deckRepository.listFollowed() }
            .onFailure { Log.e(TAG, "listFresh: followed FAILED — ${it.message}", it) }
            .getOrDefault(emptyList())
        return (owned + followed).distinctBy { it.id }
    }

    private suspend fun listCached(): List<Deck> =
        checkNotNull(deckRepository.listCached()) { "The deck listing timed out" }.all()

    private fun CachedDecks.all(): List<Deck> = (owned + followed).distinctBy { it.id }

    private companion object {
        const val TAG = "Loopky/DriveLibrary"
        val LISTING_TIMEOUT = 5.seconds
        val COUNTS_TIMEOUT = 4.seconds
        val GIVE_UP_AFTER = 3.minutes
        val LATE_RESULT_KEPT = 10.seconds
    }
}

/** The signed-in pubky, reading the stored session when this process has not yet. */
suspend fun IdentityRepository.signedIn(): String? =
    (currentSession() ?: runSuspendCatching { loadPersistedSession() }.getOrNull())?.identity?.pubky
