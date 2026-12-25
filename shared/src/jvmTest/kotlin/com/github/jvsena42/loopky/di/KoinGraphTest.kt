package com.github.jvsena42.loopky.di

import com.github.jvsena42.loopky.data.homegate.PubkyEnvironment
import com.github.jvsena42.loopky.data.pubky.MutableSessionProvider
import com.github.jvsena42.loopky.data.repository.CardRepository
import com.github.jvsena42.loopky.data.repository.DeckRepository
import com.github.jvsena42.loopky.data.repository.DiscoveryRepository
import com.github.jvsena42.loopky.data.repository.IdentityRepository
import com.github.jvsena42.loopky.data.repository.ImportRepository
import com.github.jvsena42.loopky.data.repository.KeyBackupRepository
import com.github.jvsena42.loopky.data.repository.MediaRepository
import com.github.jvsena42.loopky.data.repository.SettingsRepository
import com.github.jvsena42.loopky.data.repository.SignupRepository
import com.github.jvsena42.loopky.data.repository.SrsRepository
import com.github.jvsena42.loopky.data.repository.TagRepository
import com.github.jvsena42.loopky.platform.NoSpeaker
import com.github.jvsena42.loopky.platform.PassThroughMediaProcessor
import com.github.jvsena42.loopky.presentation.drive.DriveLibrary
import com.github.jvsena42.loopky.presentation.drive.DriveScript
import com.github.jvsena42.loopky.presentation.drive.DriveStudySession
import com.github.jvsena42.loopky.presentation.drive.SpeakerDriveVoice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import org.koin.core.Koin
import org.koin.core.context.stopKoin
import org.koin.core.parameter.parametersOf
import org.koin.dsl.koinApplication
import org.koin.mp.KoinPlatform
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

/**
 * The DI graph resolves.
 *
 * Nothing else in the suite constructs it: every other test builds its subject directly or over a
 * fake, so a binding Koin resolves differently after an upgrade first shows up when an app
 * launches. That is a real gap rather than a theoretical one — the graph is assembled from
 * `sharedModule` plus a per-platform module, and CI launches no activity.
 *
 * The desktop target is the one place this is cheap to check: `initKoinJvm` takes the same
 * `sharedModule` the apps use, so a break in the shared half is caught here even though the
 * platform half is the JVM's.
 */
class KoinGraphTest {

    @AfterTest
    fun tearDown() = stopKoin()

    @Test
    fun `every repository resolves`() {
        startGraph()
        val koin = KoinPlatform.getKoin()
        // Named individually rather than reflected over, so adding a repository without a binding
        // fails here rather than passing an empty loop.
        koin.get<IdentityRepository>()
        koin.get<KeyBackupRepository>()
        koin.get<DeckRepository>()
        koin.get<CardRepository>()
        koin.get<SignupRepository>()
        koin.get<ImportRepository>()
        koin.get<TagRepository>()
        koin.get<DiscoveryRepository>()
        koin.get<SrsRepository>()
        koin.get<MediaRepository>()
        koin.get<SettingsRepository>()
    }

    @Test
    fun `the drive session resolves with what the car's service hands it`() {
        startGraph()
        val koin = KoinPlatform.getKoin()
        val script = DriveScript("en-US", "", emptyMap(), "", { "" }, emptyMap())
        koin.get<DriveLibrary>()
        koin.get<DriveStudySession> {
            parametersOf(CoroutineScope(SupervisorJob()), SpeakerDriveVoice(NoSpeaker()), script)
        }
    }

    // A per-user graph on a server is closed many times per process; a repository scope that
    // survived its graph would keep writing with a session that has been handed back (#214).
    @Test
    fun `stopping the graph cancels the repositories' scope`() {
        startGraph()
        val scope = KoinPlatform.getKoin().get<CoroutineScope>(REPOSITORY_SCOPE)
        assertTrue(scope.isActive)

        stopKoin()

        assertFalse(scope.isActive)
    }

    // Koin keeps a `single`'s instance in the module's own factory, so a module *object* loaded
    // into two Koin instances hands both the same singletons — one session for two users (#214).
    @Test
    fun `two graphs built from sharedModule share no singleton`() {
        val first = isolatedGraph()
        val second = isolatedGraph()
        try {
            assertNotSame(first.get<MutableSessionProvider>(), second.get<MutableSessionProvider>())
            assertNotSame(first.get<DeckRepository>(), second.get<DeckRepository>())
        } finally {
            first.close()
            second.close()
        }
    }

    private fun startGraph() {
        initKoinJvm(
            pubkyEnvironment = PubkyEnvironment.Staging,
            mediaProcessor = PassThroughMediaProcessor(),
            // A temp config home, so the test never reads or writes a developer's real session.
            configHome = createTempDirectory("loopky-koin-test"),
        )
    }

    private fun isolatedGraph(): Koin = koinApplication {
        modules(
            sharedModule(),
            jvmPlatformModule(
                pubkyEnvironment = PubkyEnvironment.Staging,
                configHome = createTempDirectory("loopky-koin-test"),
                mediaProcessor = PassThroughMediaProcessor(),
            ),
        )
    }.koin
}
