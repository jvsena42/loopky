package com.github.jvsena42.loopky.car

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Process
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.github.jvsena42.loopky.MainActivity
import com.github.jvsena42.loopky.R
import com.github.jvsena42.loopky.data.repository.DeckRepository
import com.github.jvsena42.loopky.data.repository.IdentityRepository
import com.github.jvsena42.loopky.locale.AppLocale
import com.github.jvsena42.loopky.platform.AndroidSpeaker
import com.github.jvsena42.loopky.presentation.drive.DriveLibrary
import com.github.jvsena42.loopky.presentation.drive.DriveStudySession
import com.github.jvsena42.loopky.presentation.drive.SpeakerDriveVoice
import com.github.jvsena42.loopky.presentation.drive.signedIn
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.android.ext.android.get
import org.koin.core.parameter.parametersOf
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

/**
 * Loopky in the car. Android Auto runs on the phone and binds this service, so it studies with the
 * account the phone is already signed in to. Architecture.md §8.9.
 */
@OptIn(UnstableApi::class)
class DriveMediaService : MediaLibraryService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Its own engine: the study screen's Listen would otherwise cut a card off mid-word. */
    private lateinit var speaker: AndroidSpeaker
    private lateinit var player: DrivePlayer
    private lateinit var covers: DriveCovers
    private lateinit var librarySession: MediaLibrarySession

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLocale.wrap(newBase))

    override fun onCreate() {
        super.onCreate()
        val texts = DriveTexts(this)
        speaker = AndroidSpeaker(this)
        val study = get<DriveStudySession> {
            parametersOf(scope, SpeakerDriveVoice(speaker), texts.script())
        }
        covers = DriveCovers(this, scope, get())
        player = DrivePlayer(this, scope, study, texts, covers, launcherArtwork())
        val library = get<DriveLibrary>()
        librarySession = MediaLibrarySession.Builder(
            this,
            player,
            DriveLibraryCallback(
                scope = scope,
                callers = DriveCallers(this),
                library = library,
                texts = texts,
                player = player,
                covers = covers,
                refresh = ::refreshDecks,
            ),
        )
            // Unguessable, because an intent naming this session is obeyed. See [onGetSession].
            .setId(UUID.randomUUID().toString())
            .setSessionActivity(openLoopky())
            .setMediaButtonPreferences(
                ImmutableList.of(
                    CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                        .setCustomIconResId(R.drawable.ic_drive_hard)
                        .setDisplayName(texts.hard)
                        .setSessionCommand(DriveLibraryCallback.GRADE_HARD)
                        .setSlots(CommandButton.SLOT_OVERFLOW)
                        .build(),
                ),
            )
            .build()
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_drive_cards) },
        )
        scope.launch { study.state.collect(player::onSessionChanged) }
        scope.launch {
            get<DeckRepository>().changes.collect {
                library.forgetLoading()
                refreshDecks()
            }
        }
        scope.launch { followAccount() }
    }

    private fun refreshDecks() {
        librarySession.notifyChildrenChanged(DriveCatalog.TAB_STUDY, Int.MAX_VALUE, null)
    }

    /** Nothing announces a sign-in or a sign-out made on the phone, and the car shows either late. */
    private suspend fun followAccount() {
        val identityRepository = get<IdentityRepository>()
        var account = identityRepository.signedIn()
        if (account == null) covers.clear()
        while (true) {
            delay(ACCOUNT_CHECK)
            val current = identityRepository.currentSession()?.identity?.pubky
            if (current == account) continue
            // Also after a sign-in, or the player goes on asking for one.
            player.forgetAccount()
            covers.clear()
            account = current
            refreshDecks()
        }
    }

    /**
     * Any app can start an exported service, and media3 obeys a media button sent that way as if it
     * were our own notification, without [DriveCallers] being asked. Ours name the session; one that
     * does not arrives here with no uid. So does a browser's first bind, which [DriveCallers] sees next.
     */
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        librarySession.takeIf {
            controllerInfo.uid != Process.INVALID_UID ||
                controllerInfo.packageName == MediaSession.ControllerInfo.LEGACY_CONTROLLER_PACKAGE_NAME
        }

    override fun onDestroy() {
        librarySession.release()
        player.release()
        scope.cancel()
        speaker.shutdown()
        super.onDestroy()
    }

    private fun openLoopky(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun launcherArtwork(): ByteArray? =
        ContextCompat.getDrawable(this, R.mipmap.ic_launcher)?.toBitmap(ARTWORK_PX, ARTWORK_PX)?.let { bitmap ->
            ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        }

    private companion object {
        const val ARTWORK_PX = 320
        val ACCOUNT_CHECK = 3.seconds
    }
}
