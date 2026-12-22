package com.github.jvsena42.loopky.data.repository

import com.github.jvsena42.loopky.data.anki.BulkNote
import com.github.jvsena42.loopky.data.homegate.LnInvoice
import com.github.jvsena42.loopky.data.homegate.MethodAvailability
import com.github.jvsena42.loopky.data.nexus.NexusResourceSorting
import com.github.jvsena42.loopky.data.storage.PendingSignup
import com.github.jvsena42.loopky.data.storage.SignupTokenStore
import com.github.jvsena42.loopky.domain.model.AuthorizedSession
import com.github.jvsena42.loopky.domain.model.BackupMethod
import com.github.jvsena42.loopky.domain.model.Card
import com.github.jvsena42.loopky.domain.model.CommunityFilter
import com.github.jvsena42.loopky.domain.model.CommunityLimits
import com.github.jvsena42.loopky.domain.model.CommunityPage
import com.github.jvsena42.loopky.domain.model.CommunityPost
import com.github.jvsena42.loopky.domain.model.DailyStudyProgress
import com.github.jvsena42.loopky.domain.model.Deck
import com.github.jvsena42.loopky.domain.model.DeckAnnouncement
import com.github.jvsena42.loopky.domain.model.DeckCounts
import com.github.jvsena42.loopky.domain.model.DeckMastery
import com.github.jvsena42.loopky.domain.model.DeckRequests
import com.github.jvsena42.loopky.domain.model.DraftCardImage
import com.github.jvsena42.loopky.domain.model.ErrorReason
import com.github.jvsena42.loopky.domain.model.GeneratedCard
import com.github.jvsena42.loopky.domain.model.HiddenReason
import com.github.jvsena42.loopky.domain.model.HomeserverLookup
import com.github.jvsena42.loopky.domain.model.ImportDraft
import com.github.jvsena42.loopky.domain.model.KeyCustody
import com.github.jvsena42.loopky.domain.model.KeySource
import com.github.jvsena42.loopky.domain.model.LanguageTags
import com.github.jvsena42.loopky.domain.model.LocalAccount
import com.github.jvsena42.loopky.domain.model.MediaRef
import com.github.jvsena42.loopky.domain.model.ParsedRow
import com.github.jvsena42.loopky.domain.model.PubkyAppFootprint
import com.github.jvsena42.loopky.domain.model.PubkyIdentity
import com.github.jvsena42.loopky.domain.model.PubkyUri
import com.github.jvsena42.loopky.domain.model.ReportIssue
import com.github.jvsena42.loopky.domain.model.ReportOutcome
import com.github.jvsena42.loopky.domain.model.ReportSubject
import com.github.jvsena42.loopky.domain.model.ReservedTags
import com.github.jvsena42.loopky.domain.model.Separator
import com.github.jvsena42.loopky.domain.model.Session
import com.github.jvsena42.loopky.domain.model.SignInRequest
import com.github.jvsena42.loopky.domain.model.SrsGrade
import com.github.jvsena42.loopky.domain.model.SrsState
import com.github.jvsena42.loopky.domain.model.StudyFeatures
import com.github.jvsena42.loopky.domain.model.StudySettings
import com.github.jvsena42.loopky.domain.model.Tag
import com.github.jvsena42.loopky.domain.model.ThreadNode
import com.github.jvsena42.loopky.domain.model.TriageDecision
import com.github.jvsena42.loopky.platform.OnDeviceModelException
import com.github.jvsena42.loopky.platform.OnDeviceModelStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

interface IdentityRepository {
    suspend fun currentSession(): Session?
    suspend fun loadPersistedSession(): Session?

    /**
     * Sign out, clearing the session **and** any key Loopky holds.
     *
     * Fails with [UnbackedUpLocalKey] when the key has never been backed up, so the UI must confirm
     * before destroying the only copy of an identity; pass [force] once the user has said yes. The
     * guard is here, not only in the dialog, so no caller can sign out an un-backed-up account.
     */
    suspend fun signOut(force: Boolean = false): Result<SignOutOutcome>

    /**
     * End a session held by its secret alone, without touching anything stored on this machine.
     *
     * The only revocation a `LOOPKY_SESSION` has (#54). [signOut] is wrong for it twice over: there is
     * nothing local to clear, and on a machine with its own stored session it would clear that one.
     */
    suspend fun revokeSession(sessionSecret: String): Result<Unit>

    /**
     * Who holds the key for the signed-in account, and whether it has been backed up. Emits
     * immediately, then on change. Carries no key material, so it is safe in a `UiState`.
     */
    val keyCustody: Flow<KeyCustody>

    /**
     * Derive the pubky for [source] without touching the network. The secret crosses this boundary in
     * one direction only, as part of [KeySource], and never comes back out.
     */
    suspend fun derivePubky(source: KeySource): Result<String>

    /**
     * Ask the DHT whether [pubky] has a homeserver account.
     *
     * **Call on explicit submit only** — a lookup per completed phrase makes the restore screen an
     * enumeration oracle. "No account" is [HomeserverLookup.NoRecord], a value, never a throw.
     */
    suspend fun lookupHomeserver(pubky: String): HomeserverLookup

    /**
     * Sign in with a key Loopky derives from [source], persisting both the key and the session.
     *
     * Deliberately does **not** run [lookupHomeserver] first — that would hide a DHT outage inside a
     * sign-in failure.
     *
     * @param knownHomeserver the answer a caller already has. The grant flow's session JSON carries no
     *   `homeserver` field, so without this it costs a second DHT round trip (~3s on device).
     */
    suspend fun signInWithKey(source: KeySource, knownHomeserver: String? = null): Result<Session>

    /**
     * Mint a key inside the FFI, register it against [homeserverPubky] with [signupToken], and sign in.
     *
     * Never falls back to weaker entropy: a key failing its own round-trip validation is terminal (see
     * `KeyMinting`). Asserts the returned session's pubky is the key we minted before returning.
     */
    suspend fun createLocalAccount(homeserverPubky: String, signupToken: String): Result<LocalAccount>

    /**
     * Register the key Loopky **already holds** — from a restore, or a mint whose `signUp` failed.
     *
     * Never mints. Ring's signup deeplink hardcodes minting, so redeeming through it for a pubky the
     * user already has registers a *different* identity and leaves theirs account-less forever.
     */
    suspend fun registerHeldKey(homeserverPubky: String, signupToken: String): Result<Session>

    /**
     * Store the key [source] derives, marked as having no account, and return its pubky. Without it
     * [registerHeldKey] has nothing to register.
     */
    suspend fun holdKeyForRegistration(source: KeySource): Result<String>

    /**
     * Drop a key held only so it could be registered, when the user walks away instead.
     *
     * **Only a restored key** — one with an account, or one this app minted, is untouched; a minted
     * key exists nowhere else. Otherwise an abandoned signup leaves an orphan secret in the keystore
     * that every later launch reports as `KeyCustody.Loopky` and offers to whoever signs in next.
     *
     * Not a suspend function: the caller is a ViewModel's `onCleared`, which runs after
     * `viewModelScope` is cancelled, so a suspending version was measured never to run.
     */
    fun discardUnregisteredKey()

    /**
     * Two-step Pubky Ring sign-in: [beginSignIn] returns the auth URL for the caller to hand to the
     * OS, then [AuthFlowHandle.complete] awaits approval over the relay and persists the session.
     *
     * @param returnToApp appends Ring's `x-success`/`x-cancel`/`x-error` callbacks. **A headless
     *   client must pass false** (#54): a dangling `x-success` bounces a desktop login into the mobile
     *   app. It changes nothing about how the session arrives.
     */
    suspend fun beginSignIn(
        capabilities: String = DEFAULT_CAPABILITIES,
        returnToApp: Boolean = true,
    ): Result<AuthFlowHandle>

    /**
     * Take a session secret handed in from outside — `LOOPKY_SESSION` in a container — and make it
     * this process's session. Suspends because only `revalidateSession` can supply the pubky,
     * homeserver and capabilities the secret does not carry.
     *
     * Deliberately **not persisted**: writing it out would leave a container's credential behind on a
     * machine whose own stored session it was standing in for.
     */
    suspend fun adoptSession(sessionSecret: String): Result<Session>

    /**
     * Ring-mediated **sign-up**: the same relay handshake as [beginSignIn], but the deeplink asks Ring
     * to mint a key and redeem [signupToken] against [homeserverPubky] first.
     *
     * @param homeserverPubky the homeserver the token was issued *for*, never a configured default —
     *   a token spent against the wrong one is rejected and, being single-use, is gone. Retrying with
     *   the same token is the intended recovery; Ring re-uses the key it minted against it.
     *
     * **No production caller and unproven.** Signup redeems locally now ([createLocalAccount]); this
     * is kept because bringing the Ring path back is a live option (Architecture.md §7.8), but nothing
     * has driven it against a real Ring since. The tests below prove only the string it produces.
     */
    suspend fun beginSignUp(
        homeserverPubky: String,
        signupToken: String,
        capabilities: String = DEFAULT_CAPABILITIES,
    ): Result<AuthFlowHandle>

    /**
     * Fetch the pubky.app profile for any user (public read). Session-cached, so a deck grid resolves
     * every author without a round trip per tile. Pass [forceRefresh] where staleness would show.
     */
    suspend fun fetchProfile(pubky: String, forceRefresh: Boolean = false): Result<PubkyIdentity>

    /** Update the current user's pubky.app profile via session-authenticated PUT. */
    suspend fun updateProfile(name: String?, bio: String?): Result<PubkyIdentity>

    /**
     * What the signed-in account holds under `/pub/pubky.app/`, so Delete account knows whether
     * it may offer to remove it. Never throws: no session, or any failed read, is
     * [PubkyAppFootprint.Unknown].
     */
    suspend fun pubkyAppFootprint(): PubkyAppFootprint

