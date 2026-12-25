package com.github.jvsena42.loopky.car

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.github.jvsena42.loopky.R
import com.github.jvsena42.loopky.domain.model.SrsGrade
import com.github.jvsena42.loopky.presentation.drive.DriveChoice
import com.github.jvsena42.loopky.presentation.drive.DriveCover
import com.github.jvsena42.loopky.presentation.drive.DriveMode
import com.github.jvsena42.loopky.presentation.drive.DriveState
import com.github.jvsena42.loopky.presentation.drive.DriveStudySession
import com.github.jvsena42.loopky.util.Log
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

/**
 * A [DriveStudySession] as the media player a car knows how to show and control.
 *
 * It always holds exactly one item, whatever was last chosen. Next and Previous therefore never
 * have a neighbour to move to, and arrive in [handleSeek] as the button presses they are.
 */
@OptIn(UnstableApi::class)
class DrivePlayer(
    context: Context,
    private val scope: CoroutineScope,
    private val session: DriveStudySession,
    private val texts: DriveTexts,
    private val covers: DriveCovers,
    private val artwork: ByteArray?,
) : SimpleBasePlayer(Looper.getMainLooper()) {

    /** What the car last asked for by name, shown until a card's own deck is known. */
    private var chosenTitle: String? = null
    private var chosenArtwork: Uri? = null

    /** The current card's, which stays on screen even when its deck has left the list. */
    var shownCover: DriveCover? = null
        private set

    /** Merely connecting must not put a paused player in the phone's notifications. */
    private var isPrepared = false

    /** Play was pressed and the speakers are not ours yet. Shown as playing: see [startWhenHeard]. */
    private var starting: Job? = null
    private val isStarting: Boolean get() = starting?.isActive == true
    private val focus = DriveAudioFocus(
        context = context,
        onInterrupted = session::pause,
        onResumed = session::play,
    )

    private val commands = Player.Commands.Builder()
        .addAll(
            Player.COMMAND_PLAY_PAUSE,
            Player.COMMAND_STOP,
            Player.COMMAND_PREPARE,
            Player.COMMAND_SET_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
            Player.COMMAND_GET_TIMELINE,
            Player.COMMAND_GET_METADATA,
            Player.COMMAND_RELEASE,
        )
        .build()

    /** To be called on every change of the session's state. */
    fun onSessionChanged(state: DriveState) {
        // A navigation prompt during the loading leaves the session idle, to be resumed. One over the
        // closing line must not be: resuming a finished session starts it again.
        val isLoadingInterrupted = focus.isInterrupted && state.mode == DriveMode.Idle
        if (!state.isPlaying && state.mode.isOver && !isLoadingInterrupted) focus.release()
        if (state.cover != shownCover) {
            shownCover = state.cover
            state.cover?.let { scope.launch { if (covers.prepare(listOf(it))) invalidateState() } }
        }
        invalidateState()
    }

    fun grade(grade: SrsGrade) = session.grade(grade)

    /** At once, unlike media3's own handling, which waits to see whether a second tap follows. */
    fun togglePlaying() {
        playWhenReady = !playWhenReady
    }

    /** The cards on hand are of an account that is gone. If playing, says so or goes on with the next. */
    fun forgetAccount() {
        chosenTitle = null
        chosenArtwork = null
        session.select(DriveChoice.Everything)
        invalidateState()
    }

    override fun getState(): State {
        val state = session.state.value
        return State.Builder()
            .setAvailableCommands(commands)
            .setPlaybackState(
                when {
                    !isPrepared -> STATE_IDLE
                    isStarting || state.mode == DriveMode.Loading -> STATE_BUFFERING
                    else -> STATE_READY
                },
            )
            .setPlayWhenReady(state.isPlaying || isStarting, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setContentPositionMs(PositionSupplier.ZERO)
            .setPlaylist(
                listOf(
                    MediaItemData.Builder(DriveCatalog.idOf(session.choice))
                        .setMediaItem(MediaItem.Builder().setMediaId(DriveCatalog.idOf(session.choice)).build())
                        .setMediaMetadata(metadataOf(state))
                        .build(),
                ),
            )
            .setCurrentMediaItemIndex(0)
            .build()
    }

    private fun titleOf(choice: DriveChoice): String =
        chosenTitle?.takeIf { choice is DriveChoice.SingleDeck } ?: texts.titleOf(choice)

    private fun metadataOf(state: DriveState): MediaMetadata {
        val fox = texts.iconUri(R.mipmap.ic_launcher)
        val chosen = chosenArtwork.takeIf { state.deckTitle.isBlank() && session.choice is DriveChoice.SingleDeck }
        val picture = covers.uriOf(state.cover) ?: chosen ?: fox
        return MediaMetadata.Builder()
            .setTitle(state.deckTitle.ifBlank { titleOf(session.choice) })
            .setArtist(texts.statusOf(state))
            .setArtworkUri(picture)
            // The phone's notification cannot open the fox by address, and a car takes only addresses.
            .apply { if (picture == fox) artwork?.let { setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER) } }
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady) {
            startWhenHeard { session.play() }
        } else {
            starting?.cancel()
            focus.release()
            session.pause()
        }
        return Futures.immediateVoidFuture()
    }

    /**
     * Android 15 gives the speakers only to an app on screen or with a foreground service, and
     * media3 starts that service once the player says it is playing. So the player says so first,
     * and asks until the service is up.
     */
    private fun startWhenHeard(start: () -> Unit) {
        if (isStarting) return
        isPrepared = true
        if (focus.request()) return start()
        starting = scope.launch {
            repeat(FOCUS_ATTEMPTS) {
                delay(FOCUS_RETRY_DELAY)
                if (focus.request()) {
                    starting = null
                    return@launch start()
                }
            }
            starting = null
            Log.e(TAG, "startWhenHeard: audio focus refused")
            invalidateState()
        }
    }

    override fun handleSetMediaItems(
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): ListenableFuture<*> {
        val chosen = mediaItems.getOrNull(startIndex.takeIf { it != C.INDEX_UNSET } ?: 0)
        DriveCatalog.choiceOf(chosen?.mediaId.orEmpty())?.let {
            chosenTitle = chosen?.mediaMetadata?.title?.toString()
            chosenArtwork = chosen?.mediaMetadata?.artworkUri
            session.select(it)
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        val press = when (seekCommand) {
            COMMAND_SEEK_TO_NEXT -> session::next
            COMMAND_SEEK_TO_PREVIOUS -> session::previous
            else -> return Futures.immediateVoidFuture()
        }
        // Paused, either button only resumes, and that needs the speakers first.
        if (session.state.value.isPlaying) press() else startWhenHeard(press)
        return Futures.immediateVoidFuture()
    }

    override fun handlePrepare(): ListenableFuture<*> {
        isPrepared = true
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> = handleSetPlayWhenReady(false)

    override fun handleRelease(): ListenableFuture<*> {
        starting?.cancel()
        focus.release()
        session.close()
        return Futures.immediateVoidFuture()
    }

    /** The session stopped by itself, as opposed to waiting for the driver to press Play again. */
    private val DriveMode.isOver: Boolean
        get() = when (this) {
            DriveMode.Loading, DriveMode.Tutorial, DriveMode.Question, DriveMode.Answer -> false
            else -> true
        }

    private companion object {
        const val TAG = "Loopky/DrivePlayer"
        const val FOCUS_ATTEMPTS = 20
        val FOCUS_RETRY_DELAY = 100.milliseconds
    }
}
