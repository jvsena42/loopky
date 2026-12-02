package com.github.jvsena42.loopky.data.repository.impl

import com.github.jvsena42.loopky.data.pubky.CommunityFeedRecord
import com.github.jvsena42.loopky.data.pubky.LoopkyPubkyAppRecords
import com.github.jvsena42.loopky.data.pubky.PubkyClient
import com.github.jvsena42.loopky.data.pubky.PubkyPaths
import com.github.jvsena42.loopky.data.pubky.SessionProvider
import com.github.jvsena42.loopky.data.pubky.SessionRevalidator
import com.github.jvsena42.loopky.data.pubky.SocialEpochs
import com.github.jvsena42.loopky.data.pubky.SocialLayout
import com.github.jvsena42.loopky.data.pubky.deleteWithSessionRetry
import com.github.jvsena42.loopky.data.pubky.isNotFound
import com.github.jvsena42.loopky.data.pubky.mapConcurrently
import com.github.jvsena42.loopky.data.repository.DeckRepository
import com.github.jvsena42.loopky.data.repository.PubkyAppFootprintChangedException
import com.github.jvsena42.loopky.data.repository.TagRepository
import com.github.jvsena42.loopky.data.storage.AppPreferences
import com.github.jvsena42.loopky.data.storage.DeckCacheStore
import com.github.jvsena42.loopky.data.storage.PendingReviewStore
import com.github.jvsena42.loopky.data.storage.StudyProgressStore
import com.github.jvsena42.loopky.data.storage.UnsplashKeyStore
import com.github.jvsena42.loopky.domain.model.DailyStudyProgress
import com.github.jvsena42.loopky.domain.model.PubkyAppFootprint
import com.github.jvsena42.loopky.domain.model.PubkyUri
import com.github.jvsena42.loopky.domain.model.ReservedTags
import com.github.jvsena42.loopky.util.Log
import com.github.jvsena42.loopky.util.runSuspendCatching
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Removes every record Loopky wrote for the signed-in account, and the local state that outlives a
 * sign-out.
 *
 * Split from [IdentityRepositoryImpl] the way [DeckCompactor] and [DeckMediaSweeper] are split from
 * `DeckRepositoryImpl`: a multi-step pass over the homeserver rather than another identity
 * operation, needing half a dozen collaborators nothing else in that class touches.
 *
 * **It does not delete the Pubky account**, and no copy anywhere may say it does — see
 * [IdentityRepository.deleteAccount] for what is in scope, and why the signup token survives.
 * It reaches `/pub/pubky.app/` beyond Loopky's own posts only when asked to, and only on an
 * account nothing but Loopky has written to.
 */