    /**
     * Erase everything Loopky has written for the signed-in user, then sign out.
     *
     * **This does not delete the Pubky identity or the homeserver account, and nothing may tell
     * the user it does.** The account is a self-custodial key every Pubky app shares;
     * [PubkyClient] has no account-delete primitive.
     *
     * What always goes: every owned deck via [DeckRepository.delete] (reused so the per-deck lock
     * and tag records are handled), everything else under `/pub/loopky/`, the `loopky-user`
     * self-tag in the **pubky.app** namespace (the only thing listing this account in Loopky's
     * directory), and the posts Loopky published there with their labels.
     *
     * With [deletePubkyApp], the rest of `/pub/pubky.app/` goes too — profile, follows, blocks,
     * labels — and only while [pubkyAppFootprint] still answers [PubkyAppFootprint.LoopkyOnly]
     * (or `Empty`). Otherwise it fails with `PubkyAppFootprintChangedException` before anything
     * is deleted. Without it, `profile.json` and pubky.app follows stay: they are the user's
     * presence in other Pubky apps.
     *
     * Deliberately **kept**: any unspent signup token — it was paid for, never expires, and still
     * redeems against a new account.
     *
     * Each homeserver step is best-effort so one 404 cannot strand the rest, but the local wipe and
     * sign-out happen only if the sweep ran to the end.
     *
     * @param onProgress `(done, total)`, coarse and advisory — the sweep may find more than `total`.
     */
    suspend fun deleteAccount(
        deletePubkyApp: Boolean = false,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): Result<Unit>

    companion object {
        /**
         * The `social/v1` pair is asked for before Loopky writes there (#616): pubky.app moves a
         * user to `/pub/social/v1/` and their blocks to `/priv/social/v1/`, and a Ring session that
         * already holds both keeps working after that without signing in again.
         */
        const val DEFAULT_CAPABILITIES =
            "/pub/loopky/:rw,/pub/pubky.app/:rw,/pub/social/v1/:rw,/priv/social/v1/:rw"
    }
}

/**
 * What a sign-out actually managed to do. The local half always happens; the **remote** half is a
 * homeserver call that can fail, and reporting success while the bearer token is still live tells
 * the user the opposite of the truth.
 */
data class SignOutOutcome(
    /** True when the homeserver confirmed the session is dead. False when there was none. */
    val revokedRemotely: Boolean,
    /** Whether there was a session at all. Sign-out is idempotent; saying so is not. */
    val hadSession: Boolean,
    /**
     * True when the stored session is gone from this device.
     *
     * The counterpart to [revokedRemotely], and it exists for the same reason: a caller must not
     * say "signed out" over a credential that is still there. False is possible wherever the
     * store can refuse — the macOS Keychain can, where a file cannot (#213) — and it is the more
     * alarming of the two when [revokedRemotely] is also false, because then the token is both
     * live and still on the machine.
     */
    val clearedLocally: Boolean,
)

/**
 * Getting a locally-held key somewhere that survives losing this device. Separate from
 * [IdentityRepository] because nothing here produces or consumes a [Session]. Every method touches
 * the secret, so nothing here logs and nothing returns key material that is not immediately bound
 * for a `FLAG_SECURE` screen or the platform's own share sheet.
 */
interface KeyBackupRepository {

    /** Who holds the key and what has been done about it. Carries no secret. */
    val custody: Flow<KeyCustody>

    /**
     * The twelve words, for a screenshot-blocked screen. Fails for a key restored from a recovery
     * file — BIP-39 runs one way, so it genuinely has no phrase and the UI must not offer one.
     */
    suspend fun revealRecoveryPhrase(): Result<String>

    /**
     * A quiz over the phrase: a few positions, four candidates each. Derived fresh each time rather
     * than stored, so the answers cannot be read out of anything.
     */
    suspend fun buildPhraseQuiz(): Result<PhraseQuiz>

    /**
     * An encrypted recovery file for [passphrase], as the FFI's Base64. The bytes written to disk
     * must be the **decoded** form — what pubky-app writes and Ring reads — so the platform layer
     * doing the saving owns that step.
     */
    suspend fun createRecoveryFile(passphrase: String): Result<RecoveryFileBlob>

    /**
     * A `pubkyring://` deeplink importing this key into Ring. Never log it and never stage it in a
     * clipboard: it carries the phrase in a URL. Hand it straight to the OS.
     */
    suspend fun ringExportUrl(): Result<String>

    /** Additive: having written the words down does not retire the file. */
    suspend fun markBackedUp(method: BackupMethod)
}

/**
 * Loopky as a signer: approving another app's `pubkyauth://` request with the key it holds, the
 * way Pubky Ring does, and listing or revoking the apps approved so far. Only for an account whose
 * key is on this device; with Ring holding it, every call fails with
 * [com.github.jvsena42.loopky.domain.model.SignInRefusal.NoKeyHere].
 *
 * Nothing here logs a link: each carries the relay secret its approval travels over.
 */
interface SignerRepository {

    /**
     * Whether a registered key is held here, so a sign-in link can be approved. Android enables its
     * `pubkyauth://` handler from this, and only from this.
     */
    val canApprove: Flow<Boolean>

    /**
     * Read [text] as a sign-in request — the link itself, or text with one in it. Fails with
     * `SignInRefusedException` for anything Loopky will not approve, before anything is shown.
     */
    fun inspect(text: String): Result<SignInRequest>

    /**
     * Sign [request] with the held key and post the approval to its relay. Re-reads the link first,
     * so what is signed is exactly what [inspect] returned and the user saw.
     */
    suspend fun approve(request: SignInRequest): Result<Unit>

    /** Every app the account has approved, newest first. */
    suspend fun authorizedSessions(): Result<List<AuthorizedSession>>

    /** Revoke one app's grant. Refuses this device's own: that is sign-out, which lives in Settings. */
    suspend fun revoke(grantId: String): Result<Unit>
}

/** One question in the confirm quiz: which word belongs at [position] (1-based, as displayed). */
data class PhraseQuizQuestion(
    val position: Int,
    val options: List<String>,
    val answer: String,
)

data class PhraseQuiz(val questions: List<PhraseQuizQuestion>)

/** An encrypted recovery file, Base64 as the FFI returns it, plus the name to offer for it. */
data class RecoveryFileBlob(val base64: String, val fileName: String)

/** [chunksWritten] counts card chunks only; the manifest write is reported by [done]. */
data class PublishProgress(
    val chunksWritten: Int,
    val totalChunks: Int,
    val cardsWritten: Int,
    val totalCards: Int,
    val done: Boolean = false,
) {
    /** 0f..1f, reserving the last slice for the manifest write. */
    val fraction: Float
        get() = when {
            done -> 1f
            totalChunks <= 0 -> 0f
            else -> chunksWritten.toFloat() / (totalChunks + 1).toFloat()
        }
}

/**
 * A Pubky Ring authorisation in flight — two phases because an OS handoff sits between them.
 *
 * **The local-key paths deliberately do not use this**: they have no deeplink and no relay poll,
 * so an `authUrl` would be a field they have to lie about.
 */
interface AuthFlowHandle {
    val authUrl: String
    suspend fun complete(): Result<Session>
}

/**
 * A library split the way the screens show it — see [DeckRepository.listCached].
 *
 * The two lists are kept apart rather than merged because the library badges a followed deck and
 * Profile counts only what you own; a caller that wants the study queue merges them itself,
 * `distinctBy { it.id }`, since cloning a deck you follow puts the same id in both.
 */
data class CachedDecks(val owned: List<Deck>, val followed: List<Deck>)

/**
 * Deck persistence against the Pubky homeserver (canonical) and the local cache.
 *
 * Layout (Architecture.md §8.0):
 * ```
 * /pub/loopky/decks/{deckId}/manifest.json     — metadata + chunk table, no card index
 * /pub/loopky/decks/{deckId}/cards/{n}.json    — up to CHUNK_SIZE cards per record
 * /pub/loopky/decks/{deckId}/media/{sha256}.{ext}
 * ```
 */
@Suppress("TooManyFunctions")
interface DeckRepository {
    /**
     * Emits after every local mutation so deck lists can reload. Publish and delete happen on their
     * own destinations while the tab pages stay composed behind them, so without this a freshly
     * published deck does not appear until the process restarts.
     */
    val changes: SharedFlow<Unit>

    suspend fun getLocal(id: String): Deck?
    suspend fun fetchRemote(authorPubky: String, deckId: String): Result<Deck>
    suspend fun publish(deck: Deck, cards: List<Card>): Result<Deck>

    /**
     * [publish], reporting progress. A 20k-card import is ~201 uploads; a spinner cannot say how
     * far along that is. [onProgress] runs on the publishing coroutine, so keep it cheap.
     */
    suspend fun publish(
        deck: Deck,
        cards: List<Card>,
        onProgress: (PublishProgress) -> Unit,
    ): Result<Deck>

    /**
     * Write a deck's metadata without touching its cards — the cheap save for a rename, cover or
     * tag edit. Reconciles tag records too: they live apart from the manifest, so skipping them
     * would leave a dropped label indexed and a new one invisible (#47).
     */
    suspend fun updateMetadata(deck: Deck): Result<Deck>
    suspend fun delete(deckId: String): Result<Unit>

    /**
     * Add or replace a single card, rewriting only its chunk and patching that chunk's manifest
     * entry — ~63 KB against ~1.5 MB when the manifest carried every card. A new card appends to
     * the last chunk with room.
     */
    suspend fun upsertCard(deckId: String, card: Card): Result<Deck>

    /**
     * Append [cards] to the end of the deck, chunk by chunk rather than card by card.
     *
     * Looping [upsertCard] costs a chunk write **plus** a whole-manifest read-modify-write per
     * card, so it climbs with deck size: 60 writes for 30 cards where [publish] spends 2. That
     * made `import --resume` slower than the attempt that ran out of session (#165) — the recovery
     * mechanism made the failure it exists for more likely.
     *
     * **New cards only.** Ids already in the deck are rejected rather than duplicated; replacing a
     * card is [upsertCard].
     */
    suspend fun appendCards(deckId: String, cards: List<Card>): Result<Deck>

