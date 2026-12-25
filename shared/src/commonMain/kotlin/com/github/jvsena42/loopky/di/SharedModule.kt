package com.github.jvsena42.loopky.di

import com.github.jvsena42.loopky.data.homegate.PubkyEnvironment
import com.github.jvsena42.loopky.data.nexus.ClientCompatibility
import com.github.jvsena42.loopky.data.nexus.NexusClient
import com.github.jvsena42.loopky.data.price.PriceClient
import com.github.jvsena42.loopky.data.price.PriceSource
import com.github.jvsena42.loopky.data.pubky.MutableSessionProvider
import com.github.jvsena42.loopky.data.pubky.SessionProvider
import com.github.jvsena42.loopky.data.pubky.SessionRevalidator
import com.github.jvsena42.loopky.data.pubky.SocialEpochs
import com.github.jvsena42.loopky.data.report.ReportClient
import com.github.jvsena42.loopky.data.repository.CardDraftingRepository
import com.github.jvsena42.loopky.data.repository.CardRepository
import com.github.jvsena42.loopky.data.repository.CommunityRepository
import com.github.jvsena42.loopky.data.repository.DeckRepository
import com.github.jvsena42.loopky.data.repository.DiscoveryRepository
import com.github.jvsena42.loopky.data.repository.IdentityRepository
import com.github.jvsena42.loopky.data.repository.ImportRepository
import com.github.jvsena42.loopky.data.repository.KeyBackupRepository
import com.github.jvsena42.loopky.data.repository.KidsModeRepository
import com.github.jvsena42.loopky.data.repository.MediaRepository
import com.github.jvsena42.loopky.data.repository.SettingsRepository
import com.github.jvsena42.loopky.data.repository.SignerRepository
import com.github.jvsena42.loopky.data.repository.SignupRepository
import com.github.jvsena42.loopky.data.repository.SrsRepository
import com.github.jvsena42.loopky.data.repository.TagRepository
import com.github.jvsena42.loopky.data.repository.impl.AccountEraser
import com.github.jvsena42.loopky.data.repository.impl.BlockedAccounts
import com.github.jvsena42.loopky.data.repository.impl.CardDraftingRepositoryImpl
import com.github.jvsena42.loopky.data.repository.impl.CardRepositoryImpl
import com.github.jvsena42.loopky.data.repository.impl.CommunityRepositoryImpl
import com.github.jvsena42.loopky.data.repository.impl.DeckRepositoryImpl
import com.github.jvsena42.loopky.data.repository.impl.DiscoveryRepositoryImpl
import com.github.jvsena42.loopky.data.repository.impl.FriendReports
import com.github.jvsena42.loopky.data.repository.impl.IdentityRepositoryImpl
import com.github.jvsena42.loopky.data.repository.impl.ImportRepositoryImpl
import com.github.jvsena42.loopky.data.repository.impl.KeyBackupRepositoryImpl
import com.github.jvsena42.loopky.data.repository.impl.KidsModeRepositoryImpl
import com.github.jvsena42.loopky.data.repository.impl.MediaRepositoryImpl
import com.github.jvsena42.loopky.data.repository.impl.ModeratorFlags
import com.github.jvsena42.loopky.data.repository.impl.PubkyAppFootprintReader
import com.github.jvsena42.loopky.data.repository.impl.SessionRevalidatorImpl
import com.github.jvsena42.loopky.data.repository.impl.SettingsRepositoryImpl
import com.github.jvsena42.loopky.data.repository.impl.SignerRepositoryImpl
import com.github.jvsena42.loopky.data.repository.impl.SignupRepositoryImpl
import com.github.jvsena42.loopky.data.repository.impl.SocialMigrator
import com.github.jvsena42.loopky.data.repository.impl.SrsRepositoryImpl
import com.github.jvsena42.loopky.data.repository.impl.TagRepositoryImpl
import com.github.jvsena42.loopky.data.storage.StoreRatingGate
import com.github.jvsena42.loopky.data.storage.UpdatePromptGate
import com.github.jvsena42.loopky.domain.model.Deck
import com.github.jvsena42.loopky.domain.model.PubkyUri
import com.github.jvsena42.loopky.domain.model.RecapClock
import com.github.jvsena42.loopky.domain.model.Tag
import com.github.jvsena42.loopky.presentation.backup.BackupFileViewModel
import com.github.jvsena42.loopky.presentation.backup.BackupPhraseViewModel
import com.github.jvsena42.loopky.presentation.backup.BackupQuizViewModel
import com.github.jvsena42.loopky.presentation.backup.BackupReminderViewModel
import com.github.jvsena42.loopky.presentation.backup.BackupRingViewModel
import com.github.jvsena42.loopky.presentation.backup.BackupStartViewModel
import com.github.jvsena42.loopky.presentation.community.CommunityComposerViewModel
import com.github.jvsena42.loopky.presentation.community.CommunityFeedViewModel
import com.github.jvsena42.loopky.presentation.community.CommunityThreadViewModel
import com.github.jvsena42.loopky.presentation.decks.DeckDetailViewModel
import com.github.jvsena42.loopky.presentation.decks.DeckEditorViewModel
import com.github.jvsena42.loopky.presentation.decks.DecksLibraryViewModel
import com.github.jvsena42.loopky.presentation.decks.EditCardViewModel
import com.github.jvsena42.loopky.presentation.discover.DiscoverViewModel
import com.github.jvsena42.loopky.presentation.discover.SearchViewModel
import com.github.jvsena42.loopky.presentation.discover.TagBrowseViewModel
import com.github.jvsena42.loopky.presentation.drive.DriveLibrary
import com.github.jvsena42.loopky.presentation.drive.DriveScript
import com.github.jvsena42.loopky.presentation.drive.DriveStudySession
import com.github.jvsena42.loopky.presentation.drive.DriveVoice
import com.github.jvsena42.loopky.presentation.home.HomeViewModel
import com.github.jvsena42.loopky.presentation.identity.UnregisteredKeyViewModel
import com.github.jvsena42.loopky.presentation.importflow.BulkImportViewModel
import com.github.jvsena42.loopky.presentation.importflow.MaterialImportViewModel
import com.github.jvsena42.loopky.presentation.importflow.PasteImportViewModel
import com.github.jvsena42.loopky.presentation.importflow.PublishDeckViewModel
import com.github.jvsena42.loopky.presentation.importflow.TriageViewModel
import com.github.jvsena42.loopky.presentation.media.ImageSheetViewModel
import com.github.jvsena42.loopky.presentation.onboarding.OnboardingViewModel
import com.github.jvsena42.loopky.presentation.profile.FollowListViewModel
import com.github.jvsena42.loopky.presentation.profile.FriendProfileViewModel
import com.github.jvsena42.loopky.presentation.profile.ProfileViewModel
import com.github.jvsena42.loopky.presentation.recap.RecapViewModel
import com.github.jvsena42.loopky.presentation.report.ReportViewModel
import com.github.jvsena42.loopky.presentation.request.DeckRequestViewModel
import com.github.jvsena42.loopky.presentation.restore.RestoreFileViewModel
import com.github.jvsena42.loopky.presentation.restore.RestorePhraseViewModel
import com.github.jvsena42.loopky.presentation.settings.BlockedUsersViewModel
import com.github.jvsena42.loopky.presentation.settings.KidsModeViewModel
import com.github.jvsena42.loopky.presentation.settings.SessionsViewModel
import com.github.jvsena42.loopky.presentation.settings.SettingsViewModel
import com.github.jvsena42.loopky.presentation.settings.SignInInbox
import com.github.jvsena42.loopky.presentation.signup.InviteCodeViewModel
import com.github.jvsena42.loopky.presentation.signup.LightningVerificationViewModel
import com.github.jvsena42.loopky.presentation.signup.LocalSignupViewModel
import com.github.jvsena42.loopky.presentation.signup.PhoneVerificationViewModel
import com.github.jvsena42.loopky.presentation.signup.SignupStartViewModel
import com.github.jvsena42.loopky.presentation.study.StudySessionViewModel
import com.github.jvsena42.loopky.util.epochMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module
import org.koin.dsl.onClose