// LongParameterList: the collaborator count is the reason this class exists rather than living on
// IdentityRepositoryImpl. Taking an account apart genuinely touches decks, tags, the homeserver and
// four local stores; bundling them behind a holder would hide the blast radius rather than shrink it.
@Suppress("LongParameterList")
class AccountEraser(
    private val pubky: PubkyClient,
    private val session: SessionProvider,
    private val revalidator: SessionRevalidator,
    private val decks: DeckRepository,
    private val tags: TagRepository,
    private val pendingReviews: PendingReviewStore,
    private val studyProgress: StudyProgressStore,
    private val preferences: AppPreferences,
    private val unsplashKeyStore: UnsplashKeyStore,
    private val deckCache: DeckCacheStore,
    private val epochs: SocialEpochs = SocialEpochs(pubky),
) {

    private val footprints = PubkyAppFootprintReader(pubky)

    suspend fun footprint(owner: String): PubkyAppFootprint = footprints.classify(owner)

    /**
     * Sweep the homeserver for [owner]. Throws if anything Loopky owns could not be removed, which
     * is what keeps the caller from signing the user out of a half-deleted account.
     *
     * With [deletePubkyApp], everything under `/pub/pubky.app/` goes too, and only if the account
     * is still [PubkyAppFootprint.LoopkyOnly] or [PubkyAppFootprint.Empty] when the sweep starts:
     * otherwise it throws [PubkyAppFootprintChangedException] before deleting anything.
     */
    suspend fun erase(owner: String, deletePubkyApp: Boolean, onProgress: (Int, Int) -> Unit) {
        if (deletePubkyApp) {
            // Asked again rather than trusting the dialog: another app may have written since it opened.
            val now = footprints.classify(owner)
            if (now != PubkyAppFootprint.LoopkyOnly && now != PubkyAppFootprint.Empty) {
                throw PubkyAppFootprintChangedException(now)
            }
        }
        // Before anything is deleted, like the check above: a refusal must leave the account whole.
        if (deletePubkyApp) privateRecords(owner)
        val owned = decks.listOwned()
        // A first estimate, so the dialog has a total before the decks go. A deck's own records go
        // with the deck in step 1, so they are left out here; every later listing re-sizes the job.
        val ownedRoots = owned.map { "${PubkyPaths.deckRoot(owner, it.id)}/" }
        val strays = namespaceRecords(owner).filterNot { path -> ownedRoots.any { path.startsWith(it) } }
        val pubkyAppRecords = if (deletePubkyApp) footprints.pubkyAppRecords(owner) else emptyList()
        val progress = SweepProgress((owned.size + strays.size + pubkyAppRecords.size).coerceAtLeast(1), onProgress)

        // Counted rather than thrown on. One record that will not go must not abandon the rest —
        // that leaves the account in a worse state than before — but it must still be the
        // difference between "deleted" and "tried to delete", which is what the check below is.
        var failures = 0

        // 1. Decks, through the repository that knows how to take one apart: it holds the per-deck
        // write lock, deletes the manifest last, and clears the deck's tag records.
        for (deck in owned) {
            decks.delete(deck.id).onFailure {
                Log.e(TAG, "deck ${deck.id} FAILED — ${it.message}", it)
                failures++
            }
            progress.step()
        }

        // 2. Review state, settings, subscriptions, tag records — and whatever step 1 could not see.
        // Re-listed rather than reusing `strays`, which is stale by now. Counted from the returned
        // list rather than a shared variable: these run concurrently, and `failures++` from two
        // coroutines would under-report and sign the user out of an account that is still half there.
        val remaining = namespaceRecords(owner)
        progress.expect(remaining.size + pubkyAppRecords.size)
        failures += remaining
            .mapConcurrently { path -> deleteRecord(path).also { progress.step() } }
            .count { deleted -> !deleted }

        // Steps 3 to 5 and the check run beside no migration of this account (#616): its copies and
        // flip could land after them and put the deleted account back in Discover. Not steps 1–2,
        // which take deck locks that a deck write holds while it waits for the same hold.
        epochs.exclusive(owner) { sweepSocial(owner, deletePubkyApp, progress, failures) }
        wipeLocalState(owner)
    }

    /** Steps 3–5, then the check over the whole sweep, [earlier] counting steps 1–2's failures. */
    private suspend fun sweepSocial(owner: String, deletePubkyApp: Boolean, progress: SweepProgress, earlier: Int) {
        var failures = earlier
        // 3. The directory entry. Nothing else takes the account out of Discover and search, so a
        // failure here counts: leaving it behind means a deleted account still shows up.
        // On both profile addresses: the self-tag names the profile in whichever layout it was made.
        for (profile in listOf(SocialLayout.Legacy.profile(owner), SocialLayout.SocialV1.profile(owner))) {
            tags.removeReservedTag(PubkyUri(profile), ReservedTags.USER)
                .onFailure {
                    Log.e(TAG, "${ReservedTags.USER.value} removal FAILED — ${it.message}", it)
                    failures++
                }
        }

        // 4. Loopky's posts and its saved Community feed. Uncounted on purpose: a stale post in a
        // feed is untidy rather than a failed deletion, and a user with a busy feed should not be
        // blocked by one unreadable record.
        deleteLoopkyPosts(owner)
        deleteCommunityFeeds(owner)

        // 5. On request, the rest of pubky.app: profile, follows, blocks, labels.
        if (deletePubkyApp) failures += deletePubkyAppRecords(owner, privateRecords(owner), progress)

        // Re-list rather than trust the counters. `deleteRecord` scores a 404 as success, which is
        // right for a record a previous sweep already removed and wrong as a completeness proof —
        // it is exactly how a sweep that never saw a record could report having deleted it. The
        // only honest check is asking the homeserver what is left.
        val leftovers = namespaceRecords(owner) +
            if (deletePubkyApp) footprints.pubkyAppRecords(owner) else emptyList()
        check(failures == 0 && leftovers.isEmpty()) {
            "$failures record(s) could not be deleted, ${leftovers.size} still present"
        }
    }

    /**
     * Every record Loopky owns for [owner], best-effort.
     *
     * **Each sub-root is listed in its own right, not just the namespace root.** One listing of
     * `pub/loopky/` silently missed records: a followed deck's subscription survived two full sweeps
     * that both reported success, because `subscriptions/{author}/{deckId}.json` never appeared in
     * the namespace-root listing while `loadSubscriptions`, which lists `subscriptions/` directly,
     * found it every time. The root listing stays as the catch-all for anything a future version
     * writes that this list does not name.
     *
     * Directory entries are dropped: a homeserver answering with `…/srs/` rather than the records
     * beneath it hands back something no delete can remove, and a 404 on that would score as a
     * successful deletion.
     */
    private suspend fun namespaceRecords(owner: String): List<String> {
        val root = "pubky://$owner/${PubkyPaths.APP_NAMESPACE}/"
        val roots = listOf(
            root,
            PubkyPaths.subscriptionsRoot(owner),
            PubkyPaths.decksList(owner),
            "${root}srs/",
            "${root}tags/",
        )
        return roots
            .flatMap { pubky.listAllEntriesOrEmpty(it) }
            .filterNot { it.endsWith("/") }
            .distinct()
    }

    /**
     * Delete [path], treating "already gone" as success — a sweep names records a previous,
     * interrupted sweep already removed. Unlike `DeckRepositoryImpl.deleteRecordLocked` this never
     * rethrows: there is no manifest here whose ordering a partial failure could corrupt, and one
     * stubborn record must not strand the rest of the account.
     */
    private suspend fun deleteRecord(path: String): Boolean =
        pubky.deleteWithSessionRetry(path, session, revalidator).fold(
            onSuccess = { true },
            onFailure = { err ->
                if (err.isNotFound()) {
                    Log.d(TAG, "$path already gone")
                    true
                } else {
                    Log.e(TAG, "$path FAILED — ${err.message}", err)
                    false
                }
            },
        )

    /**
     * Remove the posts Loopky published, and the labels on them: deck announcements, recaps and
     * deck requests. `posts/` is the user's whole pubky.app feed, shared with every other app, so
     * which posts count is [LoopkyPubkyAppRecords.isLoopkyPost]'s strict rule and nothing looser.
     */
    private suspend fun deleteLoopkyPosts(owner: String) {
        footprints.loopkyPosts(owner).mapConcurrently { post ->
            Log.d(TAG, "removing Loopky post ${post.path}")
            // Its labels only once the post is gone: a label on a surviving post is still in use.
            if (deleteRecord(post.path)) post.tagPaths.forEach { deleteRecord(it) }
        }
    }

    /**
     * The feed record [CommunityFeedRecord] names, in whichever layout holds one. Read first, so an
     * account that never opened the Community tab sees no delete at all.
     */
    private suspend fun deleteCommunityFeeds(owner: String) {
        val secret = session.current()?.sessionSecret
        for (layout in listOf(SocialLayout.Legacy, SocialLayout.SocialV1)) {
            val path = communityFeedPath(owner, layout)
            val read = when (layout) {
                SocialLayout.Legacy -> pubky.get(path)
                SocialLayout.SocialV1 -> secret?.let { pubky.getWithSession(path, it) } ?: continue
            }
            if (read.isSuccess || read.exceptionOrNull()?.isNotFound() == false) deleteRecord(path)
        }
    }

    private fun communityFeedPath(owner: String, layout: SocialLayout): String =
        CommunityFeedRecord.path(layout, owner, CommunityFeedRecord.id(layout) { uri, label -> pubky.createTagId(uri, label).getOrThrow() })

    /**
     * Deletes only the records judged Loopky's, never a bare listing: the gate in [erase] ran before
     * steps 1–4, and another Pubky app may have written since. Anything else refuses before a
     * single pubky.app record goes, and a record written after this listing is never deleted.
     * Returns how many records would not go.
     */
    private suspend fun deletePubkyAppRecords(owner: String, privateRecords: List<String>, progress: SweepProgress): Int {
        val records = footprints.judgedPubkyAppRecords(owner)
        when {
            records.foreign.isNotEmpty() -> throw PubkyAppFootprintChangedException(PubkyAppFootprint.Direct)
            records.unreadable.isNotEmpty() -> throw PubkyAppFootprintChangedException(PubkyAppFootprint.Unknown)
        }
        val loopkys = records.loopkys + privateRecords
        progress.expect(loopkys.size)
        // The flag goes with the profiles: until then a retry still finds the account migrated.
        val profiles = setOf(
            SocialLayout.Legacy.profile(owner),
            SocialLayout.SocialV1.profile(owner),
            "pubky://$owner/priv/social/v1/_migrated.json",
        )
        val tagRoots = listOf(SocialLayout.Legacy.tagsRoot(owner), SocialLayout.SocialV1.tagsRoot(owner))
        val (labels, rest) = loopkys.filterNot { it in profiles }
            .partition { path -> tagRoots.any { path.startsWith(it) } }
        // Labels only once everything they describe is gone, and the profiles last: a sweep that
        // dies part way still reads as Loopky's, so a retry is offered the same choice.
        for (pass in listOf(rest, labels, loopkys.filter { it in profiles })) {
            val failures = pass.mapConcurrently { path -> deleteRecord(path).also { progress.step() } }
                .count { deleted -> !deleted }
            if (failures > 0) return failures
        }
        return 0
    }

    /**
     * Device-local state that outlives sign-out and would otherwise greet a fresh account with the
     * last one's numbers. The signup token is deliberately not here.
     */
    /**
     * A migrated user's blocks, under `/priv/social/v1/mutes/`, which only the session can list, the
     * migration flag, and Loopky's Community feed. Anything else under `/priv/social/v1/` is
     * pubky.app's own state (bookmarks, other feeds), so the account used pubky.app and the delete
     * stops. The flag is the account's whichever app wrote it: the public tree already proved it
     * Loopky's.
     */
    private suspend fun privateRecords(owner: String): List<String> {
        val secret = session.current()?.sessionSecret ?: return emptyList()
        val root = "pubky://$owner/priv/social/v1/"
        val entries = pubky.listAllEntriesWithSession(root, secret)
            .getOrElse { if (it.isNotFound()) emptyList() else throw PubkyAppFootprintChangedException(PubkyAppFootprint.Unknown) }
            .filterNot { it.endsWith("/") }
        val mutes = SocialLayout.SocialV1.mutesRoot(owner)
        val flag = "${root}_migrated.json"
        val feed = communityFeedPath(owner, SocialLayout.SocialV1)
        if (entries.any { !it.startsWith(mutes) && it != flag && it != feed }) {
            throw PubkyAppFootprintChangedException(PubkyAppFootprint.Direct)
        }
        return entries
    }

    private suspend fun wipeLocalState(owner: String) {
        runSuspendCatching {
            pendingReviews.save(emptyList())
            // Zeroed under [owner] rather than blindly: the counters are account-scoped now, and
            // an erase that stamped them with nobody would leave a record the next account reads
            // as its own.
            studyProgress.save(owner, DailyStudyProgress(dayIndex = 0, newCards = 0, reviews = 0))
            preferences.setCachedStudySettings("")
            preferences.setRecapDismissal("")
            unsplashKeyStore.clear()
            // Cleared, not emptied: every deck title, description and tag of the deleted account
            // is in plaintext preferences, and writing an empty snapshot would still leave a record
            // naming the pubky behind. It is keyed by pubky besides, so restoring this key from its
            // phrase would otherwise paint a library of decks that no longer exist.
            deckCache.clear()
        }.onFailure { Log.e(TAG, "local wipe FAILED — ${it.message}", it) }
    }

    private companion object {
        const val TAG = "Loopky/AccountEraser"
    }
}

/**
 * Counts records off against a total and reports them, safely from concurrent callers. A plain
 * `var done` incremented inside `mapConcurrently` is a data race; the worst case is only a progress
 * number that skips, but the fix is three lines.
 */
private class SweepProgress(private var total: Int, private val report: (Int, Int) -> Unit) {
    private val lock = Mutex()
    private var done = 0

    suspend fun step() {
        val (current, of) = lock.withLock { ++done to total }
        report(current, of)
    }

    /**
     * Re-sizes the job to [remaining] more steps once a listing has said what is left. Without it
     * the dialog closed on "5 of 9": the first total counted a deck's records, and the deck then
     * took them with it in one step.
     */
    suspend fun expect(remaining: Int) {
        val (current, of) = lock.withLock {
            total = (done + remaining).coerceAtLeast(1)
            done to total
        }
        report(current, of)
    }
}