    /** Remove a single card, rewriting its chunk and patching the manifest. */
    suspend fun deleteCard(deckId: String, cardId: String): Result<Deck>

    /**
     * Move [cardId] to study position [toIndex] (0-based over the whole deck), rewriting only the
     * chunk it leaves and the one it lands in.
     *
     * Order travels on [Card.ord] and each chunk owns a private slice of the ord line, so a move
     * costs at most two chunk writes whatever the deck's size — the editor used to republish the
     * whole deck to move one row (#52). [toIndex] is read against the deck **without** the moved
     * card. Out of range clamps; a card the deck does not contain is a no-op.
     */
    suspend fun moveCard(deckId: String, cardId: String, toIndex: Int): Result<Deck>

    /**
     * Put the whole deck into the order of [cardIds], which has to name every card exactly once —
     * anything else fails before the first write.
     *
     * Card ids are kept, so nobody's review state moves. The deck is re-chunked into full records,
     * which also undoes the growth [moveCard] leaves in a landing chunk. Each changed record is
     * written twice so that no card is ever in none of them; a run that dies partway is finished
     * by calling this again with the same list, and a deck already in that order writes nothing.
     */
    suspend fun reorderCards(deckId: String, cardIds: List<String>): Result<Deck>

    /**
     * [reorderCards], calling [onProgress] with the chunk writes done and the total as each lands.
     * A 5,000-card deck is a hundred-odd writes over minutes, and a caller with nothing to show
     * cannot tell that from a hang (#480).
     */
    suspend fun reorderCards(
        deckId: String,
        cardIds: List<String>,
        onProgress: (written: Int, total: Int) -> Unit,
    ): Result<Deck> = reorderCards(deckId, cardIds)

    /**
     * Copy the blob [sha256] under [deckId]'s own media path and rewrite every ref carrying it, so
     * a clone stops depending on the original author's copy.
     *
     * Driven by [MediaRepository.pinnedFetches], so the bytes are already in hand. Rewriting the
     * record is the other half: without it the card keeps its `uri` and every session re-copies the
     * same blob.
     *
     * **Cache-only and best-effort** — there is no sha→card index, so finding the card any other
     * way means reading every chunk. Anything not cached is left to the deferred sweep (#53). A
     * no-op for a deck you do not own. A failure leaves a missing origin dangling rather than
     * writing it into the card, because a 404 today may be an outage tomorrow.
     */
    suspend fun rehostBlob(deckId: String, sha256: String): Result<Unit>

    /**
     * Re-host the blobs [rehostBlob] never sees, so a clone becomes fully self-contained (#53), at
     * most [maxChunks] chunks per call from the deck's persisted cursor.
     *
     * Budgeted in **chunks, not blobs**: finding media in ten of 200 chunks still costs 200 reads,
     * so a blob budget would never terminate. Resumable and idempotent — the chunk record is the
     * durable unit, the cursor is patched every [REHOST_MANIFEST_BATCH] chunks, and a re-hosted ref
     * no longer carries a `uri`. A no-op for a deck you do not own or one already
     * [Deck.mediaRehosted].
     */
    suspend fun rehostPendingMedia(
        deckId: String,
        maxChunks: Int = DEFAULT_REHOST_CHUNK_BUDGET,
    ): Result<RehostOutcome>

    /** Decks of yours whose media may still be pinned to another author. What the background job iterates. */
    suspend fun decksPendingRehost(): List<Deck>

    /**
     * Reclaim the holes card deletes leave in the chunk table, at most [maxMerges] per call (#51).
     *
     * Deletes shrink a chunk's `count` rather than resequencing, so a churned deck spreads over far
     * more records than its card count warrants — holes never break correctness, but opening the
     * deck costs a request per chunk. Each merge folds one neighbouring pair and drops the other,
     * so the pass converges; order is preserved inside the landing chunk's own `ord` range.
     *
     * Deliberately **not** on the delete path: it rewrites records followers have cached, and a
     * bulk delete would pay for a merge per card. A no-op for a deck you do not own.
     */
    suspend fun compactDeck(
        deckId: String,
        maxMerges: Int = DEFAULT_COMPACTION_MERGE_BUDGET,
    ): Result<CompactionOutcome>

    /** Answered from the manifests the listing already fetched, so asking costs no extra requests. */
    suspend fun decksPendingCompaction(): List<Deck>
    suspend fun listOwned(): List<Deck>

    /**
     * The library as this device last saw it, with no network call at all — or null before a
     * listing has ever succeeded here.
     *
     * For **first paint only**. A cold start otherwise shows a spinner for as long as a directory
     * listing plus a manifest GET per deck takes, and that is the first thing the user sees every
     * launch. The decks that come back carry no chunk table (see
     * [com.github.jvsena42.loopky.data.storage.DeckCacheStore]), so they may be rendered and never
     * written: anything that acts on one re-reads it through [listOwned] or [fetchRemote] first.
     */
    suspend fun listCached(): CachedDecks?

    /** Public decks for any author (read-only). Powers friend profiles + Discover. */
    suspend fun listByAuthor(authorPubky: String): List<Deck>

    /** Pull-only sync driven by the manifest `updated_at` diff. */
    suspend fun sync(deckId: String): Result<Deck>

    // ── Following someone else's deck (#33) ──────────────────────────────
    //
    // Here rather than on DiscoveryRepository, which owns *user* follows: [listFollowed] returns
    // decks that must merge with [listOwned] behind this one [changes] flow, [sync] resolves a
    // followed deck's author from the subscription record, and DiscoveryRepository already depends
    // on DeckRepository — so putting it there would make the cycle.
    //
    // Following subscribes to the owner's deck: you get their updates and cannot edit it. Copying
    // it into your own account is [clone], the opposite trade.

    /** Subscribe to [deck]. Idempotent: re-following overwrites one record. */
    suspend fun followDeck(deck: Deck): Result<Unit>

    /**
     * Drop the subscription, and only that. Review state stays: it is yours, not the author's, and
     * re-following must not reset your progress (Architecture.md §8.3).
     */
    suspend fun unfollowDeck(authorPubky: String, deckId: String): Result<Unit>

    /**
     * Unfollow every deck by [authorPubky], read off the subscription records rather than
     * [listFollowed] — which hides a blocked author's decks, the very ones a block has to drop.
     * Each deck on its own: one failed delete does not keep the rest.
     */
    suspend fun unfollowDecksBy(authorPubky: String): Result<Unit>

    suspend fun isFollowingDeck(deckId: String): Boolean

    /**
     * A visitor previewing a deck left for sign-in: remember it, so the account they come back
     * with already follows it. Device-local and one deck deep — the latest preview wins.
     */
    suspend fun rememberFollowForSignIn(authorPubky: String, deckId: String)

    /**
     * Follow the deck [rememberFollowForSignIn] stored, now that a session exists, and forget it.
     * Null when nothing was pending, or when the deck is the signed-in user's own. A deck that has
     * since disappeared is forgotten too; any other failure keeps it for the next session load.
     */
    suspend fun followPendingAfterSignIn(): Result<Deck?>

    /** Drop a remembered follow unapplied. Sign-out calls it, so it can never reach another account. */
    suspend fun forgetPendingFollow()

    /**
     * Decks you follow, from their authors' homeservers. An unreadable deck is dropped rather than
     * failing the call — an author deleting a deck must not empty your library — but a listing that
     * resolved nothing at all still throws.
     *
     * A blocked author's decks are left out (#577), here, in [listFollowedBy] and in [listCached],
     * so Home, Library, Profile, the recap and the study queue never show one — including a block
     * made as a mute on pubky.app, which unfollowed nothing.
     */
    suspend fun listFollowed(): List<Deck>

    /**
     * The decks [ownerPubky] follows, off their own `subscriptions/` records, so a visitor's profile
     * shows what that person studies and not only what they wrote. Same drop rule as [listFollowed].
     *
     * Delegates to [listFollowed] for the signed-in user, keeping the session subscription cache —
     * and a follow made a moment ago that the homeserver listing has not caught up with.
     */
    suspend fun listFollowedBy(ownerPubky: String): List<Deck>

    /** True when [deckId] is followed and its author has published changes since you last opened it. */
    suspend fun hasUpdate(deckId: String): Boolean

    /** No-op for decks you don't follow. */
    suspend fun markSeen(deck: Deck)

    /**
     * Change how **you** study a deck you follow, leaving the author's deck alone.
     *
     * Kept on your subscription record, so it syncs with the account and goes when you unfollow.
     * Only the opt-ins that differ from the author's are stored; the rest keep following theirs,
     * and passing the author's own values back clears the record's overrides entirely. Every read
     * of the deck through this repository then carries [features] in its `…Enabled` fields, with
     * [Deck.authorStudy] holding what the author chose.
     *
     * Fails for a deck you do not follow — your own deck's opt-ins are its manifest's.
     */
    suspend fun customizeStudy(deckId: String, features: StudyFeatures): Result<Deck>

    /**
     * Copy [source] into your own account as an independent deck: new deck id, new card ids, you as
     * author, [title] as its name, `source` provenance pointing back.
     *
     * A fork, not a subscription — it never receives the original's later edits, and editing it
     * never touches the original. **New card ids are what keep SRS state from bleeding** between
     * the copies. Media is copied **by reference** (see [absolutizedTo], [MediaRepository.rehost]),
     * so cloning an Anki-sized deck stays instant. Commits through [publish]; unfollows [source].
     *
     * The copy carries the opt-ins [source] was being studied with, your own included, and **no
     * cover**: the picture and emoji are how the author's deck is recognised, and a copy wearing
     * them is the original's twin in a library that still lists the original's author elsewhere.
     *
     * [title] is required and **never defaulted to the source's**: the copy lands in a library that
     * already holds the deck it forked, and two identical titles there are indistinguishable. A
     * blank one fails the call rather than falling back.
     */
    suspend fun clone(source: Deck, title: String): Result<Deck>
}