/**
 * The scope the repositories run fire-and-forget work on — a media re-host, an async SRS flush,
 * the cleanup after a discarded key. Owned by the graph rather than by each repository so that
 * closing the graph cancels it: a per-user graph on a server (#214) is opened and closed many
 * times per process, and a repository whose scope outlives its graph keeps writing with a session
 * the tenant has already been handed back. The apps never close their graph, so nothing changes
 * for them.
 */
internal val REPOSITORY_SCOPE = named("repositoryScope")

/**
 * Shared commonMain Koin module. Platform modules must additionally provide bindings for
 * [com.github.jvsena42.loopky.data.pubky.PubkyClient],
 * [com.github.jvsena42.loopky.data.storage.SecureSessionStore] and
 * [com.github.jvsena42.loopky.data.nexus.NexusClient] — the last because its base URL is
 * build-type dependent (staging for debug, production for release; #42).
 *
 * A function, never a `val`. Koin keeps a `single`'s instance inside the module's own factory,
 * not inside the `Koin` that resolved it, so one module object loaded into two
 * `koinApplication`s hands both the **same** session provider, repositories and caches — which
 * is the one thing a per-user graph exists to prevent (#214). Each graph builds its own.
 *
 * `LongMethod` is suppressed: this is a binding table, one line per binding.
 */
