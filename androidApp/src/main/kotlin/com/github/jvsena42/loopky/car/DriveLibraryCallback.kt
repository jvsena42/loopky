package com.github.jvsena42.loopky.car

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.core.content.IntentCompat
import androidx.core.os.bundleOf
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.github.jvsena42.loopky.R
import com.github.jvsena42.loopky.domain.model.SrsGrade
import com.github.jvsena42.loopky.presentation.drive.DriveChoice
import com.github.jvsena42.loopky.presentation.drive.DriveCover
import com.github.jvsena42.loopky.presentation.drive.DriveDeck
import com.github.jvsena42.loopky.presentation.drive.DriveDecks
import com.github.jvsena42.loopky.presentation.drive.DriveLibrary
import com.github.jvsena42.loopky.util.runSuspendCatching
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

/** Answers a car's browsing, voice requests and buttons. */
@OptIn(UnstableApi::class)
@Suppress("LongParameterList", "TooManyFunctions")
class DriveLibraryCallback(
    private val scope: CoroutineScope,
    private val callers: DriveCallers,
    private val library: DriveLibrary,
    private val texts: DriveTexts,
    private val player: DrivePlayer,
    private val covers: DriveCovers,
    private val refresh: () -> Unit,
) : MediaLibrarySession.Callback {

    private var decks: Map<String, DriveDeck> = emptyMap()

    override fun onConnect(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
    ): MediaSession.ConnectionResult {
        if (!callers.isAllowed(controller)) return MediaSession.ConnectionResult.reject()
        return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
            .setAvailableSessionCommands(
                MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                    .add(GRADE_HARD)
                    .build(),
            )
            .build()
    }

    override fun onCustomCommand(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        customCommand: SessionCommand,
        args: Bundle,
    ): ListenableFuture<SessionResult> {
        if (customCommand != GRADE_HARD) {
            return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
        }
        player.grade(SrsGrade.Hard)
        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
    }

    /**
     * Play/Pause is taken over because media3 turns a double tap of it into Next, which here is a
     * grade, and delays every single tap to find out. A held button repeats its key, and each
     * repeat would read as another press.
     */
    override fun onMediaButtonEvent(
        session: MediaSession,
        controllerInfo: MediaSession.ControllerInfo,
        intent: Intent,
    ): Boolean {
        val event = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
            ?: return false
        if (event.action != KeyEvent.ACTION_DOWN) return false
        if (event.repeatCount > 0) return true
        return when (event.keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> {
                player.togglePlaying()
                true
            }
            else -> false
        }
    }

    // ── Browsing ─────────────────────────────────────────────────────────────

    override fun onGetLibraryRoot(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<MediaItem>> =
        Futures.immediateFuture(LibraryResult.ofItem(requireNotNull(folderOf(DriveCatalog.ROOT)), params))

    override fun onGetChildren(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        parentId: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = answer {
        val items = when (parentId) {
            DriveCatalog.ROOT -> listOfNotNull(folderOf(DriveCatalog.TAB_STUDY), folderOf(DriveCatalog.TAB_HELP))
            DriveCatalog.TAB_HELP -> listOf(playable(DriveChoice.Tutorial)) + texts.presses().mapIndexed(::pressRow)
            DriveCatalog.TAB_STUDY -> studyItems()
            else -> null
        }
        // media3 throws on more items than were asked for.
        items?.let { LibraryResult.ofItemList(it.chunked(pageSize).getOrElse(page) { emptyList() }, params) }
            ?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
    }

    override fun onGetItem(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        mediaId: String,
    ): ListenableFuture<LibraryResult<MediaItem>> {
        // The folders too: media3 looks a parent up here before it lets a car subscribe to it, and
        // without a subscription the car is never told that its list changed.
        val item = folderOf(mediaId) ?: DriveCatalog.choiceOf(mediaId)?.let(::remembered)
            ?: return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
        return Futures.immediateFuture(LibraryResult.ofItem(item, null))
    }

    /**
     * A problem is a row of the list, not an error: a car shows an error as "Something went wrong",
     * and drops it as soon as another tab loads.
     */
    private suspend fun studyItems(): List<MediaItem> = when (val answer = library.decks(scope, onLate = refresh)) {
        DriveDecks.SignedOut -> {
            // A list still loading at sign-out may have fetched its covers again since.
            covers.clear()
            listOf(playable(DriveChoice.Everything, texts.signedOut))
        }
        is DriveDecks.Failed -> listOf(playable(DriveChoice.Everything, texts.failed))
        is DriveDecks.Loaded -> if (answer.decks.isEmpty()) {
            listOf(playable(DriveChoice.Everything, texts.noDecks))
        } else {
            decks = answer.decks.associateBy { it.id }
            prepareCovers(answer.decks.mapNotNull { it.cover })
            listOf(playable(DriveChoice.Everything)) + answer.decks.map { playable(it, texts.countOf(it)) }
        }
    }

    /** The list does not wait for pictures for long: it is sent again once the rest are there. */
    private suspend fun prepareCovers(all: List<DriveCover>) {
        val preparing = scope.async {
            val listed = all.mapIndexed { i, cover -> if (i < LISTED_PHOTOS) cover else cover.copy(image = null) }
            covers.prepare(listed).also { covers.keepOnly(all + listOfNotNull(player.shownCover)) }
        }
        if (withTimeoutOrNull(COVERS_HEAD_START) { preparing.join() } == null) {
            scope.launch { if (preparing.await()) refresh() }
        }
    }

    // ── Choosing ─────────────────────────────────────────────────────────────

    /** Also where "play Spanish on Loopky" arrives, as an item with a query and no id. */
    override fun onAddMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: MutableList<MediaItem>,
    ): ListenableFuture<List<MediaItem>> = answer {
        mediaItems.map { item ->
            val choice = DriveCatalog.choiceOf(item.mediaId)
            val query = item.requestMetadata.searchQuery
            when {
                choice != null -> remembered(choice)
                query.isNullOrBlank() -> playable(DriveChoice.Everything)
                else -> library.find(query)
                    ?.let { playable(it) }
                    ?: playable(DriveChoice.Everything)
            }
        }
    }

    private fun playable(deck: DriveDeck, subtitle: String? = null): MediaItem = playable(
        choice = DriveChoice.SingleDeck(deck.id),
        title = deck.title,
        subtitle = subtitle,
        artwork = covers.uriOf(deck.cover) ?: texts.iconUri(R.mipmap.ic_launcher),
    )

    private fun playable(
        choice: DriveChoice,
        title: String = texts.titleOf(choice),
        subtitle: String? = null,
        artwork: Uri = texts.iconUri(R.mipmap.ic_launcher),
    ): MediaItem = MediaItem.Builder()
        .setMediaId(DriveCatalog.idOf(choice))
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setArtworkUri(artwork)
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MIXED)
                .build(),
        )
        .build()

    private fun pressRow(index: Int, press: DrivePress): MediaItem = MediaItem.Builder()
        .setMediaId(DriveCatalog.idOfPress(index))
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(press.title)
                .setSubtitle(press.meaning)
                .setArtworkUri(press.icon)
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MIXED)
                .setExtras(bundleOf(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE to press.section))
                .build(),
        )
        .build()

    /** A car asks to play by id alone, so the decks are remembered from the list it was given. */
    private fun remembered(choice: DriveChoice): MediaItem =
        (choice as? DriveChoice.SingleDeck)?.let { decks[it.deckId] }?.let { playable(it) } ?: playable(choice)

    private fun folderOf(id: String): MediaItem? = when (id) {
        DriveCatalog.ROOT -> folder(id, title = "")
        DriveCatalog.TAB_STUDY -> folder(id, texts.studyTab, R.drawable.ic_drive_cards)
        DriveCatalog.TAB_HELP -> folder(id, texts.helpTab, R.drawable.ic_drive_help)
        else -> null
    }

    private fun folder(id: String, title: String, icon: Int? = null): MediaItem = MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtworkUri(icon?.let { texts.iconUri(it) })
                .setIsPlayable(false)
                .setIsBrowsable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                .build(),
        )
        .build()

    private fun <T> answer(block: suspend () -> T): ListenableFuture<T> {
        val future = SettableFuture.create<T>()
        val job = scope.launch {
            runSuspendCatching { block() }.onSuccess(future::set).onFailure(future::setException)
        }
        job.invokeOnCompletion { if (!future.isDone) future.cancel(false) }
        return future
    }

    companion object {
        /** A long list is not scrolled at the wheel, and each photo is a download on a phone's plan. */
        private const val LISTED_PHOTOS = 30
        private val COVERS_HEAD_START = 700.milliseconds
        val GRADE_HARD = SessionCommand("com.github.jvsena42.loopky.car.GRADE_HARD", Bundle.EMPTY)
    }
}