/**
 * Chunk reads and raw chunk writes — deliberately chunk-shaped rather than card-shaped.
 *
 * Single-card mutations are **not** here: writing a chunk also has to move the manifest's
 * `chunks[n].updated_at` and `card_count`, and splitting those across classes is what let the old
 * per-card layout drift. Use [DeckRepository.upsertCard] / [DeckRepository.deleteCard].
 */
interface CardRepository {
    /** Whatever this session has already loaded or written, in study order. Empty on a cold cache. */
    suspend fun listByDeck(deckId: String): List<Card>

    /**
     * The deck's cards from *its author's* homeserver, refreshing the cache — not limited to decks
     * you own, which is what makes a shared deck browsable. Chunks whose `updated_at` has not moved
     * are not re-fetched. One unreadable chunk keeps its cached cards; failing to read *any* fails
     * the call rather than passing off an empty deck as real.
     */
    suspend fun fetchByDeck(deck: Deck): Result<List<Card>>

    suspend fun get(deckId: String, cardId: String): Card?

    /** Overwrite one chunk record; an empty [cards] deletes it. Caller updates the manifest. */
    suspend fun writeChunk(deckId: String, chunk: Int, cards: List<Card>): Result<Unit>

    /** Read a single chunk of [deck] from its author's homeserver, caching what it finds. */
    suspend fun readChunk(deck: Deck, chunk: Int): Result<List<Card>>

    /**
     * Which chunk holds [cardId], or null if this session hasn't seen it. Recorded as chunks are
     * read or written — without it, locating a card to edit means reading every chunk in the deck.
     */
    suspend fun chunkOf(deckId: String, cardId: String): Int?

    /** Drop a card from the in-memory cache without touching the homeserver. */
    suspend fun evict(deckId: String, cardId: String)
}

/**
 * The approval half of onboarding: obtaining a signup token so a new pubky can be given an account.
 * Owns the in-flight signup as a process singleton, the way [ImportRepository] owns the paste draft.
 *
 * Stops at the token deliberately — redeeming it is [IdentityRepository.beginSignUp], whose
 * completion path is the one sign-in already uses.
 */
interface SignupRepository {
    /**
     * Which approval methods this device can use. Never fails: a method Homegate could not be asked
     * about reports [MethodAvailability.Unknown] and is offered anyway, since hiding the only route
     * into the app because a probe timed out is worse than letting the method explain itself.
     */
    suspend fun availability(): SignupAvailability

    /** Ask Homegate to text a verification code. */
    suspend fun sendSmsCode(phoneNumber: String): Result<Unit>

    /**
     * Exchange an SMS code for a token, persisting it **inside this call**: the user's SMS attempt
     * is already spent, so there must be no window where the token exists only in memory. Same for
     * [awaitInvoice] and [redeemInviteCode].
     */
    suspend fun redeemSmsCode(phoneNumber: String, code: String): Result<PendingSignup.Redeemable>

    /** Create a Lightning invoice to pay for a token. */
    suspend fun createInvoice(): Result<LnInvoice>

    /** Wait for [invoice] to be paid, persisting the resulting token before returning. */
    suspend fun awaitInvoice(invoice: LnInvoice): Result<PendingSignup.Redeemable>

    /**
     * An outstanding invoice to go back to waiting on. Paying happens in another app, so Loopky may
     * be killed for the whole of it; resuming beats issuing a second invoice, which would leave a
     * payment made with nothing listening. Null once expired, discarding the record.
     */
    suspend fun resumableInvoice(): LnInvoice?

    /**
     * The number a code was already texted to. Sending spends one of two verifications per week, so
     * a return must land on the code field with the number intact rather than invite a second one.
     */
    suspend fun resumableSmsPhoneNumber(): String?

    /**
     * Accept a hand-issued invite code. No Homegate call, so there is no homeserver to learn and
     * the configured environment's default is used. Shape is checked locally, so a typo costs no
     * round trip.
     */
    suspend fun redeemInviteCode(code: String): Result<PendingSignup.Redeemable>

    /**
     * The token waiting to be spent. The single source of truth for "a signup is in flight" — a
     * non-null value on a cold start means the user paid before dying somewhere, and should be
     * returned to the hand-off rather than charged twice.
     */
    val pending: Flow<PendingSignup?>

    /** Only on proof it was redeemed — see [SignupTokenStore.clear]. */
    suspend fun clearPending()
}

/** What [SignupRepository.availability] found. */
data class SignupAvailability(
    val sms: MethodAvailability,
    val lightning: MethodAvailability,
)

interface ImportRepository {
    fun currentDraft(): ImportDraft?

    /** [separator] overrides auto-detection (spec §5.2 "tap to change"); null auto-detects. */
    suspend fun parse(rawText: String, separator: Separator? = null): Result<ImportDraft>

    /**
     * [parse] with file-sized limits, for an exported deck rather than a paste. Anki's plain-text
     * export is tab-separated, which spec §6 rule 3 already handles — the same parser, not a second
     * one. What differs is the caps: a 20k-card export is ~2 MB and has no business in the paste box.
     *
     * The result skips swipe-triage for a summary screen; nobody swipes 20,000 cards. Rows missing
     * a side are discarded rather than kept, since there is no triage step to fix them in.
     *
     * [suggestedTitle] prefills the commit screen, travelling on the draft like the rest of this
     * handoff. [parse] takes none, which is what keeps a paste's title empty by construction.
     */
    suspend fun parseBulk(
        rawText: String,
        separator: Separator? = null,
        suggestedTitle: String? = null,
    ): Result<ImportDraft>

    /**
     * [parseBulk] for a source that already knows its own structure. An `.apkg` is typed notes with
     * named fields and media blobs; rendering those to tab-separated text threw away exactly what
     * the file knew (#96). Splitting is the only step this skips — dedupe, caps, truncation
     * reporting and the drop-incomplete policy are the same body.
     *
     * Row images are attached here rather than by the caller because dedupe renumbers rows.
     */
    suspend fun parseBulkNotes(
        notes: List<BulkNote>,
        suggestedTitle: String? = null,
        suggestedDescription: String? = null,
        suggestedTags: List<String> = emptyList(),
        suggestsReverse: Boolean = false,
    ): Result<ImportDraft>

    /** Per-row keep/discard decisions made during triage (default [TriageDecision.Keep]). */
    fun decisions(): Map<Int, TriageDecision>
    fun setDecision(rowIndex: Int, decision: TriageDecision)

    /** Override a draft row's front/back text (triage edit). */
    fun updateRow(rowIndex: Int, front: String, back: String)

    /** `null` clears it. */
    fun setRowImage(rowIndex: Int, isFront: Boolean, image: DraftCardImage?)

    /** The image attached to a draft card side during triage, if any. */
    fun rowImage(rowIndex: Int, isFront: Boolean): DraftCardImage?

    /** The rows kept after triage, with any edits applied. */
    fun keptRows(): List<ParsedRow>

    /**
     * The Community deck request this import answers, set when the import started from that
     * request's "Make this deck". It travels with the draft and nowhere else: a new parse or
     * [clear] drops it, so a deck published from any other import never replies to a request.
     */
    fun answerRequest(request: PubkyUri?)
    fun answeringRequest(): PubkyUri?

    fun clear()
}

/**
 * Tagging via the pubky-app-specs tag primitive: records on the tagger's homeserver, indexed
 * network-wide by Nexus. Any URI can be a subject. Local tag filtering over visible decks stays on
 * [DiscoveryRepository.decksByTag].
 *
 * The impl picks the record's namespace from the subject, which decides how Nexus indexes it —
 * see [TagRepositoryImpl] and Architecture.md §7.7.
 */
interface TagRepository {
    /** User-authored labels. Fails for [ReservedTags] — those are Loopky's, not the user's. */
    suspend fun putTag(subjectUri: PubkyUri, tag: Tag): Result<Unit>
    suspend fun removeTag(subjectUri: PubkyUri, tag: Tag): Result<Unit>

    /**
     * Write one of Loopky's own index labels, so the reserved namespace has exactly one door a
     * user-entered label can never come through. Fails for anything outside [ReservedTags.ALL].
     * Idempotent: tag ids are content-derived.
     */
    suspend fun putReservedTag(subjectUri: PubkyUri, tag: Tag): Result<Unit>
    suspend fun removeReservedTag(subjectUri: PubkyUri, tag: Tag): Result<Unit>

    /**
     * Topic labels carried by Loopky decks network-wide, most-decks-first — the Discover chip row.
     *
     * Aggregated client-side because deck tags index as *resources* and `/v0/tags/hot` only sees
     * `Post|User` targets (§7.7 point 3). [ReservedTags] labels are excluded. An unreachable
     * indexer is a failure, never an empty list: "nothing is trending" and "could not ask" must
     * not read the same (#212).
     *
     * Sees only the top [sampleSize] decks by tagger count, so a topic living solely on an unpopular
     * deck is invisible — the ceiling of aggregating client-side (#58).
     */
    suspend fun trendingDeckTags(
        sampleSize: Int = DEFAULT_DECK_TAG_SAMPLE,
        limit: Int = DEFAULT_DECK_TAG_LIMIT,
    ): Result<List<Tag>>

