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
import kotlinx.coroutines.withTimeoutOrNull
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
    /** Both halves are bounded: a car expects its list within ten seconds, on a road's network. */
    suspend fun decks(): DriveDecks {
        // The car can start this process, and then nothing else has read the stored session.
        identityRepository.signedIn() ?: return DriveDecks.SignedOut
        return runSuspendCatching {
            val fresh = withTimeoutOrNull(LISTING_TIMEOUT) { listFresh() }?.filter { it.isOffered }
            // Cached manifests carry no chunk table, so counting their cards would find none.
            val counts = fresh?.let { countsFor(it) }
            (fresh ?: listCached().filter { it.isOffered })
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
        withTimeoutOrNull(COUNTS_TIMEOUT) {
            runSuspendCatching { srsRepository.countsToday(decks) }
                .onFailure { Log.e(TAG, "countsFor: FAILED — ${it.message}", it) }
                .getOrNull()
        }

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
    }
}

/** The signed-in pubky, reading the stored session when this process has not yet. */
suspend fun IdentityRepository.signedIn(): String? =
    (currentSession() ?: runSuspendCatching { loadPersistedSession() }.getOrNull())?.identity?.pubky