@Suppress("LongMethod")
fun sharedModule(): Module = module {
    single(REPOSITORY_SCOPE) { CoroutineScope(SupervisorJob()) } onClose { it?.cancel() }
    // One definition, not two: R8 may merge an interface into its only implementation, and two would
    // then share a key and resolve each other forever, in release builds only.
    single { MutableSessionProvider() } bind SessionProvider::class
    single { UpdatePromptGate(appPreferences = get()) }
    single { StoreRatingGate(appPreferences = get(), kidsMode = get()) }
    single { ClientCompatibility() }
    single { RecapClock(systemNow = ::epochMillis) }

    single {
        AccountEraser(
            pubky = get(),
            session = get(),
            revalidator = get(),
            decks = get(),
            tags = get(),
            pendingReviews = get(),
            studyProgress = get(),
            preferences = get(),
            unsplashKeyStore = get(),
            deckCache = get(),
            epochs = get(),
        )
    }

    single<IdentityRepository> {
        IdentityRepositoryImpl(
            pubky = get(),
            sessionStore = get(),
            sessionProvider = get(),
            tagRepository = get(),
            eraser = get(),
            localKeyStore = get(),
            kidsMode = get(),
            decks = get(),
            scope = get(REPOSITORY_SCOPE),
            epochs = get(),
            migrator = get(),
        )
    }
    single {
        val nexus = get<NexusClient>()
        SocialMigrator(
            pubky = get(),
            footprint = PubkyAppFootprintReader(get()),
            epochs = get(),
            servesSocialV1 = { nexus.servesSocialV1() },
        )
    }
    single<KidsModeRepository> { KidsModeRepositoryImpl(store = get()) }
    single<KeyBackupRepository> { KeyBackupRepositoryImpl(pubky = get(), keyStore = get()) }
    single { SignInInbox() }
    single<SignerRepository> {
        SignerRepositoryImpl(pubky = get(), keyStore = get(), session = get(), revalidator = get())
    }
    single<PriceSource> { PriceClient(http = get(), nowMillis = ::epochMillis) }

    single<SessionRevalidator> { SessionRevalidatorImpl(get(), get(), get(), get()) }

    single<CardRepository> { CardRepositoryImpl(get(), get(), get()) }
    // One instance for both repositories, or a block made in one is invisible to the other.
    // One per process, so a user's epoch is read once for every repository that routes by it (#616).
    single { SocialEpochs(pubky = get()) }
    single { BlockedAccounts(pubky = get(), session = get(), epochs = get()) }
    single<DeckRepository> {
        DeckRepositoryImpl(
            get(), get(), get(), get(), get(), get(), get(), get(), get(),
            scope = get(REPOSITORY_SCOPE),
            blockedAccounts = get(),
        )
    }
    single<MediaRepository> { MediaRepositoryImpl(get(), get(), get()) }
    single<ImportRepository> { ImportRepositoryImpl() }
    // Only the apps bind an OnDeviceModel. The CLI and the MCP server never resolve this.
    single<CardDraftingRepository> { CardDraftingRepositoryImpl(model = get()) }
    single<SignupRepository> {
        SignupRepositoryImpl(
            homegate = get(),
            tokenStore = get(),
            environment = get(),
            nowMillis = ::epochMillis,
        )
    }
    single<SettingsRepository> {
        SettingsRepositoryImpl(
            pubky = get(),
            session = get(),
            revalidator = get(),
            preferences = get(),
        )
    }
    single<SrsRepository> {
        SrsRepositoryImpl(
            pubky = get(),
            session = get(),
            revalidator = get(),
            deckRepository = get(),
            cardRepository = get(),
            pendingReviews = get(),
            settingsRepository = get(),
            studyProgress = get(),
            scope = get(REPOSITORY_SCOPE),
        )
    }
    // Shared with the Community repository, which hides the same accounts discovery does.
    single { FriendReports(nexus = get(), session = get()) }
    single { ModeratorFlags(nexus = get(), botPubky = get<PubkyEnvironment>().moderationBotPubky) }
    single<DiscoveryRepository> {
        DiscoveryRepositoryImpl(
            get(), get(), get(), get(), get(), get(), get(), get(),
            reportClient = ReportClient(http = get(), baseUrl = get<PubkyEnvironment>().webBaseUrl),
            environment = get(),
            blockedAccounts = get(),
            friendReports = get(),
            moderatorFlags = get(),
            epochs = get(),
        )
    }
    single<CommunityRepository> {
        CommunityRepositoryImpl(
            pubky = get(),
            session = get(),
            revalidator = get(),
            nexus = get(),
            tagRepository = get(),
            identityRepository = get(),
            discoveryRepository = get(),
            blockedAccounts = get(),
            friendReports = get(),
            moderatorFlags = get(),
            epochs = get(),
        )
    }

    single<TagRepository> {
        TagRepositoryImpl(pubky = get(), session = get(), revalidator = get(), nexus = get(), epochs = get())
    }

    viewModel { OnboardingViewModel(identityRepository = get(), ringPresence = get()) }
    viewModel { RestorePhraseViewModel(identityRepository = get(), passwordManager = get()) }
    viewModel { RestoreFileViewModel(identityRepository = get()) }
    viewModel { params ->
        UnregisteredKeyViewModel(
            pubky = params.get(),
            custody = params.get(),
            signupRepository = get(),
            identityRepository = get(),
        )
    }
    viewModel { params ->
        LocalSignupViewModel(
            signupRepository = get(),
            identityRepository = get(),
            registerHeldKey = params.getOrNull() ?: false,
        )
    }
    viewModel { BackupStartViewModel(keyBackup = get(), ringPresence = get(), passwordManager = get()) }
    viewModel { BackupPhraseViewModel(keyBackup = get(), passwordManager = get()) }
    viewModel { BackupQuizViewModel(keyBackup = get()) }
    viewModel { BackupFileViewModel(keyBackup = get()) }
    viewModel { BackupRingViewModel(keyBackup = get(), ringPresence = get()) }
    viewModel { BackupReminderViewModel(identityRepository = get(), appPreferences = get()) }
    viewModel { SignupStartViewModel(signupRepository = get(), priceSource = get()) }
    viewModel { InviteCodeViewModel(signupRepository = get()) }
    viewModel { PhoneVerificationViewModel(signupRepository = get()) }
    viewModel { LightningVerificationViewModel(signupRepository = get(), priceSource = get()) }
    viewModel {
        HomeViewModel(
            identityRepository = get(),
            deckRepository = get(),
            srsRepository = get(),
            settingsRepository = get(),
            appPreferences = get(),
            recapClock = get(),
            discoveryRepository = get(),
            storeRatingGate = get(),
        )
    }
    viewModel { params ->
        RecapViewModel(
            year = params.get(),
            identityRepository = get(),
            deckRepository = get(),
            srsRepository = get(),
            settingsRepository = get(),
            discoveryRepository = get(),
        )
    }
    viewModel { DeckRequestViewModel(discoveryRepository = get()) }
    viewModel { BlockedUsersViewModel(discoveryRepository = get()) }
    viewModel { SessionsViewModel(signerRepository = get(), signInInbox = get()) }
    viewModel { params ->
        ReportViewModel(
            accountPubky = params.get(0),
            deck = params.values.getOrNull(1) as? Deck,
            discoveryRepository = get(),
            postUri = (params.values.getOrNull(2) as? String)?.let(::PubkyUri),
        )
    }
    viewModel { DecksLibraryViewModel(deckRepository = get(), identityRepository = get()) }
    viewModel { params ->
        DeckDetailViewModel(
            deckId = params.get(0),
            authorPubky = params.values.getOrNull(1) as? String,
            deckRepository = get(),
            cardRepository = get(),
            identityRepository = get(),
            srsRepository = get(),
            mediaRepository = get(),
            tagRepository = get(),
            discoveryRepository = get(),
            appPreferences = get(),
            communityRepository = get(),
        )
    }
    factory { DriveLibrary(identityRepository = get(), deckRepository = get(), srsRepository = get()) }
    factory { (scope: CoroutineScope, voice: DriveVoice, script: DriveScript) ->
        DriveStudySession(
            scope = scope,
            writeScope = get(REPOSITORY_SCOPE),
            identityRepository = get(),
            deckRepository = get(),
            srsRepository = get(),
            appPreferences = get(),
            voice = voice,
            script = script,
        )
    }
    viewModel { params ->
        StudySessionViewModel(
            deckId = params.values.getOrNull(0) as? String,
            srsRepository = get(),
            deckRepository = get(),
            cardRepository = get(),
            settingsRepository = get(),
            identityRepository = get(),
            discoveryRepository = get(),
            appPreferences = get(),
            storeRatingGate = get(),
            // A preview samples a deck nobody has kept — no grading, no session. See the VM.
            isPreview = params.values.getOrNull(1) as? Boolean == true,
            previewAuthorPubky = params.values.getOrNull(2) as? String,
        )
    }
    viewModel { params ->
        DeckEditorViewModel(
            deckId = params.getOrNull(),
            deckRepository = get(),
            cardRepository = get(),
            identityRepository = get(),
            mediaRepository = get(),
            discoveryRepository = get(),
            appPreferences = get(),
        )
    }
    viewModel { params ->
        EditCardViewModel(
            deckId = params.get(0),
            // Blank creates a card rather than editing one — see EditCardViewModel.
            providedCardId = params.get(1),
            cardRepository = get(),
            deckRepository = get(),
            mediaRepository = get(),
        )
    }
    viewModel { PasteImportViewModel(importRepository = get()) }
    viewModel { MaterialImportViewModel(cardDrafting = get(), importRepository = get()) }
    viewModel {
        CommunityFeedViewModel(
            communityRepository = get(),
            tagRepository = get(),
            deckRepository = get(),
            environment = get(),
            preferences = get(),
        )
    }
    viewModel { params ->
        CommunityThreadViewModel(
            uri = PubkyUri(params.get<String>()),
            communityRepository = get(),
            deckRepository = get(),
            environment = get(),
        )
    }
    viewModel { CommunityComposerViewModel(communityRepository = get(), tagRepository = get()) }
    viewModel { params ->
        BulkImportViewModel(
            importRepository = get(),
            mediaProcessor = get(),
            answering = params.getOrNull<String>()?.let(::PubkyUri),
        )
    }
    viewModel { TriageViewModel(importRepository = get()) }
    viewModel { ImageSheetViewModel(unsplashClient = get()) }
    viewModel {
        PublishDeckViewModel(
            importRepository = get(),
            deckRepository = get(),
            identityRepository = get(),
            mediaRepository = get(),
            discoveryRepository = get(),
            appPreferences = get(),
            communityRepository = get(),
        )
    }
    viewModel {
        ProfileViewModel(
            identityRepository = get(),
            deckRepository = get(),
            srsRepository = get(),
            discoveryRepository = get(),
            appPreferences = get(),
            pubkyEnvironment = get(),
            kidsMode = get(),
        )
    }
    viewModel { KidsModeViewModel(kidsMode = get()) }
    viewModel { params ->
        SettingsViewModel(
            identityRepository = get(),
            pubkyClient = get(),
            appPreferences = get(),
            unsplashKeyStore = get(),
            unsplashClient = get(),
            settingsRepository = get(),
            appVersion = params.getOrNull() ?: "",
        )
    }
    viewModel {
        DiscoverViewModel(
            discoveryRepository = get(),
            tagRepository = get(),
            identityRepository = get(),
            preferences = get(),
        )
    }
    viewModel {
        SearchViewModel(
            discoveryRepository = get(),
            identityRepository = get(),
            signerRepository = get(),
            signInInbox = get(),
        )
    }
    viewModel { params ->
        TagBrowseViewModel(
            tag = Tag(params.get<String>()),
            discoveryRepository = get(),
            identityRepository = get(),
        )
    }
    viewModel { params ->
        FriendProfileViewModel(
            targetPubky = params.get(),
            identityRepository = get(),
            discoveryRepository = get(),
            deckRepository = get(),
            pubkyEnvironment = get(),
            kidsMode = get(),
        )
    }
    viewModel { params ->
        FollowListViewModel(
            targetPubky = params.get(),
            source = params.get(),
            discoveryRepository = get(),
            identityRepository = get(),
        )
    }
}