    /**
     * Loopky subjects carrying [tag] network-wide — the read that makes a deck findable by someone
     * who follows nobody.
     *
     * [skip] is an offset into the indexer's raw sorted set, so a page routinely comes back shorter
     * than [limit] with more behind it; only an *empty* page means the end. Paging requires
     * [NexusResourceSorting.Timeline] — see that enum for why.
     *
     * **Throws when the indexer is unreachable**, like [usersTagged] and for the same reason: "the
     * indexer did not answer" and "nobody carries this label" are different facts, and swallowing
     * the first rendered an offline device as "Nothing published here yet" — a claim about the
     * world, stated confidently, with no way to retry (#321). Callers that genuinely have no error
     * state to show must swallow it themselves, visibly.
     *
     * Untrusted: anyone can tag any URI. Callers must verify a subject resolves to what the label
     * claims — see [DiscoveryRepository.decksByTagGlobal].
     */
    suspend fun taggedSubjects(
        tag: Tag,
        limit: Int = DEFAULT_TAGGED_LIMIT,
        skip: Int = 0,
        sorting: NexusResourceSorting = NexusResourceSorting.TaggersCount,
    ): List<TaggedSubject>

    /**
     * Pubkys whose **profile** carries [tag]; for [ReservedTags.USER] this is the account directory.
     *
     * Throws rather than swallowing, unlike the other indexer reads: "the indexer does not offer
     * this query" and "nobody carries this label" are different answers, and an indexer older than
     * pubky/pubky-nexus#1030 answers 404, which is not evidence about the network (#134).
     *
     * Untrusted: a stranger can label someone else's profile. Confirm with [isSelfTagged].
     */
    suspend fun usersTagged(tag: Tag, limit: Int = DEFAULT_TAGGERS_LIMIT): List<String>

    /**
     * Authors of the posts carrying [tag]. The post tag index is the only one of Loopky's that Nexus
     * admits to the global tag graph (§7.7 point 5), and a post key carries its author, so this
     * costs one request and no post fetches. Empty on indexer failure.
     */
    suspend fun postAuthorsTagged(tag: Tag, limit: Int = DEFAULT_POST_AUTHOR_LIMIT): List<String>

    /** Separates an account announcing itself from someone else labelling it. */
    suspend fun isSelfTagged(pubky: String, tag: Tag): Boolean

    /**
     * Distinct taggers per label on [subjectUri] — "N people follow this deck" without aggregating
     * anything. Empty when unindexed or unreachable. Approximate by nature (indexer lag, spam):
     * fine to display, never to gate on.
     */
    suspend fun taggerCounts(subjectUri: PubkyUri): Map<Tag, Int>

    companion object {
        const val DEFAULT_TAGGED_LIMIT = 30
        const val DEFAULT_TAGGERS_LIMIT = 20

        /** Many posts per author, so it is asked wider than it yields. */
        const val DEFAULT_POST_AUTHOR_LIMIT = 100

        /** One indexer page. The resource stream caps at 100; 50 is broad coverage for one request. */
        const val DEFAULT_DECK_TAG_SAMPLE = 50

        /** Chips that fill a scrollable row without becoming a wall. */
        const val DEFAULT_DECK_TAG_LIMIT = 12
    }
}

/** A URI carrying a tag, as the indexer reports it. */
data class TaggedSubject(
    val uri: PubkyUri,
    /** Capped by the indexer — count with [taggersCount], not `taggers.size`. */
    val taggers: List<String>,
    val taggersCount: Int,
    /**
     * False when the indexer cut the asked-for label from the subject's tag list (it keeps five),
     * so [taggersCount] is the subject's total over every label instead. Read
     * [TagRepository.taggerCounts] where the label's own count matters.
     */
    val countIsForLabel: Boolean = true,
)

/**
 * One page of a global browse, with the cursor that resumes it.
 *
 * [hasMore] is not `decks.size == limit`: a full page can be the last one, and a short page can have
 * plenty behind it — verification drops entries, and the indexer drops others of its own. Only the
 * repository knows which, so it says so here rather than leaving callers to infer it.
 *
 * A plain `Int` cursor rather than a `value class` — one is erased to its underlying type at a
 * parameter position but boxed inside a list, so it cannot make the round trip back through Swift.
 */
data class DeckPage(
    val decks: List<Deck>,
    val nextCursor: Int,
    val hasMore: Boolean,
) {
    companion object {
        /** The cursor a first page is asked for with. */
        const val START = 0
    }
}

/** A deck offered by [DiscoveryRepository.recommendedDecks], with how many people follow it. */
data class RecommendedDeck(
    val deck: Deck,
    val followerCount: Int,
)

/** One page of suggested people. [nextCursor] indexes candidates, not the people returned. */
data class PeoplePage(
    val people: List<PubkyIdentity>,
    val nextCursor: Int,
    val hasMore: Boolean,
) {
    companion object {
        const val START = 0
    }
}

/** One [DiscoveryRepository.blockUser] or [DiscoveryRepository.unblockUser] that went through. */
data class BlockChange(val pubky: String, val isBlocked: Boolean)

/**
 * Social graph + discovery. Follows use the pubky.app native primitive; the repo owns follow/unfollow
 * and feed building. [decksByTag] is a local filter over decks the user can already reach;
 * [decksByTagGlobal] is the indexer-backed one.
 */
interface DiscoveryRepository {
    /** Pubkys the current user follows. */
    suspend fun following(): List<String>
    suspend fun isFollowing(pubky: String): Boolean
    suspend fun followUser(pubky: String): Result<Unit>
    suspend fun unfollowUser(pubky: String): Result<Unit>

    /**
     * Pubkys the signed-in user has blocked; empty for a guest.
     *
     * A block is pubky.app's mute record (`/pub/pubky.app/mutes/{pubky}`), so the list is shared
     * with pubky.app in both directions. Every read on this interface leaves a blocked account
     * out — its decks, its profile and its place in anyone's follow list — so a screen never has
     * to filter for itself (#577).
     *
     * Throws when the homeserver cannot be read, like [following]. The filtering reads inside this
     * repository degrade to "nobody blocked" instead, so an outage cannot empty Discover.
     */
    suspend fun blocked(): Set<String>
    suspend fun isBlocked(pubky: String): Boolean

    /**
     * Block [pubky]: write the mute record, then unfollow them and every deck of theirs the user
     * follows, so nothing of theirs is left on Home or in Library.
     *
     * The unfollows are best-effort and come **after** the record: the block is what was asked
     * for, and a failed unfollow must not undo it. They are not restored by [unblockUser].
     * Refuses the signed-in account's own pubky.
     */
    suspend fun blockUser(pubky: String): Result<Unit>
    suspend fun unblockUser(pubky: String): Result<Unit>

    /**
     * Report [subject] to pubky.app's moderators, then tag the account's profile
     * [ReservedTags.REPORTED] and block it (#577). Fails only when the report itself does not
     * arrive; the tag is best-effort, and a block that fails comes back as
     * [ReportOutcome.blocked] false. A deck report blocks the deck's author. Refuses the signed-in
     * account's own pubky.
     */
    suspend fun report(subject: ReportSubject, issue: ReportIssue, details: String): Result<ReportOutcome>

    /**
     * Why [pubky] is hidden from discovery, for a profile or deck reached by a link: pubky.app's
     * moderation bot flagged it (for every reader), or someone the signed-in reader follows
     * reported it. Null for the reader's own account and on any failure.
     */
    suspend fun hiddenReason(pubky: String): HiddenReason?

    /** The accounts [blocked] names, as profiles — a bare pubky where one does not resolve. */
    suspend fun blockedProfiles(): List<PubkyIdentity>

    /**
     * Emits after every successful [blockUser] and [unblockUser], so a screen already showing a
     * blocked account's decks can drop them without reloading.
     */
    val blockChanges: SharedFlow<BlockChange>

    /**
     * Write [announcement] to the user's pubky.app feed as a post, returning the post's URI.
     *
     * **Announcing is not publishing.** The deck is already public; this only tells the user's
     * followers it exists, which is why it is opt-in per action behind [AppPreferences.shareOnPubky]
     * and never a side effect of creating, following or cloning. Fails without writing anything when
     * that is off — the gate is on the write, not a rule three ViewModels each have to remember.
     *
     * A `pubky.app` post rather than a Loopky record because Nexus indexes posts into the global
     * graph; a deck manifest can only be a generic resource, which no cross-app feed reads (§7.7).
     *
     * **Best-effort by contract**: a failure is cosmetic, and callers must never roll the action back.
     */
    suspend fun announceDeck(announcement: DeckAnnouncement): Result<PubkyUri>

    /**
     * Post the user's yearly recap to their pubky.app feed: [content] as written, linking [url].
     *
     * **Not gated by [AppPreferences.shareOnPubky]**, unlike [announceDeck]. That preference
     * silences an offer the app makes unprompted; this is only ever reached from a "Post on Pubky"
     * button, behind a preview of exactly what will be written.
     *
     * The post is labelled [ReservedTags.RECAP], best-effort: a failed label never fails the post.
     */
    suspend fun postRecap(content: String, url: String): Result<PubkyUri>

    /**
     * Post a request for a deck to the user's pubky.app feed: [content] as written (see
     * [DeckRequests.compose]), labelled with every one of [DeckRequests.TAGS].
     *
     * Not gated by [AppPreferences.shareOnPubky], for the same reason as [postRecap]: it is only
     * reached from an explicit "Post request" button over a preview.
     *
     * **The labels are not best-effort here**, unlike the recap's: a request is found by its tags
     * and by nothing else, so an unlabelled one is a request nobody will ever read. When a label
     * fails, the post is deleted again and the call fails, so a retry writes one request, not two.
     */
    suspend fun postDeckRequest(content: String): Result<PubkyUri>

    /**
     * The Loopky accounts [pubky] follows, as resolved profiles — filtered to accounts that
     * announced themselves with [ReservedTags.USER], since the follow graph is shared with the whole
     * network and most of it has never opened Loopky.
     *
     * Read from the homeserver rather than the indexer: a follow record lives on the follower's own
     * homeserver, so this direction is first-hand and reflects a follow made seconds ago.
     */
    suspend fun followingProfiles(pubky: String): List<PubkyIdentity>

    /**
     * The Loopky accounts that follow [pubky], same filter as [followingProfiles]. Indexer-backed of
     * necessity — the records live on each follower's homeserver — which makes the input untrusted,
     * so entries are verified before being returned.
     */
    suspend fun followerProfiles(pubky: String): List<PubkyIdentity>

    /**
     * Decks published by people the user follows, newest first. Never the user's own, even if they
     * follow themselves — Library is where those live.
     */
    suspend fun decksFromFollowing(): List<Deck>

    /** Visible decks (following + own) carrying [tag]. */
    suspend fun decksByTag(tag: Tag): List<Deck>

    /**
     * Decks carrying [tag] anywhere on the network, most-tagged first, no follow needed. Entries are
     * verified before being returned: the URI has to be a deck manifest, the tagger its author, and
     * the manifest has to fetch and parse. The signed-in account's own decks are dropped too — not
     * for trust, but because Library already lists them.
     *
     * Pass [ReservedTags.DECK] to browse every Loopky deck.
     */
    suspend fun decksByTagGlobal(
        tag: Tag,
        limit: Int = TagRepository.DEFAULT_TAGGED_LIMIT,
    ): List<Deck> = decksByTagGlobalPage(tag, limit).decks

    /**
     * One page of [decksByTagGlobal], resumable via [DeckPage.nextCursor].
     *
     * **Fills the page.** Verification drops entries — your own decks, a URI that is not a manifest,
     * a manifest that will not fetch — and spending [limit] at the indexer meant the screen showed
     * whatever survived: measured at 11 tiles of a 12-deck ask on staging, and 5 for the account
     * that had published 30 of the network's 71 decks. So this reads further pages from the indexer
     * until it has [limit] verified decks, the indexer runs out, or it hits its own request ceiling
     * (#321).
     *
     * Ordered newest-first ([NexusResourceSorting.Timeline]), which is the only order that survives
     * a cursor. Pass [DeckPage.START] for the first page and the previous page's [DeckPage.nextCursor]
     * after that.
     *
     * **Throws when the indexer is unreachable** — see [TagRepository.taggedSubjects]. An empty page
     * means the network has nothing more to show; it never means the read failed.
     *
     * [alsoTagged] narrows the page to decks whose manifest carries every one of those tags as well
     * (an AND). The indexer cannot do it: a comma list in `tags=` is a union, and each resource's
     * tag list comes back cut at five. So the cursor still indexes [tag]'s own index, and a filtered
     * page can be short or empty with [DeckPage.hasMore] still true — pass the narrowest tag as [tag].
     */
    suspend fun decksByTagGlobalPage(
        tag: Tag,
        limit: Int = TagRepository.DEFAULT_TAGGED_LIMIT,
        cursor: Int = DeckPage.START,
        alsoTagged: Set<Tag> = emptySet(),
    ): DeckPage

    /**
     * Decks to offer someone with nothing to study, most-followed first.
     *
     * Decks tagged with [languageCode]'s language label (`"portuguese"` for `pt-BR`, see
     * [LanguageTags]) come first; when there are fewer than [limit] of them the rest of the network
     * tops the list up, also most-followed first. "Followed" is the tagger count of
     * [ReservedTags.FOLLOWED] on the manifest, read off that label's index; the whole tag is
     * ranked before any manifest is fetched, because the indexer lists it newest-first and its own
     * popularity sort counts every label and is gone from newer builds (see `NexusResourceSorting`).
     *
     * Never throws — an empty list means nothing to recommend or an unreachable indexer, and the
     * caller hides the section either way rather than claiming the network is empty.
     */
    suspend fun recommendedDecks(
        languageCode: String?,
        limit: Int = DEFAULT_RECOMMENDED_DECKS_LIMIT,
    ): List<RecommendedDeck>

    /**
     * Accounts that announced themselves as Loopky users, excluding the signed-in one — the
     * suggested-people source for someone who follows nobody. Kept only if the account self-tagged
     * (tagger == subject); a profile that does not resolve downgrades to a bare pubky rather than
     * being dropped, since the self-tag is the proof and `profile.json` is a record signing up never
     * had to write. Requiring it kept 4 of 10 staging candidates.
     *
     * Candidates are unioned from three indexer reads, because no single one sees every account
     * (#134): [TagRepository.usersTagged] (the direct answer, and the only one reaching an account
     * that never published, but not deployed everywhere); deck manifests carrying
     * [ReservedTags.DECK] (free from a read global browse already makes); and
     * [TagRepository.postAuthorsTagged] (reaches someone whose manifest failed to index).
     */
    suspend fun loopkyUsers(
        limit: Int = TagRepository.DEFAULT_TAGGERS_LIMIT,
    ): List<PubkyIdentity>

    /**
     * Loopky accounts matching a typed [query]: a display-name prefix, or the first characters of a
     * pubky. Held to the same self-tag bar as [loopkyUsers] — Nexus indexes every pubky.app profile,
     * so without the filter a common name returns strangers with nothing to do on their screen. A
     * *whole* pubky needs no search and is opened directly. Never throws.
     */
    suspend fun searchPeople(
        query: String,
        limit: Int = DEFAULT_SEARCH_PEOPLE_LIMIT,
    ): List<PubkyIdentity>

    /**
     * Published decks matching a typed [query] by title, tag or author pubky, best match first.
     *
     * Nexus indexes deck *tags*, not titles — nothing crawls a manifest's contents — so this matches
     * against manifests the client has actually fetched: a sample of the network, not the whole of
     * it. A deck outside that sample is not findable until something indexes titles. Never throws —
     * a search box has no error state, so an unreachable indexer degrades to the local sample.
     */
    suspend fun searchDecks(
        query: String,
        limit: Int = DEFAULT_SEARCH_DECKS_LIMIT,
    ): List<Deck>

    /**
     * People worth showing to someone who follows nobody: the [loopkyUsers] directory, then the
     * authors of [seedDecks] — pass the decks global browse already fetched.
     *
     * The seed authors are not redundant: a published author whose self-tag never got written is
     * dropped by [loopkyUsers] and picked up here. They are already corroborated by a fetched
     * manifest, so one with no profile is kept under a bare pubky rather than dropped.
     *
     * Excludes the signed-in user and anyone already followed.
     */
    suspend fun suggestedPeople(
        seedDecks: List<Deck>,
        limit: Int = DEFAULT_SUGGESTED_PEOPLE_LIMIT,
    ): List<PubkyIdentity> = suggestedPeoplePage(seedDecks, limit).people

    /**
     * One page of [suggestedPeople], resumable via [PeoplePage.nextCursor].
     *
     * The cursor indexes the **candidate** list, not the people returned, because the candidates are
     * cheap and the verification is not: the union of the three directory reads costs three requests
     * once per session, while each candidate then costs a self-tag check plus a profile fetch. So the
     * union is built once and cached, and a page walks further down it until [limit] accounts verify.
     *
     * [seedDecks] authors are appended to the candidate list the first time they are seen, so a page
     * loaded after browse has fetched more decks can reach authors the directory reads never named.
     * Never throws.
     */
    suspend fun suggestedPeoplePage(
        seedDecks: List<Deck>,
        limit: Int = DEFAULT_SUGGESTED_PEOPLE_LIMIT,
        cursor: Int = PeoplePage.START,
    ): PeoplePage

    companion object {
        /** A horizontal strip; enough to scroll, few enough to resolve quickly. */
        const val DEFAULT_SUGGESTED_PEOPLE_LIMIT = 12

        /** Two rows of a phone grid, one of a tablet's. */
        const val DEFAULT_RECOMMENDED_DECKS_LIMIT = 6

        /** Every candidate costs a self-tag check plus a profile fetch. */
        const val DEFAULT_SEARCH_PEOPLE_LIMIT = 10

        /** Two columns, five rows. */
        const val DEFAULT_SEARCH_DECKS_LIMIT = 10

        /**
         * How many decks the title search matches against. Each is a manifest fetch the first time a
         * session searches, so this is the wait before the first result; later queries reuse it.
         */
        const val SEARCH_DECK_SAMPLE = 30

        /** Below this a query matches nearly everything, and a pubky prefix is not yet a prefix. */
        const val MIN_SEARCH_QUERY_LENGTH = 2

        /**
         * Asked far wider than the directory it feeds: one author publishes many decks, so this
         * collapses hard.
         */
        const val DIRECTORY_DECK_SAMPLE = 100

        /**
         * How many candidate pubkys the paged people strip builds its roll from.
         *
         * Wider than any one page, because the roll is built once per session and every page after
         * the first is then free of indexer round-trips — only the per-candidate verification costs
         * anything, and that is what the cursor exists to spread out.
         */
        const val DIRECTORY_CANDIDATE_LIMIT = 200

        /**
         * Every candidate costs an indexer round-trip to decide whether it is a Loopky account, and a
         * long-standing pubky.app account can be followed by hundreds. Beyond this the tail is cut.
         */
        const val MAX_FOLLOW_CANDIDATES = 60

        /**
         * How many followed accounts [decksFromFollowing] asks for decks.
         *
         * Separate from [MAX_FOLLOW_CANDIDATES] despite the matching value: that budget buys indexer
         * queries, this one a pkarr resolution plus a homeserver `list` per author. Since Nexus
         * indexes a single homeserver, an account arriving from the shared pubky.app graph follows
         * hundreds hosted on that same server — so this also keeps opening Discover from becoming a
         * burst against one host. Beyond this the tail is cut, and [decksFromFollowing] logs it.
         */
        const val MAX_FOLLOWED_DECK_AUTHORS = 60
    }
}

// TooManyFunctions: the queue, the counters, the buffer and the flush are one subject with one
// lifecycle; splitting them would only make callers hold two handles to the same cache.
/**
 * The Community tab: pubky.app posts labelled [ReservedTags.COMMUNITY] by their own author, their
 * reply threads, and the user's own posts and replies (Architecture.md §7.11).
 *
 * Everything read comes from the indexer and is untrusted: a post counts only when its author wrote
 * the label, and posts and replies by blocked, moderated or followee-reported accounts are left out,
 * as every discovery read does.
 */
interface CommunityRepository {
    /**
     * One page of [filter]'s feed, newest first, starting at [cursor] (null for the top). [topic]
     * keeps only posts that also carry that label; the indexer can only OR labels, so this side
     * does the AND and may read several indexer pages to fill one.
     */
    suspend fun feed(filter: CommunityFilter, topic: Tag? = null, cursor: Long? = null): Result<CommunityPage>

    /** The post at [uri] and its replies, [CommunityLimits.MAX_THREAD_DEPTH] levels deep. */
    suspend fun thread(uri: PubkyUri): Result<ThreadNode>

    /** Posts [text] labelled [ReservedTags.COMMUNITY] and [topics]; without the community label nothing is left behind. */
    suspend fun publish(text: String, topics: List<Tag>): Result<CommunityPost>

    /** A reply to [parent], never labelled for the feed. */
    suspend fun reply(parent: PubkyUri, text: String): Result<CommunityPost>

    /** Replaces the text of one of the user's own posts or replies. */
    suspend fun edit(post: CommunityPost, text: String): Result<CommunityPost>

    suspend fun delete(post: CommunityPost): Result<Unit>

    /**
     * The user's own posts announcing their deck [deckId], for a deck that was just deleted: each
     * still links to it. From the indexer, so a post made seconds ago may be missing.
     */
    suspend fun announcementsOf(deckId: String): Result<List<CommunityPost>>

    /** An ordinary label on anyone's post; a reserved one is refused, as [TagRepository.putTag] refuses it. */
    suspend fun addTag(post: CommunityPost, tag: Tag): Result<Unit>

    suspend fun removeTag(post: CommunityPost, tag: Tag): Result<Unit>

    /**
     * Whether [pubky] has a Loopky profile, i.e. labelled their own profile [ReservedTags.USER]. A
     * failure is not a "no": the caller must not offer pubky.app's profile because the indexer
     * was down.
     */
    suspend fun isLoopkyUser(pubky: String): Result<Boolean>

    /**
     * Writes the user's saved pubky.app feed of the community once per account, so it also shows
     * in pubky.app. Best-effort: nothing in Loopky reads it.
     */
    suspend fun ensureFeedRecord(): Result<Unit>

    /**
     * Tells every Community screen that the user just blocked [pubky], so each drops their posts.
     * Reporting blocks from a sheet the screens do not share; this is how the others hear of it.
     */
    fun accountBlocked(pubky: String)

    /** The user's own writes, so a screen can show them before the indexer catches up. */
    val changes: SharedFlow<CommunityChange>
}

/** A write the user made through [CommunityRepository]. */
sealed interface CommunityChange {
    data class Published(val post: CommunityPost) : CommunityChange
    data class Replied(val parent: PubkyUri, val reply: CommunityPost) : CommunityChange
    data class Edited(val post: CommunityPost) : CommunityChange
    data class Deleted(val uri: PubkyUri, val parent: PubkyUri? = null) : CommunityChange
    data class Blocked(val pubky: String) : CommunityChange
}

/**
 * Spaced-repetition state, Pubky-backed with an in-memory session cache. Records live at
 * `/pub/loopky/decks/{deckId}/srs/{cardId}.json`. The repo owns grading — the scheduler is invoked
 * here, not in ViewModels.
 */
@Suppress("TooManyFunctions")
interface SrsRepository {
    /**
     * Emits the deck id of every review state write, so screens showing due counts can reload.
     * Studying happens on its own destination while Home and DeckDetail stay composed behind it.
     */
    val changes: SharedFlow<String>

    /**
     * Emits when a background [flushAsync] fails, so the study screen can say so. Without it a full
     * homeserver was silent by construction: the reviews went back into an in-memory dirty set,
     * every retry hit the same 507, and the set died with the process — the user studied a whole
     * session, watched the counters move, and lost it with no error at any point (#91).
     *
     * Replayed, because the failing flush is usually the one started as the screen goes away, until
     * a later flush saves everything.
     */
    val flushFailures: SharedFlow<ErrorReason>

    /**
     * The whole study queue across every studiable deck: cards actually due first, soonest first,
     * then never-seen cards.
     *
     * New cards are included but are **not** "due" (see [isNew]). Nothing here is capped by the
     * new-cards-per-day goal; that is a goal, not a limit, and withholding cards is what it must
     * not do.
     */
    suspend fun dueToday(): List<Card>

    /** One deck's study queue, ordered the same way [dueToday] orders the whole of it. */
    suspend fun dueForDeck(deckId: String): List<Card>

    /**
     * Due and new counts for one deck. The halves are separate because one number could not tell
     * "you are behind on 1669 reviews" from "this deck has 1669 cards you have never met" — and it
     * reported the second as the first, which made a fresh import unopenable (#101 §7).
     */
    suspend fun countsForDeck(deckId: String): DeckCounts

    /**
     * [countsForDeck] for every studiable deck, keyed by deck id — the same read [dueToday] performs
     * without materialising a queue of every card just to take its size.
     *
     * [decks] is the library the caller has **already** listed this pass, and passing it is what
     * stops a screen paying for that listing twice: without it this re-lists owned and followed
     * decks itself, and then re-syncs each of their manifests — on Home, the same two listings and
     * the same manifest GET per deck that `load()` had just made, doubling the round trips behind
     * the spinner. Omit it only where the caller has nothing to hand over.
     */
    suspend fun countsToday(decks: List<Deck>? = null): Map<String, DeckCounts>

    /**
     * How far [cardIds] have been carried toward maturity, or null if the state could not be read.
     *
     * Here rather than in the ViewModel because the maturity threshold is a *setting* (see
     * [maturityThresholdDays]) and this repository holds both the states and the settings. Null
     * means "the read failed" and must render as unknown, never as zero.
     */
    suspend fun mastery(deckId: String, cardIds: List<String>): DeckMastery?

    /**
     * When the soonest not-yet-due card comes up, or null if nothing is scheduled. Lets Home say
     * "next review in 4h" instead of showing an empty queue with no explanation.
     */
    suspend fun nextDueAt(): Long?

    /** Cached review state for a card, if it has been loaded this session. */
    suspend fun stateFor(deckId: String, cardId: String): SrsState?

    /**
     * The bulk form of [stateFor]: counting due or mature cards means asking about every card, and
     * doing that one [stateFor] at a time costs a lock acquisition per card.
     */
    suspend fun statesForDeck(deckId: String): Map<String, SrsState>

    /**
     * Whether [deckId]'s review state has been read **whole** this session. False until it has
     * been asked for, and false after a read that lost a listing page or a chunk — which is the
     * case this exists for: [statesForDeck] then answers with what did arrive, and a caller that
     * is about to state a total as fact has to know it is not one.
     */
    suspend fun isStateLoaded(deckId: String): Boolean

    /**
     * Read [decks]' review state into memory, every deck at once, and nothing else — no manifest
     * sync and no card chunks. For a caller that needs [statesForDeck] but not a queue (the recap):
     * [countsToday] pays for every card of every deck, one deck after another, to get there. Check
     * [isStateLoaded] afterwards; a deck that did not arrive whole is left unmarked.
     */
    suspend fun loadStates(decks: List<Deck>)

    /**
     * Due counts per deck id from what is already in memory — **no homeserver read**. For a caller
     * reacting to a review it just made; [dueForDeck] re-syncs the manifest, which is right when
     * opening a screen and badly wrong once per graded card.
     *
     * Empty on a cold cache, so a missing deck means "unknown", never zero.
     */
    suspend fun dueCountsCached(): Map<String, DeckCounts>

    /**
     * Today's study on this device: reviews graded and never-seen cards met, reset at local midnight.
     * Note that nothing in this interface consults [StudySettings.newCardsPerDayGoal] — reaching it
     * is announced, never enforced, and no queue-building method may take it into account.
     */
    val dailyProgress: StateFlow<DailyStudyProgress>

    /** Idempotent; rolls the counters over if the day has turned. */
    suspend fun refreshDailyProgress()

    /**
     * Record that today's goal celebration has been shown. On the repository rather than the
     * ViewModel because a flag held in memory would congratulate the user again on every reopen.
     */
    suspend fun markGoalCelebrated()

    /** Grade a card: compute the next state via the scheduler, persist it, and return it. */
    suspend fun review(card: Card, grade: SrsGrade): Result<SrsState>

    /**
     * [review], but scheduled from [base] rather than the card's current state — the second half of
     * a card studied both ways. The forward direction is graded as it happens, so an abandoned
     * session keeps it; a worse reverse must re-schedule from where the pair *started*, or two
     * reviews come out of one and `repetitions` and the ease penalty are applied twice.
     *
     * Deliberately does not touch the daily tally: the pair is one review of one card.
     */
    suspend fun reviewFrom(card: Card, base: SrsState?, grade: SrsGrade): Result<SrsState>

    /**
     * The interval each grade would produce, formatted for the grade buttons. Here because the
     * intervals are the user's own setting — the VM would otherwise need a [SettingsRepository]
     * purely to label four buttons, and the labels could drift from what [review] writes.
     */
    suspend fun previewIntervals(card: Card): Map<SrsGrade, String>

    /**
     * [previewIntervals] for what [reviewFrom] would write: computed from [base], every grade
     * ceilinged at [cap]. Labels the reverse half of a pair, where the worse direction lands.
     */
    suspend fun previewIntervalsFrom(
        card: Card,
        base: SrsState?,
        cap: SrsGrade?,
    ): Map<SrsGrade, String>

    /**
     * Buffered in memory rather than written immediately — grading 100 cards costs a handful of
     * chunk writes instead of 100 record writes. See [flush].
     */
    suspend fun upsert(deckId: String, state: SrsState): Result<Unit>

    /**
     * Write buffered reviews to the homeserver: at the end of a session, and periodically so a crash
     * costs a few cards rather than all of them. Buffered reviews are mirrored to a device-local
     * journal ([PendingReviewStore]), so a set that cannot be written survives the process; the
     * first successful flush clears it.
     */
    suspend fun flush(): Result<Unit>

    /**
     * [flush] on the repository's own scope. A ViewModel must use this rather than launching a flush
     * itself: `viewModelScope` is cancelled in `onCleared()`, so a flush started as the study screen
     * goes away would be killed before it saved the reviews it exists for.
     */
    fun flushAsync()
}

/**
 * A card write refused because a whole-deck reorder of [deckId] did not finish (#449).
 *
 * Until it does, moved cards sit in two chunk records, and a write that acts on one copy leaves
 * the other: a delete that keeps the card in the deck, an edit a reader may not see. Running the
 * reorder again is what clears it — with the same order, or with the deck as it now reads.
 */
class DeckReorderPendingException(val deckId: String) : IllegalStateException(
    "A reorder of deck $deckId did not finish, so its cards cannot be changed until it is run again.",
)

/** How far one [DeckRepository.rehostPendingMedia] pass got. */
data class RehostOutcome(
    val chunksScanned: Int,
    val rehosted: Int,
    /**
     * Origins that are gone — the author deleted the blob. Counted apart from [failed] because
     * nothing will ever fix them, and letting a 404 block completion would sweep the deck forever.
     */
    val missing: Int,
    /** Transient failures — an outage, a rate limit. These keep the deck pending. */
    val failed: Int,
    /** True when the pass reached the end of the deck with no transient failures. */
    val complete: Boolean,
)

/**
 * Chunks one [DeckRepository.rehostPendingMedia] call reads before returning, so a background run
 * killed partway keeps its progress. Well inside WorkManager's ~10 minute window.
 */
const val DEFAULT_REHOST_CHUNK_BUDGET = 25

/** Chunks processed per manifest patch. The chunk record is the durable unit. */
const val REHOST_MANIFEST_BATCH = 10

/** How far one [DeckRepository.compactDeck] pass got. */
data class CompactionOutcome(
    /** Chunk pairs folded together — also the number of records the deck no longer has. */
    val merges: Int,
    /** Cards rewritten into a neighbouring chunk. */
    val cardsMoved: Int,
    val chunksBefore: Int,
    val chunksAfter: Int,
    /**
     * True when the pass ran out of merges rather than out of budget. False means work is left.
     */
    val complete: Boolean,
)

/**
 * Merges one [DeckRepository.compactDeck] call makes before returning, so a background run killed
 * partway keeps its progress. Each merge costs two chunk reads, a write, a manifest write and a
 * delete, so this sits well inside WorkManager's ~10 minute window.
 */
const val DEFAULT_COMPACTION_MERGE_BUDGET = 20

/**
 * A blob just served from another author's homeserver on a deck the signed-in user owns — a clone
 * that has not re-hosted this one yet.
 */
data class PinnedBlob(val deckId: String, val sha256: String)

/**
 * Blob storage for card image and audio media. Blobs live under the owning deck's Pubky path so
 * they sync with the deck and dedupe by content hash.
 */
interface MediaRepository {

    /**
     * Emits after a successful [get] of a ref still pinned to another author, on a deck the user
     * owns — the moment the blob is worth copying, since the bytes are in hand.
     *
     * Only a signal: persisting the re-hosted ref is [DeckRepository.rehostBlob]'s job, because the
     * card's chunk and the manifest entry have to be written as a pair. **Best-effort** — the
     * deferred sweep (#53) is the backstop, so a dropped signal costs latency, not correctness.
     */
    val pinnedFetches: SharedFlow<PinnedBlob>

    suspend fun putImage(deckId: String, bytes: ByteArray, mime: String): Result<MediaRef.Image>
    suspend fun putAudio(deckId: String, bytes: ByteArray, mime: String): Result<MediaRef.Audio>

    /**
     * Blob bytes for [ref], fetched lazily when a card is displayed.
     *
     * [authorPubky] is the *deck's* author, not the signed-in user. Resolving against the session
     * made media on any deck you don't own unreachable, which also blocked following a deck with
     * images (#33).
     */
    suspend fun get(authorPubky: String, deckId: String, ref: MediaRef): Result<ByteArray>

    /**
     * Copy a blob referenced by absolute `pubky://` uri under [deckId]'s own media path. A no-op for
     * refs already stored locally. The second half of clone-by-reference: cloning stays instant, and
     * the copy happens as blobs are first used.
     */
    suspend fun rehost(deckId: String, ref: MediaRef): Result<MediaRef>

    suspend fun delete(deckId: String, ref: MediaRef): Result<Unit>
}

/**
 * The user's own app settings, held at `/pub/loopky/settings.json`.
 *
 * Synced rather than device-local because study settings change *scheduling*: two devices holding
 * different intervals would write `dueAt`s computed from different rules (Architecture.md §7.5).
 *
 * Reads are non-suspending by design — [SrsRepository.review] consults settings on every grade and
 * must never pay for a network call. [ensureLoaded] warms the flow.
 */
interface SettingsRepository {
    /**
     * The current study settings and, crucially, **where they came from**. Emits immediately with
     * [SettingsOrigin.Defaults] or the offline mirror, then the record. The origin is not a display
     * concern: it is what [update] is gated on.
     */
    val studySettings: StateFlow<StudySettingsSnapshot>

    /**
     * Read the record once per session. Single-flight, and it **never throws** — it sits on the
     * cold-start study path, and a settings read must not take a study session down with it.
     */
    suspend fun ensureLoaded()

    /**
     * Bring the device's mirror of the settings into [studySettings], without touching the network.
     *
     * The half of [ensureLoaded] a first paint can afford to wait for. It exists because the
     * alternative on that path is the built-in defaults, and a screen that says "0 of 10 new cards
     * today" to someone whose goal is 50 is stating a number nobody chose.
     *
     * Never overwrites a record that has actually been read — the mirror stands in for the record,
     * it does not compete with it — and so cannot move the [update] gate.
     */
    suspend fun restoreCachedSettings()

    /**
     * Write new settings, to the homeserver and the offline mirror.
     *
     * **Refuses unless the record has actually been read this session.** Without that gate one
     * transient failure plus one tap in Settings would write the built-in defaults over the user's
     * real record. The gate belongs on the write, not only in the ViewModel.
     */
    suspend fun update(settings: StudySettings): Result<Unit>
}

/** Where the settings in hand came from. Decides whether a write is allowed. */
enum class SettingsOrigin {
    /** Built-in values. Nothing has been read; a write now would be guesswork. */
    Defaults,

    /** The device's copy of a record read on an earlier run. Good enough to schedule with. */
    Cached,

    /** The record itself, read this session. The only state in which [update] works. */
    Remote,
}

data class StudySettingsSnapshot(
    val settings: StudySettings = StudySettings.Default,
    val origin: SettingsOrigin = SettingsOrigin.Defaults,
) {
    /** Whether the record is known well enough to be safely overwritten. */
    val isEditable: Boolean get() = origin == SettingsOrigin.Remote
}

/** Delete account was asked to remove pubky.app, but the account no longer holds only Loopky's records. */
class PubkyAppFootprintChangedException(val now: PubkyAppFootprint) :
    IllegalStateException("pubky.app is now $now; nothing was deleted")

/**
 * Kids mode: a parent's PIN that hides Loopky's social surfaces — the Community tab, deck requests
 * and every link out to pubky.app — on this device.
 *
 * Local only. Nothing is written to the homeserver, the PIN guards turning the mode **off** and
 * nothing else, and [clear] runs from `IdentityRepository.signOut`, so the next account to sign
 * in here starts without it. A parent who forgets the PIN signs out; that is the documented way
 * out, and the price is a sign-in with Ring or the recovery phrase, which a child does not hold.
 */
interface KidsModeRepository {
    /** Whether Kids mode is on. Starts at the stored value and follows every change. */
    val isOn: StateFlow<Boolean>

    /** Fails with [IllegalArgumentException] unless [KidsPin.isValid]. */
    suspend fun turnOn(pin: String): Result<Unit>

    /**
     * Fails with [WrongKidsPinException] or [KidsPinLockedException]. Wrong attempts are counted
     * in the stored record, so killing the app does not reset the lockout.
     */
    suspend fun turnOff(pin: String): Result<Unit>

    /** Forget the PIN and turn the mode off, with no PIN asked. Only sign-out calls this. */
    suspend fun clear()
}

/** Writes draft cards from the user's own material with the model the device ships. */
interface CardDraftingRepository {
    suspend fun status(): OnDeviceModelStatus

    /** Fetches the model, emitting 0–100. */
    fun download(): Flow<Int>

    /**
     * Drafts cards from [material], a section at a time, ending in one [DraftingEvent.Done].
     *
     * A section the model fails on is retried smaller and then skipped and counted. The flow
     * throws [OnDeviceModelException] only when no section produced a card.
     */
    fun draft(material: String): Flow<DraftingEvent>

    /** Drafts cards on the topic in [request], from what the model knows, in one section. */
    fun draftTopic(request: String): Flow<DraftingEvent>
}

sealed interface DraftingEvent {
    data class Progress(val section: Int, val sections: Int, val cards: Int) : DraftingEvent

    data class Done(val cards: List<GeneratedCard>, val sections: Int, val skippedSections: Int) : DraftingEvent
}

object KidsPin {
    const val LENGTH = 4

    fun isValid(pin: String): Boolean = pin.length == LENGTH && pin.all { it in '0'..'9' }
}

class WrongKidsPinException(val attemptsLeft: Int) : IllegalArgumentException("Wrong Kids mode PIN")

/** Too many wrong PINs in a row; nothing is checked until [retryInSeconds] have passed. */
class KidsPinLockedException(val retryInSeconds: Long) :
    IllegalStateException("Kids mode PIN locked for ${retryInSeconds}s")

/** The homeserver refused a profile write: the session lacks the scope, and only a new sign-in grants it. */
class ProfileWriteRefusedException : IllegalStateException("Please sign out and sign back in to enable profile editing.")
