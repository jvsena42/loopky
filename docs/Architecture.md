# Loopky — Architecture

> **Scope:** Technical architecture for the Loopky KMP app. Describes what is built, not what was planned; sections that describe a possible future say so.
> **Reads alongside:** [`docs/specs.md`](./specs.md)

---

## 1. Overview

Loopky is a **Kotlin Multiplatform** flashcards app targeting iOS and Android. Business logic — domain models, repositories, and ViewModels — lives in a single `shared` module (`commonMain`). Repositories own the business logic; there is no separate use-case layer. Each platform renders its own native UI: **Jetpack Compose** on Android (`androidApp/src/main`) and **SwiftUI** on iOS (`iosApp/`). Identity, social graph, tags, and published decks are backed by **Pubky**, accessed through the UniFFI bindings that `pubky-core-ffi-fork` generates (§7).

**Both apps are feature-built end to end.** Every surface described here runs on Android and on iOS. iOS runs against a real homeserver and is on the App Store (`id6818114611`); TestFlight is still where release candidates go first. `journeys/README.md` lists what has not been driven on a device.

Deck import — the flow the rest of the product hangs off — is specified in [`docs/specs.md`](./specs.md).

---

## 2. Guiding principles

1. **Share logic, not pixels.** Everything above the UI layer is shared Kotlin. Rendering, navigation, and platform ergonomics are native.
2. **Platform-native feel.** iOS gets HIG sheets, SF Pro, and `UIImpactFeedback`; Android gets Material 3, Roboto, and `HapticFeedbackConstants`. Same state, different skins.
3. **Parse and triage work offline.** Paste-to-Import (spec §5) needs no network; only publish touches the homeserver. The app as a whole is *not* offline-first — everything else reads through Pubky.
4. **Pubky is the source of truth for published data.** The cache is in-memory and per-session — not a parallel database, and not persisted (§8.1). There is no private-deck local-only path in v1 (spec §11).
5. **One ViewModel per screen, one StateFlow per ViewModel.** Screens are thin; state transitions live in shared code and are unit-testable.
6. **Platform glue only at the edges.** Pubky FFI, TTS, speech recognition, haptics, clipboard and file I/O are the only code with a platform half. Everything else is pure `commonMain`. Some of that glue is `expect`/`actual` and some is a plain interface bound per-platform in Koin (`Speaker`, `SpeechRecognizer`, `BackgroundTasks`, `PubkyRingPresence`) — the Koin form is preferred where the implementation needs platform context or lifecycle.

---

## 3. Module layout

```
loopky/
├── shared/                        ← KMP business logic
│   └── src/
│       ├── commonMain/            ← domain + data + presentation (VMs)
│       ├── commonTest/            ← the whole test suite
│       ├── jvmSharedMain/         ← the JVM family: JNA bindings, java.time/security/zip, HTTP
│       ├── androidMain/           ← TTS, speech, WorkManager, keystore vaults, Koin
│       ├── jvmMain/               ← desktop: file stores, ImageIO, no-op platform, libpubkycore
│       └── iosMain/               ← Pubky FFI adapter, TTS, speech, BGTaskScheduler, Koin
│
├── androidApp/                    ← Android app
│   └── src/main/kotlin/.../
│       ├── ui/                    ← Compose screens + navigation
│       ├── LoopkyApp.kt           ← Application; starts Koin
│       └── MainActivity.kt        ← single activity, deeplink entry
│
├── cli/                           ← `loopky`, the headless client (§13)
│   └── src/main/kotlin/.../cli/   ← commands, --json schema, exit codes, terminal QR
│
└── iosApp/                        ← iOS app
    ├── PubkyCore/                 ← Swift package: libpubkycore from the fork's release
    └── iosApp/
        ├── Views/                 ← SwiftUI screens
        ├── Navigation/            ← NavigationStack
        ├── DI/                    ← Koin bootstrap + the Flow→SwiftUI bridge
        ├── Pubky/                 ← IosPubkyClient.swift + generated pubkycore.swift
        └── iOSApp.swift           ← @main
```

**Dependency direction:**

```
     ┌──────────────────┐  ┌────────────────┐  ┌──────────────┐
     │ androidApp       │  │ iosApp         │  │ cli          │
     │ (Compose + Nav)  │  │ (SwiftUI + NS) │  │ (no UI, §13) │
     └────────┬─────────┘  └────────┬───────┘  └──────┬───────┘
              │                     │                 │
              └──────────┬──────────┴─────────────────┘
                         ▼
                   ┌───────────┐
                   │  shared   │
                   │ commonMain│
                   │  domain   │
                   │   data    │
                   │    VMs    │
                   └─────┬─────┘
                         ▼
        jvmSharedMain / androidMain / jvmMain / iosMain actuals
                         ▼
             pubky-core-ffi-fork bindings
```

`:cli` consumes the same graph and stops at `data` — it resolves repositories from Koin and
treats `presentation/` as dead weight. Its command functions live one module down, in the
`:cli-core` library, so a second front end can share them (§13.15). That is the shape the no-use-case-layer rule pays off in:
a third consumer needed no new layer, only a platform module.

Platform UI modules depend on `shared`. `shared` depends only on Kotlin stdlib, Coroutines, kotlinx-serialization, Koin (+ the Koin ViewModel DSL), the multiplatform `androidx.lifecycle` ViewModel, Liftric KVault, and (via expect/actual) the Pubky FFI. SQLDelight and multiplatform-settings are **not** dependencies in v1 — see §8.

> **Note (v1 reality vs. earlier design).** This doc originally sketched a SQLDelight cache, multiplatform-settings, and SKIE. None were ever added: repositories are Pubky-only with an in-memory per-session cache, secrets persist via `SecureSessionStore` (KVault), and the Swift↔Flow bridge is hand-rolled (§9.2). Sections below are annotated where they describe a *possible future* rather than the current build.

> **UI strategy — settled.** Fully native UI per platform: Compose on Android, SwiftUI on iOS. Compose Multiplatform UI is **not** used for screens, and since #273 the Compose Multiplatform *artifacts* are gone too — `:androidApp` is a plain `com.android.application` module with no `commonMain` to put a shared screen in, building against AndroidX Compose (`androidx.compose:compose-bom`), which is what it was importing all along.

---

## 4. Layered architecture inside `shared/commonMain`

### 4.1 Domain

Pure Kotlin. No framework imports.

- **Models:** `Deck`, `Card` (+ `CardSide`, `MediaRef`), `Tag`, `PubkyIdentity`, `ImportDraft`, `ParsedRow`, `SrsGrade` (Again/Hard/Good/Easy), `SrsState`, `StudySettings`, `AppError` (+ `ErrorReason`).

Business logic (parse, triage, publish, review, follow, sign-in/out) lives on repositories — see §4.2. There is no separate use-case layer.

### 4.2 Data (Repositories)

Repositories are the only layer that talks to Pubky, and they also **own the business logic**: parsing, triage, publishing, SRS grading, follow/unfollow, and session handling are all methods on the relevant repo. They expose **`Flow`s** for reads and suspend functions for writes. No UI state lives here. There is **no SQLDelight in v1** — each repo keeps an in-memory per-session cache fronting `PubkyClient`.

| Repository | Responsibilities | Backing |
|---|---|---|
| `IdentityRepository` | Current session, pubky, capabilities; the Ring deeplink pair `beginSignIn()`/`AuthFlowHandle.complete()`, the local-key paths `signInWithKey()`/`createLocalAccount()`/`registerHeldKey()`, `adoptSession()` for an injected `LOOPKY_SESSION`, and `signOut()`/`revokeSession()` (§7.8) | Pubky FFI + `SecureSessionStore` (KVault) |
| `DeckRepository` | CRUD + `publish(deck, cards)` / fetch decks; enforces the "each side has at least one populated field" rule. Also owns **deck** following — `followDeck()` / `unfollowDeck()` / `listFollowed()` — and `clone()` (§8.0). Deck follows live here rather than on `DiscoveryRepository` because `listFollowed()` merges with `listOwned()` behind one `changes` flow, `sync()` resolves a followed deck's author from the subscription, and `DiscoveryRepositoryImpl` already depends on this repo | Pubky FFI + in-memory cache |
| `CardRepository` | CRUD cards within a deck | Pubky FFI + in-memory cache |
| `ImportRepository` | `parse(rawText, separator)` per spec §6/§7 (col 1 → front, col 2 → back, extras dropped — spec §8), `setDecision()` / `keptRows()` triage, in-memory drafts, dedupe | In-memory |
| `TagRepository` | Read/write Pubky tags on any subject (deck or profile); the reserved `loopky-*` index labels via `putReservedTag`; deck-topic (`trendingDeckTags`), tagged-subject and tagger-count reads via Nexus (§7.7) | Pubky FFI + Nexus REST |
| `DiscoveryRepository` | Decks by followed **users**, `followUser()` / `unfollowUser()` — deck-level following is on `DeckRepository`, plus verified network-wide reads: `decksByTagGlobal()`, `loopkyUsers()` and `suggestedPeople()` | Pubky FFI + Nexus REST |
| `SrsRepository` | Per-card SRS state; the study queue (**due reviews then never-seen cards** — `isNew` is not `isDue`, §8.6), per-deck `DeckCounts`, `mastery()`, `review(card, grade)`, and today's `dailyProgress` | Pubky FFI + in-memory cache |
| `MediaRepository` | Image + audio blob storage for cards | Pubky FFI (blobs) + platform file I/O |
| `KeyBackupRepository` | Backing up a key Loopky itself holds: the recovery phrase, the confirm quiz, the encrypted recovery file, the Ring export deeplink. Split from `IdentityRepository` because nothing here produces or consumes a `Session` | `LocalKeyStore` (KVault) + Pubky FFI |
| `SignupRepository` | Getting a homeserver account: SMS, Lightning or invite-code approval, and the in-flight token (§7.8). Stops at the token — redeeming it is `IdentityRepository` | Homegate REST + `SignupTokenStore` |
| `SettingsRepository` | The user's own study settings (`/pub/loopky/settings.json`) — the new-cards-per-day goal and the Hard/Good/Easy intervals (§8.6) | Pubky FFI + `AppPreferences` mirror |

All repositories are interfaces in `commonMain` with implementations in `commonMain` (`data/repository/impl/`); only the FFI- and file-touching parts drop into `androidMain`/`iosMain` actuals.

### 4.3 Presentation (ViewModels)

KMP ViewModels extend the multiplatform `androidx.lifecycle.ViewModel` and launch work in
`viewModelScope`. One per screen or sheet.

```kotlin
class PasteImportViewModel(
    private val importRepo: ImportRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(PasteImportUiState.Empty)
    val state: StateFlow<PasteImportUiState> = _state.asStateFlow()

    fun onTextChanged(text: String) {
        viewModelScope.launch { _state.update { /* debounce + parse */ } }
    }
    fun onSeparatorOverride(sep: Separator) { /* re-parse */ }
    fun onNextClicked() { /* emit nav effect on _effects */ }
}
```

Rules:
- Extend `androidx.lifecycle.ViewModel`; use `viewModelScope` (cancels in `onCleared()`). Do not
  hand-roll a `CoroutineScope`/`onDispose()`.
- Mutate state with `_state.update { }`, never `_state.value = …`.
- `UiState` is a `sealed interface` (modes) or a single data class with nullable fields — never leak domain models raw.
- Events the UI fires are plain method calls. One-shot effects (navigation, haptics, toasts) are a separate `SharedFlow<UiEffect>`.
- No UI-framework imports beyond the multiplatform `androidx.lifecycle.ViewModel`. No `@Composable`, no `ObservableObject`.

See the **Coding conventions** section in `CLAUDE.md` for the full prescriptive ruleset (this doc points there to avoid re-drift).

The shipped set, one package per surface under `presentation/`:

| Package | ViewModels |
|---|---|
| `onboarding/` | `OnboardingViewModel` |
| `signup/` | `SignupStartViewModel`, `PhoneVerificationViewModel`, `LightningVerificationViewModel`, `InviteCodeViewModel`, `LocalSignupViewModel` |
| `home/` | `HomeViewModel` |
| `decks/` | `DecksLibraryViewModel`, `DeckDetailViewModel`, `DeckEditorViewModel`, `EditCardViewModel` |
| `importflow/` | `PasteImportViewModel`, `TriageViewModel`, `PublishDeckViewModel`, `BulkImportViewModel` |
| `study/` | `StudySessionViewModel` |
| `discover/` | `DiscoverViewModel`, `SearchViewModel`, `TagBrowseViewModel` |
| `profile/` | `ProfileViewModel`, `FriendProfileViewModel`, `FollowListViewModel` |
| `settings/` | `SettingsViewModel` |
| `media/` | `ImageSheetViewModel` |

---

## 5. UI layer (per platform)

Both platforms consume the same VMs. Only rendering, navigation, and platform glue differ.

### 5.1 Android (`androidApp/src/main`)

- **UI:** Jetpack Compose, Material 3 components styled by Loopky design tokens.
- **State:** `val ui by vm.state.collectAsStateWithLifecycle()` in each screen composable.
- **Navigation:** Jetpack Navigation Compose, through `NavController.navigateTo()` (`ui/nav/NavExt.kt`), which dedups the current destination. Four top-level tabs (Study / Decks / Discover / Profile) on a Material 3 Expressive `ShortNavigationBar`.
- **DI:** Koin Android, started in `LoopkyApp.onCreate` (the `Application`, not the activity — WorkManager can start the process without one). Screens resolve their VM via `koinViewModel()`, which scopes it to the nav backstack entry.
- **Platform glue:** `AVSpeechSynthesizer`'s Android counterpart is `android.speech.tts.TextToSpeech`; haptics via `HapticFeedbackConstants`; image picker via Activity Result APIs.

**Edge-to-edge, and Play's warning about it (#339).** `MainActivity` is the only activity Loopky
owns and it calls `enableEdgeToEdge()` before `super.onCreate`. Play Console still attaches "Edge-to-edge
may not display for all users" to the release. What a static look at the build shows, as of 1.5.0:

- No Loopky class calls `Window.setStatusBarColor`, `setNavigationBarColor` or
  `setNavigationBarDividerColor`. The only callers in the dex are AndroidX's own
  (`androidx.activity.EdgeToEdgeApi*`, `androidx.core.splashscreen.SplashScreen$Impl31`,
  `androidx.core.view.WindowCompat`) — the backward-compatible paths `enableEdgeToEdge()` itself is
  made of. No theme sets `windowOptOutEdgeToEdgeEnforcement`, and no dialog is full-screen.
- The merged manifest carries six activities Loopky does not own. Five are translucent or hidden
  trampolines (Play Services auth, Credentials, Play Core). The sixth,
  `GmsBarcodeScanningDelegateActivity`, declares no theme, so it inherits the application's, and
  nothing in it can be made to call `enableEdgeToEdge()` from here.

So nothing in Loopky's own code is what the warning could be keyed on, and the wording is advisory —
it does not name a class. The Console's detail view was not available when this was written; if it
names one, that is the thing to re-check, and whether shrinking the release (#338) changes the
answer is untested.

The device pass the warning asks for did find real defects, none of them in portrait. Every screen
that padded itself did so for `WindowInsets.systemBars` or `statusBars`, which leave out the display
cutout and, on a tab screen, a navigation bar that is not at the bottom. In landscape with
three-button navigation that put the study screen's Close button under the cutout and Home's
"See all" under the navigation bar; beside the rail, and in the guest shell, the end of a list sat
under the bar. All of them now read `WindowInsets.screenEdges` (`ui/layout/ScreenInsets.kt`).

**The study card's flip, measured (2026-09-04, `emulator-5554`, Type the answer on).** The turn was dropping every other frame, and the cause was the keyboard: the answer field took focus as the back face composed, at the 90° crossing, and showing the IME makes SurfaceFlinger allocate its window surface, which the card's frames then blocked behind (`eglSwapBuffers` ~425 ms, found with `atrace --async_start view gfx`). Focus now follows the flip.

| | Before | After |
| --- | --- | --- |
| Frames per 750 ms flip | 21 | 44 |
| Janky frames | 13.6% | 7.1% |
| p90 frame | 32 ms | 16 ms |
| Card y across front / answering / graded | 405 → 579 → 405 | 405 in all three |

Seven other causes were built and benched first, and p99 stayed at 400–450 ms through each: a height animation on the rows under the card, composing the back face at the crossing, `TextAutoSize`, the rounded clip outside the 3D layer, `rotationY` itself, the reveal haptic, and the card's ripple. Two more things from the same run. `imePadding()` pads by the keyboard's whole height, so moving it from the screen onto the input block sheared Give up off the bottom — laid out, drawn nowhere, answering no tap; the screen carries no `imePadding()` at all, and the card's own height clears the keyboard. And the input is drawn from the card's own `CardSnapshot`, because `AnimatedContent` keeps the outgoing card composed through its fade and re-runs the content lambda: read from live state, the outgoing card drew the next card's input and raised the keyboard over a front (8 of 8 advances, read from `dumpsys input_method`).

### 5.2 iOS (`iosApp/`)

- **UI:** SwiftUI, styled by Loopky design tokens mirrored in Swift.
- **State:** shared VMs exposed as `ObservableObject` wrappers over the hand-rolled Flow bridge — `IosFlowWatcher` on the Kotlin side, `FlowObserver` / `FlowEffectSink` on the Swift side. See §9.2.
- **Navigation:** `NavigationStack` per tab, `.sheet`/`.fullScreenCover` for Paste-to-Import and triage.
- **DI:** Koin started from `iOSApp.swift` via `doInitKoin(rawPubkyClient:)`, which hands in the Swift `IosPubkyClient`; VMs are handed to views via initializers.
- **Platform glue:** `AVSpeechSynthesizer` for TTS, `UIImpactFeedbackGenerator` for haptics, `PHPickerViewController` for images, `AVAudioRecorder` for audio cards.

### 5.3 Theming

Brand tokens are **hand-maintained in two places** and mirror each other — there is no token file
and no codegen:
- Android: `androidApp/.../ui/theme/LoopkyColors.kt`, applied through `LoopkyTheme`.
- iOS: `iosApp/iosApp/Views/LoopkyColor.swift`.
- The shared module does **not** hold a Compose theme.

A palette change therefore has to be made twice. That is the cost of native-per-platform UI; it is
small enough (one data class, one enum) that a generator has not earned its keep.

---

## 6. State flow — Paste-to-Import walkthrough

Ties spec §5 (UX flow) to code. Each arrow is an actual function call.

```
┌─ User action ────────────┐   ┌─ Platform UI ────────────┐   ┌─ shared VMs/repos ─────────────┐   ┌─ Pubky / local ─┐
│ Taps "+" → Paste screen  │ → │ PasteScreen              │ → │ PasteImportViewModel: Empty    │   │                 │
│                          │   │                          │   │                                │   │                 │
│ Pastes text              │ → │ onTextChanged(text)      │ → │ ImportRepository.parse()       │   │                 │
│                          │   │                          │   │ _state = Preview(draft)        │   │                 │
│                          │   │                          │   │                                │   │                 │
│                          │   │ collectAsState → redraw  │ ← │                                │   │                 │
│                          │   │ 3 flip-card previews     │   │                                │   │                 │
│                          │   │                          │   │                                │   │                 │
│ Overrides separator      │ → │ onSeparatorOverride(…)   │ → │ re-parse → Preview(draft')     │   │                 │
│                          │   │                          │   │                                │   │                 │
│ Taps Next                │ → │ nav → TriageScreen       │ → │ TriageViewModel(draft)         │   │                 │
│ Swipes keep/discard      │ → │ onSwipe(id, decision)    │ → │ ImportRepository.setDecision() │   │                 │
│                          │   │                          │   │                                │   │                 │
│ Completes triage         │ → │ nav → PublishDeckScreen  │ → │ PublishDeckViewModel           │   │                 │
│ Fills metadata, Publish  │ → │ onPublish(meta)          │ → │ DeckRepository.publish()       │ → │ Pubky homeserver│
│                          │   │                          │   │   → in-memory session cache    │   │                 │
│                          │   │ success screen + haptic  │ ← │ _state = Success(deck)         │   │                 │
│                          │   │                          │   │                                │   │                 │
│ Undo (within 10 s)       │ → │ onUndo()                 │ → │ DeckRepository.delete(deck)    │ → │ Pubky homeserver│
│                          │   │ nav ← paste screen       │ ← │ restore Preview(draft)         │   │                 │
└──────────────────────────┘   └──────────────────────────┘   └────────────────────────────────┘   └─────────────────┘
```

Every state listed in spec §10 maps to a single `PasteImportUiState` / `TriageUiState` / `PublishDeckUiState` variant. The spec §10 state list is the acceptance checklist for these three VMs.

Bulk file import (`BulkImportViewModel`) rejoins this flow at the publish step, skipping triage for a summary screen — spec §5.4.

---

### 6.1 Cards from your own material, written on the device (#668)

`MaterialImportViewModel` turns notes, a PDF, a `.pptx` or a photographed page into cards with the
model the phone ships: Gemini Nano (ML Kit GenAI) on Android, Foundation Models on iOS 26+. It is a
new source for the same spine, not a new one: material → text → `StudyMaterial.sections` →
`OnDeviceModel.write` → `CardDrafting.parse` → `ImportRepository.parseBulkNotes` → triage → publish.

- **Getting the text out is platform code; everything after is shared.** The screens read the file
  (`MaterialReader` on each platform) and hand plain text over. Only `.pptx` is parsed in Kotlin
  (`SlideText`), because neither platform reads one.
- **The same notes give the same cards.** `Sampling` has a greedy mode and a seeded one and no
  unseeded one; `CardDrafting.requestFor` is a pure function of the section; sections are the same
  size on every phone whose context allows it; each request gets a fresh session. On Apple's model,
  temperature 0.2 gave up to three different answers in five runs; greedy and seeded gave one, also
  across processes. The guarantee ends where the model changes: an OS or model update, or another
  phone, can answer differently.
- **The answer is `front | back` lines, not structured output.** Guided generation ran for about a
  minute on Japanese before failing; lines take one to three seconds. `CardDrafting.parse` is what
  makes that safe.
- **The worked example in the prompt is in the material's language** (`MaterialLanguage`). With an
  English example the model wrote English questions about Korean and German notes. It is also why a
  change of language starts a new section.
- **A runaway section is retried once, in halves, with a fixed seed.** Repeating a greedy request
  would repeat the failure. A section that fails again is skipped and the screen says how many were.
- **The cards always go through triage**, unlike a bulk file: a small model pairs facts wrongly, and
  a published deck is public.
- **It is one side of Ask your AI**, beside the prompt for an AI app, behind a switch shown only
  when the model is available, which is most phones not. `status()` is the only answer to trust;
  there is no list of devices to check. The screen owns the ViewModel, so switching sides keeps the
  notes, and the switch is disabled while a run is going.
- **That prompt, pasted as notes, is drafted as the request inside it** (`AgentPrompt.requestIn`,
  `CardDrafting.topicRequestFor`), since sitting one switch away it gets pasted there. As notes it
  would give cards about installing the CLI. A topic is written from the model's own knowledge,
  which is weaker than writing from notes: on Apple's model a request came back as about fifteen
  cards whatever number it asked for, and one card in five was wrong or vague. The screen says to
  check each card, and triage is where they are caught.
- **The text never leaves the phone, but ML Kit reports usage metrics to Google** about its own
  calls. Play's Data Safety form has to say so.

`NSCameraUsageDescription` names this use too. Audio is not supported.

## 7. Pubky integration

**Decision:** Loopky consumes the UniFFI-generated bindings shipped by `pubky-core-ffi-fork` directly. No handwritten FFI, no cinterop. The JVM family takes them from the fork's Maven artifacts, and iOS from the files of a release (§7.4).

### 7.1 Shared interface

> **Bulk operations.** `PubkyClient` has no batch/multi-put primitive, and all writes are sequential per operation. Publishing, deck listing, the `delete()` sweep and chunk reads all want bounded concurrency (#43 §4). Since the interface is a deliberate 1:1 FFI mirror, that stays a *repository-level* concern unless the FFI grows bulk calls. Two prerequisites before turning concurrency on: `MutableSessionProvider.value` is a plain non-atomic `var` read on every retry attempt, and `SessionRevalidatorImpl` serializes revalidation without coalescing it. Every `list()` call site now pages through `cursor`/`limit` (`data/repository/impl/PubkyPaging.kt`); the deck listing also asks for `shallow`.

> **One authenticated write is one request — but only since #105, and only because the fork caches the session.** Every `*_with_session` FFI call used to begin with `restore_session`, whose cookie path ends in a full `/session` round trip. A record write therefore cost **two** HTTP requests: a revalidation nobody asked for, then the write. A 9,263-card deck delete is ~100 records, so ~200 requests, half of them overhead — and publish paid the same tax per chunk. The overhead was also what saturated the homeserver's rate limiter, which forced the sweeps down to a concurrency of 2 and serialized them; the two effects compounded. `src/session_cache.rs` in the fork now imports a session once per secret and hands out clones, so both sweeps run at the ordinary [`MAX_IN_FLIGHT`] width again.
>
> Two things worth not re-deriving. **True batching is not available**: the homeserver's DELETE route handles exactly one entry and the SDK exposes only `storage().delete(path)`, so a recursive delete needs homeserver *plus* SDK *plus* FFI work. And **the reuse is safe because revalidating first was never what made a write safe** — the homeserver checks the session on the write itself and answers 401 when it will not accept it, so an expiry is caught either way; the fork drops the cached session on a 401/403, re-imports, and retries once, which is why `isSessionExpired()` still sees the same `"Failed to import session: …"` wording it classifies on.

`com.github.jvsena42.loopky.data.pubky.PubkyClient` in `shared/commonMain` is a **thin** Kotlin interface that mirrors the FFI surface one-for-one. It hides the `List<String>` `[status, payload]` convention behind `Result<String>` but does **not** introduce deck/card concepts — higher-level domain operations live in the repositories layer. The interface groups calls into: keys & mnemonics, recovery files, auth/sessions (including the Pubky Ring-style `startAuthFlow` / `awaitAuthApproval` / `parseAuthUrl` flow), records (secret-key and session variants), DHT resolution, and network switching.

### 7.2 Android wiring

- The UniFFI-generated binding (package `uniffi.pubkycore`) and the native libraries are Maven artifacts of [`pubky-core-ffi-fork`](https://github.com/jvsena42/pubky-core-ffi-fork), at the one version `pubkyCoreFfi` in `libs.versions.toml`: `pubky-core-ffi-kotlin` for `jvmSharedMain`, `-android` (an AAR with the four ABIs), and `-linux-x86-64` and `-darwin-aarch64` for the desktop. Nothing native is committed for the JVM family.
- `:androidApp:verifyPubkyCore` runs before every build and compares the packaged `.so` files with `gradle/pubky-core-ffi.sha256`. An AAR without them is a valid AAR, and the first sign of a missing one is an FFI call failing on a device long after CI went green.
- JNA is required by the generated bindings and declared as an `@aar` dependency on `androidMain` (see `libs.versions.toml` → `jna`).
- `UniffiPubkyClient` (`shared/src/jvmSharedMain/kotlin/com/github/jvsena42/loopky/data/pubky/UniffiPubkyClient.kt`) is the `PubkyClient` implementation, shared with the desktop/`:cli` target and Koin-bound in `PlatformModule.android.kt`. Blocking FFI calls are dispatched off the caller's thread.

### 7.3 iOS wiring

- `iosApp/PubkyCore/` is a local Swift package whose `binaryTarget` downloads `ios.zip` from the fork's release, pinned by checksum. It holds the static library and its C header.
- UniFFI-generated `pubkycore.swift` lives at `iosApp/iosApp/Pubky/pubkycore.swift`.
- `iosApp/iosApp/Pubky/IosPubkyClient.swift` conforms to **`RawPubkyClient`**, not `PubkyClient` — a dumb pass-through returning the FFI's native `[status, payload]` arrays, because `kotlin.Result` and suspend functions cannot be implemented from Swift. `IosPubkyClientAdapter` (`shared/iosMain/.../data/pubky/`) wraps it into the shared `PubkyClient` contract on the Kotlin side and does the threading. Binary payloads cross the boundary Base64-encoded and are decoded in the Swift layer so blobs land raw on the homeserver.
- The Xcode target links the `PubkyCore` package and compiles `pubkycore.swift` + `IosPubkyClient.swift`; `iOSApp.swift` hands the client to Koin via `doInitKoin(rawPubkyClient:)`.

The iOS app runs against a real homeserver; `journeys/README.md` lists what has not been driven there.

### 7.4 Regenerating bindings

**Android and the desktop** come from a release of the fork. To move to another one:

1. Set `pubkyCoreFfi` in `gradle/libs.versions.toml`. The release must have its Apple files, which
   can arrive hours after the others: without `maven-apple.zip` the macOS artifact does not resolve.
2. Update `gradle/pubky-core-ffi.sha256` from the release, and the four components in
   `gradle/verification-metadata.xml`, after checking where the files came from:

   ```shell
   TAG=fork-v0.20.2
   gh release download "$TAG" -R jvsena42/pubky-core-ffi-fork -D /tmp/ffi \
       -p 'maven*.zip' -p ios.zip -p 'SHA256SUMS*'
   cd /tmp/ffi
   for f in maven.zip maven-apple.zip ios.zip SHA256SUMS SHA256SUMS-libraries SHA256SUMS-apple; do
       gh attestation verify "$f" -R jvsena42/pubky-core-ffi-fork \
           --signer-workflow jvsena42/pubky-core-ffi-fork/.github/workflows/release.yml \
           --source-ref "refs/tags/$TAG" --deny-self-hosted-runners
   done
   cat SHA256SUMS-libraries SHA256SUMS                      # -> pubky-core-ffi.sha256
   unzip -q maven.zip && unzip -q maven-apple.zip
   find io -name '*.aar' -o -name '*.jar' -o -name '*.module' -o -name '*.pom' | xargs sha256sum
   ```
3. Build. Gradle refuses a file that is not the pinned one, and `verifyPubkyCore` a library that is not.

Never pin what Gradle downloaded: `--write-verification-metadata` would record whatever arrived.

No native library is committed. CI refuses one anywhere in the history of a branch, and also a new
archive or a file over 1 MB: `.github/scripts/no-native-libraries.sh` lists what is allowed.

To try an unreleased build, put its libraries in the fork's `maven/libs` and publish it to the local
Maven repository. A release build of the Android app still verifies the `.so` pins. The CLI and the
MCP server have no such check, so never ship one built with these flags:

```shell
(cd ../pubky-core-ffi-fork/maven && ./gradlew :kotlin:publishToMavenLocal :android:publishToMavenLocal -PffiVersion=0.20.2)
./gradlew :androidApp:assembleDebug -PpubkyCoreFfiLocal=true --dependency-verification=off
```

`:cli` and `:mcp` need both desktop libraries, because `:shared` depends on both. Take the one you
did not build from a release, and run `publishToMavenLocal` without naming modules.

**iOS** takes `ios.zip` from the same release, downloaded and attested above. Set the version in the
`url` of `iosApp/PubkyCore/Package.swift` and the `checksum` from `SHA256SUMS-apple`, and copy the
binding, which only works with the library of its own release:

```shell
unzip -p /tmp/ffi/ios.zip pubkycore.swift > iosApp/iosApp/Pubky/pubkycore.swift
```

### 7.5 Session & key storage

**Resolved.** The signed-in `Session` persists through the `SecureSessionStore` interface
(`data/storage/`), backed by Liftric KVault: `AndroidSecureSessionStore` wraps
Keystore-backed EncryptedSharedPreferences, `IosSecureSessionStore` wraps the Keychain.
Secrets never touch multiplatform-settings or ad-hoc storage.

**A key Loopky holds itself** goes in the same secrets vault, through `LocalKeyStore` (#147).
Three reasons it is not a field on the stored `Session`: the key exists *before* a session does (on
the generated-phrase screen `signUp` has not run yet); `KeyCustody` — who holds the key, and which
backups are done — is asked constantly by surfaces that must never see a secret, and deriving it
from a session blob would mean decrypting the key to answer a question about it; and handing
custody to Ring later becomes a flag transition rather than a schema migration of a blob every
install already holds. Only the custody is cached in memory, so the secret is resident for as long
as a caller needs it rather than for the life of the process.

**Signing out clears that key**, because a signed-out device holding a secret key is a credential
nobody is watching. `signOut(force)` *refuses* with `UnbackedUpLocalKey` when nothing has been
backed up, so the UI is forced to raise a confirm before the only copy of an identity is destroyed
— the guard is in the repository rather than only in the dialog, so no later caller can sign out
silently. A key restored from a phrase or file counts as already backed up: the user proved they
hold it by signing in with it.

Non-secret user preferences go through a *separate* interface in the same package,
`AppPreferences` — `AndroidAppPreferences` over `SharedPreferences`, `IosAppPreferences` over
`NSUserDefaults`. Deliberately not the same door: `SecureSessionStore` pays keystore/keychain
costs for the session, and a boolean the user flipped in Settings has no business sharing it.
Device-local for v1 where that is the right answer: `shareOnPubky` (#39) and the debug-only
`pubkyEnvironment` are properties of *this install*.

**Study settings took the other route.** The new-cards-per-day goal and the Hard/Good/Easy
intervals live in a `/pub/loopky/settings.json` record instead (`SettingsRepository`, §8.6), because
they decide `dueAt` values — and the review state those produce already syncs, so two devices
holding different intervals would write state computed from different rules. `AppPreferences` keeps
a **mirror** of the last-known-good copy (`cachedStudySettings`) so an offline session still
schedules with the user's own numbers; that copy is a read cache and never authorizes a write.

Today's study tally is device-local again, through `StudyProgressStore` alongside
`PendingReviewStore` — it is a motivational counter, and reconciling "cards introduced today"
across devices would cost a round trip to answer a question nobody would notice getting slightly
wrong.

### 7.6 Nexus indexer (global reads)

Global questions a single homeserver cannot answer — trending tags, prefix search, "which
decks carry this tag", "how many people follow this deck", "who else uses Loopky" — are
served by the Pubky Nexus REST API (`data/nexus/NexusClient`). **Which deployment it reads is
part of `PubkyEnvironment`, not a wire of its own** (#205): staging and production index separate
networks, and a mismatched indexer does not error — it answers normally, for the other network, so
discovery, tags, followers, search and every avatar simply come back empty while sign-in, publish
and study keep working over pkarr. Fusing it with the gate, the homeserver and the web client makes
that unconfigurable. The single escape hatch is `LOCAL_NEXUS_BASE_URL` in `local.properties`, named
for the one legitimate case — a Nexus running on your own machine (#58) — and blank on release. The
HTTP layer is the small `HttpFetcher` interface with
per-platform impls (HttpURLConnection / NSURLSession) so shared stays free of an HTTP client
dependency. It has two entry points: `get()`, where any non-2xx is a failure, and `send()`,
where **the status is data**. The second exists for gated APIs that answer 403 for "not in
your region", 408 for "ask again" and 429 with the retry window in the body — verdicts the
caller has to read rather than catch (§7.8).

Writes stay on the homeserver: tags are written as pubky-app-specs tag records (id derived
via the FFI `create_tag_id`) which Nexus indexes network-wide. **Which namespace the record
goes in decides how — and whether — it is indexed at all; see §7.7.**

Reads in use today:

| Call | Endpoint | Used for |
|---|---|---|
| `searchTagsByPrefix` | `/v0/search/tags/by_prefix/{prefix}` | tag autocomplete (no caller yet — but it *does* reach deck labels, unlike the hot list) |
| `resourcesByTag` | `/v0/stream/resources?tags=…&sorting=…&skip=…` | global deck browse (paged, `timeline`) **and** client-side deck-tag topics (`taggers_count`). Not scoped to Loopky: every caller keeps only deck manifests (`PubkyUris.parseDeckManifest`) |
| `resourceByUri` | `/v0/resource/by-uri` | per-deck tagger counts ("N followers") |
| `usersByProfileTag` | `/v0/search/users/by_tags?tags=…` | the `loopky-user` directory — **404 on prod until it redeploys, see §7.7 point 9** |
| `postAuthorsByTag` | `/v0/search/posts/by_tag/{label}` | deck-announcement authors, the directory's second source |
| `userTaggers` | `/v0/user/{id}/taggers/{label}` | verifying a self-tag |
| `searchUsersByName` | `/v0/search/users/by_name/{prefix}` | the people half of search — a name *prefix*, lexicographic, not a substring |
| `searchUsersById` | `/v0/search/users/by_id/{prefix}` | the same, by pubky prefix (Nexus rejects fewer than 3 chars) |
| `followers` | `/v0/user/{id}/followers` | who follows someone — the one direction a homeserver cannot answer |

**Deck titles are not indexed anywhere.** A manifest is a record on a homeserver and nothing
crawls its contents, so `DiscoveryRepository.searchDecks` matches titles against manifests the
client has actually fetched: the global browse sample (cached for the session, ~30 manifest reads)
widened by an exact `resourcesByTag` read when the query is a single word. A deck outside both is
not findable by title until something indexes titles — the same ceiling as #58 for topics.

`hotTags` (`/v0/tags/hot`) was removed in #26. It returns pubky.app *social* labels — live it hands
back `pubky` and `bitcoin` — and point 3 below makes it structurally impossible for a deck label to
appear there, so it could never serve deck discovery. `TagRepository.trendingDeckTags` replaces it
by aggregating labels client-side over one `resourcesByTag` page.

Everything read back is **untrusted** — anyone can write any label on any URI — so
`DiscoveryRepositoryImpl` verifies before returning: a deck URI must parse as a manifest,
its tagger must be its author, and the manifest must actually fetch; a user must have
self-tagged and have a resolvable profile. Counts come from `taggers_count` (distinct
taggers) and are approximate: fine to display, never to gate on.

#### 7.6.1 Paging global browse (#321)

Discover used to show one fixed window of the network and no way past it. Three things made that
window smaller than it looked, and all three are fixed together.

**`limit` was spent at the indexer and the verification drops came off the top.** A 12-deck ask
returned whatever survived being your own deck, a URI that is not a manifest, or a manifest that
would not fetch. Measured on staging: 11 tiles for an ordinary account, and **5** for the account
that had published 30 of the network's 71 decks. `decksByTagGlobalPage` now reads further windows
until it has `limit` verified decks, the indexer runs out, or it hits `MAX_REFILL_REQUESTS` — a
budget, so a corpus where nothing verifies cannot walk the whole tag index.

**`sorting=taggers_count` froze the window.** The resource-level count sums distinct taggers over
*every* label, so a deck whose author typed five topics outranks one four people follow; it is
deterministic, so the same 12 decks appeared forever and 11 staging decks at count 1 were
unreachable by any route. Browse now asks for `timeline` (`indexed_at` descending). That is also
the only order a cursor survives: `taggers_count` re-ranks whenever anyone tags anything, so a
`skip`-based page 2 would repeat entries and skip others.

**`skip` indexes the indexer's raw sorted set, not the entries that come back.** Nexus drops a
resource whose details no longer resolve, so a page is routinely short with more behind it —
`limit=100&skip=0` returned 69 of 71 on staging while `skip=40` surfaced two the first page had
never shown. Two consequences the code depends on: the cursor advances by the window *asked for*,
never by the arrival count (advancing by arrivals re-reads the same positions forever), and a short
page is never the end — only an **empty** one is, which is why `DeckPage.hasMore` comes from the
repository rather than `decks.size == limit`.

A page is counted in **rows**, not tiles. Twelve tiles is six rows on a phone and three on a
4-column tablet, so `DiscoverViewModel.onGridColumnsChanged` takes the grid's column count from
whichever platform is drawing it and sizes the page at `columns × BROWSE_ROWS`. The width class
itself stays in the platform layer — it is a UI concern that changes on rotation and split-screen
(§9.5) — and only pages loaded after the change use the new size, so turning the device never
re-fetches what is already on screen.

The people carousel pages on the same contract, but its cursor indexes **candidates** rather than
people: the union of the three directory reads (§7.7 point 9) costs three requests once per
session, while each candidate then costs a self-tag check plus a profile fetch. So the roll is built
once, appended to as browse turns up more deck authors, and never reordered — a cursor into a list
that reorders itself is not a cursor. The roll records *how* each candidate got on it, because a
directory entry is only someone's claim and has to prove itself with a self-tag, while an author
whose manifest has already fetched and parsed has proved it by publishing. Holding the second kind
to the self-tag as well drops exactly the people the seed exists to reach.

#### 7.6.2 Several topics: an AND the indexer cannot do

Discover's topic chips multi-select, and several of them mean decks carrying **all** of them. Nexus
cannot answer that: `tags=a,b` on `/v0/stream/resources` is a union, a repeated `tags=` is a 400,
and each resource's tag list comes back cut at **five** (hard-coded; `limit_tags` is ignored there —
39 of 67 staging decks arrived with exactly five, against 6–10 from `/v0/resource/by-uri`). So the
stream cannot even be intersected client-side (pubky/pubky-nexus#1072).

`decksByTagGlobalPage(tag, …, alsoTagged)` therefore reads **one** tag's index and drops, after
verification, any deck whose *manifest* lacks the rest. Three things follow. The cursor still
indexes that one tag's raw index and advances by the window asked for, exactly as §7.6.1 — so the
tag it reads must not change between pages of one browse, which is why `DiscoverViewModel` picks it
from the selection alone (the last tag chosen, usually the narrowest when drilling down) and never
from anything that reloads, like the trending order. A filtered page can be empty with `hasMore`, and
neither platform's footer asks again while it stays on screen, so the ViewModel follows an empty
*filtered* page straight on, a bounded number of times; unfiltered browse keeps one read per page.
And the refill ceiling still applies per page.

With a selection the chip row is **narrowed** to tags carried by decks on screen that match it all,
so no chip leads to an empty browse. Nexus has no co-occurrence read to do this completely
(pubky/pubky-nexus#1073), so the row is only as complete as the pages loaded — measured on staging,
the first page of `language` shows 36 of the 43 labels that co-occur with it, `english` and
`portuguese` all of theirs.

### 7.7 Tag indexing: what Nexus does and does not index

Non-obvious and invisible from Loopky's side — a rejected tag produces no error anywhere,
it simply never appears. Verified against `pubky-nexus` and `pubky-app-specs` sources and
live against staging (issue #40).

**0. Since pubky/pubky-nexus#1129 the subject decides, not the folder (#616).** Nexus reads tag
records only from `/pub/pubky.app/tags/` and `/pub/social/v1/tags/` (the latter for a user
pubky.app has migrated), and routes each by its subject: a profile or post joins the user/post
graph, a deck manifest, URL or file becomes a generic resource. `/pub/loopky/tags/` is skipped for
PUT and DEL alike; edges indexed from it before stay. Staging runs this since 2026-11-20, production
not yet, so **a deck tag is written to both `/pub/loopky/tags/` and `/pub/pubky.app/tags/`** with
the same id until production moves, and removing a tag that only the Loopky folder holds writes it
under pubky.app and deletes it there, so the DEL reaches the edge. Drop the Loopky copy once
production has deployed.

This couples Loopky's deck discovery to pubky.app while a user is `v0`: tags on Loopky's own decks
live in another app's namespace, and the CLI and MCP scopes reach into it (§13.2). Nexus declined
to index `social/v1/tags/` for `v0` users or app folders again (pubky/pubky-nexus#1247), so the way
out is moving the account to `v1`, which Loopky does itself for the accounts only it wrote to
(§8.0).

Points 1 and 2 below describe the Nexus before #1129, which production still runs.

**1. Two ingest paths, chosen by the tag record's own namespace.** A record at
`/pub/pubky.app/tags/{id}` is re-parsed against the pubky.app URI grammar and accepted only
if its subject is a pubky.app **post or profile**
(`nexus-watcher/src/events/handlers/tag.rs:34-52`, `pubky-app-specs/src/uri_parser.rs:128-171`).
A record under any *other* `/pub/{app}/tags/{id}` takes the universal-tag path
(`nexus-watcher/src/events/handlers/universal_tag.rs:94-138`) and files the subject as a
generic **resource**, whatever URI it is.

| Subject | Record must live at | Indexed as | Readable via |
|---|---|---|---|
| `pubky://{id}/pub/pubky.app/profile.json` | `/pub/pubky.app/tags/{id}` | user | `/v0/user/{id}/tags`, `/v0/user/{id}/taggers/{label}`, `/v0/search/users/by_tags`, `/v0/tags/hot` |
| `pubky://{author}/pub/loopky/decks/{id}/manifest.json` | `/pub/loopky/tags/{id}` before #1129, `/pub/pubky.app/tags/{id}` after | resource | `/v0/stream/resources?tags=…`, `/v0/resource/by-uri` |

`TagRepositoryImpl` writes both deck copies for exactly this reason.

**2. The resource stream cannot be scoped to Loopky.** It used to take `app`, the tag record's
path segment, and Loopky asked for `app=loopky`. pubky/pubky-nexus#1129 answers `app` with a 400
(staging since 2026-11-20), so the stream now returns every app's resources and tagged web URLs
for a label. Every read keeps only subjects `PubkyUris.parseDeckManifest` accepts, which it had to
anyway, since anyone can tag any URI.

**3. Resource tags never trend.** `/v0/tags/hot` and `/v0/tags/taggers/{label}` are
restricted to `Post|User` targets (`nexus-common/src/db/graph/queries/get.rs:614-640`) — and the
latter is unusable even for those, see point 9 — so
**deck labels — including `loopky-deck` — cannot appear in the trending row**. Only
`loopky-user`, a profile tag, can. Trending over deck tags therefore has to be aggregated
client-side from `/v0/stream/resources?tags=loopky-deck&sorting=taggers_count` — which is what
`TagRepository.trendingDeckTags` does (#26): one request, labels grouped and ranked by how many
distinct decks carry them. The stream returns each resource's *whole* label list with per-label
tagger counts, which is what makes this possible from a single call.

**4. A deck is also labelled with each language it declares.** Picking a language in the
publish flow or the deck editor adds an ordinary tag — `"spanish"` for `es-ES` — to the deck's
tag list, so `/v0/stream/resources?tags=spanish` can answer "Spanish decks" for someone with no
follow relationship to the author. Three details:

- **An ordinary label, not a reserved one.** It lives in `Deck.tags` and goes out through the same
  `syncTags` diff as any topic, which is what puts it in `trendingDeckTags` and tag browse — both
  filter the `loopky-` namespace out, on purpose. The author can drop it like any other tag; the
  manifest's `front_lang`/`back_lang` stay the source of truth for *speech*, so a dropped label
  costs discoverability, never Listen or Speak.
- **Base subtag, named not coded, plus the umbrella.** `es-ES` and `es-MX` are both `"spanish"` —
  the region picks a voice, and splitting the label by it would halve a search for Spanish decks.
  `LanguageTags` holds the subtag → English name table (an unknown subtag labels under itself
  rather than going untagged) and adds `"language"` alongside, so a browser who wants language
  decks at all does not have to guess which of seventy language labels to open first. A deck that
  has declared nothing gets neither.
- **Retyping swaps the label.** `LanguageTags.retag` drops what the previous pair contributed as
  it adds the new pair's, or a deck retyped from Spanish to French stays listed as Spanish
  forever. It runs in the ViewModel, on the pick, so the tag chips show what will be published.
- **Every path that sets a pair derives them, the headless ones included** (#225). `deck create`,
  `import`, `import --resume` and `deck edit` each go through `LanguageTags` where the apps go
  through it on the pick — see §13.7. They did not, for one release: a deck published with
  `--front-lang ja-JP` carried the pair in its manifest and no label at all, so it was invisible to
  tag browse, to `tag trending` and to every Nexus query, while the byte-identical deck published
  from a phone was not. Nothing reported it — the deck published, `--json` said ok, and the symptom
  was an empty search somewhere else entirely. Bulk `.apkg` import is the path most decks arrive
  by (#46), which made it the one where the most decks were the least discoverable.

**5. Announcement posts (#39) are how deck topics reach the global index.** A post is a `Post`
target where a manifest can only be a resource, so `DiscoveryRepository.announceDeck` writes the
deck's topics **and `loopky-deck` onto the post**, on top of the manifest tags. A deck is
therefore labelled in both graphs, each for what it can do: the post tags reach
`/v0/search/posts/by_tag/{label}`, `/v0/tags/hot` and every other app's feed; the manifest tags
are how Loopky finds its own decks and keep working when announcing is switched off. **Post
subjects route to the pubky.app namespace**, alongside profiles — a post tag under
`/pub/loopky/tags/` does reach the same handler today, but only because `sync_put_resource`
delegates `Post|User` subjects back to `sync_put`, which is an implementation detail rather than
a contract.

The post itself is a public write to the user's social feed on their behalf, which is why it sits
behind #39's per-action consent prompt and default-on switch.

Verified against staging: `/v0/search/posts/by_tag/kanjitest` and `/by_tag/loopky-deck` both
return the announcement, while the manifest's own tags still resolve from `/v0/resource/by-uri`.

Two things the post record has to get right, both silent when wrong:

- **The embed kind must be `link`, never `short`.** Nexus reads a short embed as a *repost* and
  makes the embedded URI a dependency that must already be an indexed post
  (`nexus-common/src/models/post/relationships.rs:117-121`). A deck manifest never is, so such a
  post parks in the retry queue and is never indexed.
- **The deck cover goes in the body, not in `attachments`.** pubky.app resolves a post's
  attachments strictly as pubky.app **file records** — it calls `FileController.getMetadata` on
  each URI and builds an image URL from the returned file id — so any other URI renders nothing at
  all (`PostAttachments.tsx`). What it *does* render is the first `http(s)` link in the **content**:
  it runs that through an OpenGraph probe and, when the response is an image content-type, shows
  the image inline (`GenericPreview.tsx`, `detectMediaType`). So the cover travels as a plain URL
  in the body, **ahead of** the deck's `https://loopky.app` link (see the next point but one): the
  probe takes only the first link, and the deck's own cover is a better preview than the site's
  generic card.
- **A homeserver-blob cover cannot be shown on the web at all.** Only a web (Unsplash) cover has an
  `http(s)` URL; a gallery upload has only a `pubky://` one, which the OpenGraph probe — an
  ordinary HTTP fetch — cannot follow. Showing those means giving the cover a pubky.app **blob +
  file record**, and a blob's id is Crockford-base32 of blake3 over its bytes, strictly validated
  on ingest (`PubkyAppBlob::create_id`, `HashId::validate_id`). Neither platform ships blake3, the
  FFI exposes only `create_tag_id`, and there is no Kotlin Multiplatform blake3 on Maven Central —
  so this is blocked on an FFI addition, not on a few lines of Kotlin.
- **The deck is linked as `https://loopky.app/deck/?author=…&id=…`, not as its `pubky://` URI.**
  Nothing makes `pubky://` clickable in pubky.app, so do not try: remark-gfm's autolink literals
  cover only `http(s)`, `www.` and `mailto`, and a CommonMark autolink (`<pubky://…>`) survives the
  parse only to have its `href` blanked by react-markdown 10's `defaultUrlTransform`
  (`https?|ircs?|mailto|xmpp`). The web link is clickable, Android opens it as a verified App Link
  (`/.well-known/assetlinks.json` on the landing site, `jvsena42/loopky.github.io`), and without
  the app it lands on a page there that renders the deck from its manifest beside the store link.
  The share buttons hand out the same links (`Deck.webUrl`, `PubkyLinks.profileWebUrl`), and
  `PubkyLinks.parse` reads them back, so a pasted or scanned one resolves like a `pubky://` one.
  Query parameters rather than a path because the site is static GitHub Pages, where a path route
  exists only as a `404.html` served with status 404. The `pubky://` URI stays the post's `embed`.
  iOS claims the same links as universal links: the site's `apple-app-site-association` names the
  Team ID and bundle id for `/deck` and `/profile`, and `Loopky.entitlements` carries
  `applinks:loopky.app`. A build signed by any other team is not verified and opens Safari.
- **Post ids are timestamp-derived, not content-derived.** `TimestampId::create_id` is
  Crockford-base32 of the 8 big-endian bytes of a microsecond Unix timestamp — always 13 chars —
  and `validate_id` only checks the length, the decode, and that the time is after 2024-10-01 and
  under two hours ahead. The FFI exposes no helper (`create_tag_id` only), so `PostIds` mints them
  in pure Kotlin. That is safe here in a way hand-rolling a tag id would not be: a tag id has to
  match a blake3 derivation byte for byte.

**5a. Labels are folded to one canonical form before they are written (#479).** The indexer
matches labels byte for byte, so `café`, `cafe`, `Foo Bar` and `foo_bar` are four shelves unless
every writer agrees on one. `TagLabels` (`domain/model`) is that agreement: lowercase, Latin
diacritics stripped, every run of whitespace, `_` and `-` collapsed to one `-`, then empties,
`loopky-*` and anything past 20 characters dropped, duplicates last. Five details:

- **It runs at the inputs *and* at the repository.** Both tag sheets and the Anki tag suggestions
  fold on entry so a chip shows what will be published; `DeckRepositoryImpl` folds again in
  `publish` and `updateMetadata`, because that is the one place no caller can skip — and
  `TagRepositoryImpl.putTag` folds before deriving the record id.
- **Only Latin letters lose their marks.** NFD plus "drop every combining mark" would turn Cyrillic
  `й` into `и`, Japanese `が` into `か`, and take the vowels out of Arabic and Devanagari. So the
  fold is a table of precomposed Latin letters (checked against `java.text.Normalizer` over the
  whole BMP by `TagLabelsJvmTest`, since `commonMain` has no normalizer of its own) plus the seven
  letters Unicode gives no decomposition — `ß æ œ ø đ ł ı` — and a combining mark is dropped only
  when it follows a Latin letter.
- **Emoji pass through whole, and the limit counts code points.** The fold walks UTF-16 units and
  touches only Latin letters, separators and a mark after a Latin letter, so a surrogate pair, a
  ZWJ sequence, a flag and a keycap all come out as they went in. `TagLabels.lengthOf` counts the
  way pubky-app-specs does (`chars().count()`): `String.length` counts an emoji twice, and refused
  a label of eleven emoji that the indexer accepts.
- **Reads and deletes address a label verbatim.** A record written before the fold is keyed by the
  label as it was typed, so `removeTag` and every Nexus read ask for exactly what they were handed;
  folding there would derive the id of a record that was never written.
- **A deck tagged before the fold is repaired by its next metadata write.** `updateMetadata` folds
  the list, and `syncTags` then removes the accented record as a dropped tag and writes the folded
  one. Nothing sweeps decks nobody edits. The drop is decided on the label **as a record is
  keyed**, trimmed and lowercased: an older CLI stored `Geography` in the manifest over a record
  keyed `geography`, and treating that as a dropped tag deletes the record just written.
- **Search folds its query, and asks twice when that changes it.** `searchDecks` reads the tag
  index for the folded label and, when the query as typed could itself be a label, for that too —
  the only way to a deck still tagged `café`. Matching against the sample folds both sides. A phrase
  is now a tag read as well (`spanish verbs` → `spanish-verbs`). A query that folds to nothing
  (`--`) matches no tag, since every label starts with the empty string.

The CLI refuses a reserved or over-long `--tag` (exit 9) where the apps drop one, and reports each
fold as `tags_normalized: [{from, to}]` on `deck create`, `deck edit`, `import` and their dry runs
— §13.7.

**5b. Deck requests are posts labelled `loopky` and `deck-request`.** A reader who finds no deck
for what they want to learn can ask for one from an empty Home, a search with no deck matches, a
topic with no decks and the foot of Discover — one sheet (`DeckRequestViewModel`) behind all four,
prefilled with the query or topic that came up empty. `DiscoveryRepository.postDeckRequest` writes
a `short` post (no embed, nothing attached) to the reader's `/pub/pubky.app/posts/` and labels it
with both of `DeckRequests.TAGS`, so `/v0/search/posts/by_tag/deck-request` is the list of every
request on the network — the input a deck-building automation reads. Five details:

- **The body is a localized lead, a blank line, then the request verbatim** (`DeckRequests.compose`).
  Whatever follows the first `\n\n` is the reader's own words, whatever language the lead is in.
- **Ordinary labels, not reserved ones.** A request is user content, and anyone on pubky.app can
  ask the same way; a reader of the tag treats every post under it as untrusted, like any label.
- **The labels are the delivery, so they are not best-effort** — unlike the recap's. A failed label
  deletes the post again and fails the call, so a retry writes one request rather than an
  unlabelled one nobody will find plus a second one.
- **A `pubkyauth://` link is never a request** (`SignInLinks`). Search's QR scanner is the only
  one in the app, so a reader trying to approve the Claude connector's sign-in scans its QR there;
  searched as text it found nothing, offered a request prefilled with it, and two were posted with
  the link's `secret` in them. Search now names the link and neither searches nor offers a request,
  the sheet will not prefill one, `DeckRequests.isValid` refuses one, and `postDeckRequest` refuses
  one as the layer no caller can skip.
- **Not gated by `shareOnPubky`**, for the recap's reason: it is only ever reached from "Post
  request", under a preview of the post and its tags. Guests are stopped by the sign-in prompt
  (`SignInReason.RequestDeck`) before the sheet opens.

**6. The universal path does not validate or sanitize.** Unlike the pubky.app path it checks
neither the tag id against the body nor the label's casing
(`nexus-watcher/src/events/handlers/universal_tag.rs:62`). `TagRepositoryImpl.sanitizeLabel`
is therefore load-bearing for deck tags — drop it and labels fragment by case.

**7. Before #40, deck tags were written to `/pub/pubky.app/tags/` and silently dropped.** If
old decks are missing from the indexer, that is why, not indexer lag.

**8. Two similar hashes, different encodings.** Tag id =
Crockford-base32(blake3(`"{uri}:{label}"`)[..16]), 26 chars, from the FFI. Nexus
`resource_id` = lowercase-hex(blake3(normalized_uri)[..16]), 32 chars. Easy to confuse.

**9. `/v0/tags/taggers/{label}` is "taggers of a *hot* tag", and is not usable for a directory —
ever.** This entry previously read "only surfaces labels with real traction", which was wrong in
the way that matters: it described a *not yet*, and the answer never arrives (#134).

Without a `user_id`, that endpoint does not touch the graph. It loads the hot-tags Redis cache
(`HOT_TAGS_CACHE_PREFIX`, key `POST_HOT_TAGS/Taggers/{timeframe}`), does a plain
`taggers_hash_map.get(label)`, and returns `Ok(None)` → `[]` on a miss
(`nexus-common/src/models/tag/global.rs:96-135`). The map only ever holds labels that made the hot
list, so the 200 + empty array is indistinguishable from "nobody has used this label". Measured on
prod: the `tagged_type=User` hot list bottoms out at **66 tagged users**, `loopky-user` has 2, and
`bitkit-user` (3) reads empty too — every app-directory label hits this, and the threshold rises as
the network grows. The reach-scoped branch (`?user_id=…&reach=…`) does hit the graph but is
hardcoded to `MATCH (reach)-[tag:TAGGED]->(tagged:Post)`
(`nexus-common/src/db/graph/queries/get.rs:549`), so it cannot see a profile tag at any count.
Both branches are dead ends for a profile-tag directory, for different reasons; filed upstream as
pubky/pubky-nexus#1036. `/v0/stream/users` is no help either — it has no tag filter at all.

**What replaces it.** `/v0/search/users/by_tags?tags=loopky-user` (pubky/pubky-nexus#1030) *is* the
graph query, and returns the whole directory. It is **live on staging and 404s on prod**, which
reports the same version string on both — prod is on commit `e6fc8616` (2026-07-16), staging
`958121ea` (2026-08-22). So `DiscoveryRepository.loopkyUsers` unions three sources and verifies
every candidate with `/v0/user/{id}/taggers/loopky-user`, which has always worked:

1. `TagRepository.usersTagged` → `by_tags`. **Throws on failure** where the other tag reads return
   empty, so the caller can tell "this indexer has no such query" from "no Loopky users" — that
   confusion is the whole bug. Contributes nothing on prod today, and fixes prod without a Loopky
   release the day it redeploys.
2. Deck owners, off the `loopky-deck` resource stream global browse already reads — the author is
   the manifest URI's owner, so this costs no extra parse.
3. Announcement post authors, off `/v0/search/posts/by_tag/loopky-deck` — a `post_key` is
   `{author}:{post_id}`, so the authors fall out of the index with no post fetched.

2 and 3 recovered 2 of 2 real prod accounts against 0 of 2 before. They stay after prod redeploys:
they reach a published author whose profile self-tag never made it, and 1 reaches an account that
has never published — which neither 2 nor 3 can. **Known ceiling:** a user who self-tagged but has
published nothing stays invisible on an indexer without `by_tags`. Nothing client-side reaches
them; that needs the deploy, or Loopky's own index (#58).

Note the label *is* discoverable by prefix search (`/v0/search/tags/by_prefix/loopky` returns it) —
it was never the index that was missing it.

---

### 7.8 Homegate (getting an account in the first place)

A homeserver running `signup_mode = token_required` — which is what Synonym's does — will not
create an account without a **signup token**. Loopky obtains one through **Homegate**
(`data/homegate/HomegateClient`): SMS verification, a small Lightning payment, or a hand-issued
invite code. All three end in a `SignupGrant`.

Three things about this are load-bearing:

**The token and the homeserver are one value.** A token is only redeemable on the homeserver
whose Homegate issued it, and it is **single-use with no expiry** — so spending one on the wrong
server does not fail temporarily, it destroys something the user paid for. `PubkyEnvironment`
pairs the gate URL with its homeserver so the two cannot be configured apart, and `PendingSignup`
carries the homeserver alongside the token so a mid-flow environment change cannot misdirect a
token that already exists. The environment's `defaultHomeserver` is a fallback for the invite-code
path only, which makes no Homegate call; whenever Homegate answers, its `homeserverPubky` wins.

**The token is persisted the moment it exists.** `SignupTokenStore` writes it inside the same
suspend call that received it — before any UI sees it — because by then the user has already spent
an SMS attempt or paid sats. It lives in the **secrets** vault, not the session one: a token is
spent before there is a session and must survive signing out.

**Loopky redeems the token itself, and that is the only path.**
`IdentityRepository.createLocalAccount` mints a key inside the FFI and calls
`signUp(secretKey, homeserver, token)` directly, so the token is redeemed here and Loopky holds the
key (`LocalKeyStore`, §7.5). **This overturns the invariant this section used to state** — "Loopky
never holds a secret key" no longer describes signup at all. It was always a design choice rather
than an FFI limit: `sign_up` has taken a secret key all along.

Signup is therefore one screen deep: the human check (`SignupStartViewModel` + the three method
screens `PhoneVerificationViewModel`, `LightningVerificationViewModel`, `InviteCodeViewModel`) and
one terminal step, `LocalSignupViewModel`. **Nothing has to be installed to get through it**, and
nothing is gated on Pubky Ring.

**Pubky Ring is offered after the account exists, not before it.** #147 briefly ran a Ring-redeems
path beside the local one, selected by a nav argument. It is gone: it put a Ring install gate in
front of the only way into the app. Ring is now reached from the **backup menu**
(`BackupRingViewModel`), where it is a *second copy* of a key that already exists rather than a
prerequisite to satisfy. `beginSignUp` and `asSignupUrl` survive unused for the same reason — see
`IdentityRepository.beginSignUp`.

**Signup ends at home, and the backup menu is not part of it.** `LocalSignupViewModel` and
`UnregisteredKeyViewModel` both emit `NavigateHome`; the backup flow is reached only from the
Profile card above sign-out (`ProfileUiState.needsBackup`) and the Settings row. The key really is
only on this device at that moment, and a screen saying so was the obvious answer — but it is a
wall between finishing signup and seeing the app, in front of a user who has not yet been given a
reason to care about a key. What actually protects the key is downstream and unchanged: the nag
persists until a method is done, and the sign-out guard refuses to erase an un-backed-up identity
without an explicit choice (`settings_signout_unbacked_title`). Two consequences. `BackupStartRoute`
is now always pushed onto something, so its `onDone` is a plain pop rather than a branch on
`previousBackStackEntry`. And on iOS backup left `IdentityRoute` entirely — it is a signed-in
surface, so `BackupFlowView` carries its own private route enum and the signed-out path no longer
has backup legs.

**That offer is a backup, not a custody transfer, and the distinction is load-bearing.**
`ringExportUrl` builds a `pubkyring://` import link and `onExportConfirmed` records
`BackupMethod.PubkyRing`; the key stays in `LocalKeyStore` and custody stays `KeyCustody.Loopky`,
which is what `backup_ring_subtitle` tells the user ("Loopky keeps its own copy, and your recovery
phrase still works"). What it buys over a written phrase is a live copy in an app the user can
sign other Pubky apps in with. Calling it a custody change would describe the Ring-custody option
this section just removed — nothing anywhere in the app moves a key *out* of Loopky. If the Ring
redemption path is ever wanted back, it belongs behind that offer, not in front of Homegate.

`platform/PubkyRingPresence` survives for those callers: a Koin-bound platform interface (like
`BackgroundTasks`) that owns the install URL, since that differs per platform. It probes
`pubkyauth://signin`, which makes it dependent on two pieces of manifest configuration that report
"not installed" on *every* device when missing: the Android `<queries>` entry for the `pubkyauth`
scheme, and `pubkyauth` in the iOS `LSApplicationQueriesSchemes`. **`canImportKey()` is a second,
separate probe** against `pubkyring://` — Ring registers both schemes, a device can answer yes to
one and no to the other, and each needs its own manifest entry. Answering the export screen's
question with the auth probe would report Ring missing on a device that has it.

Two consequences worth knowing before touching this:

- **Retrying is safe and is the intended recovery.** `LocalSignupViewModel.onRetryClick` re-reads
  the *stored* token rather than asking Homegate for another; going back to Homegate would charge
  the user twice for something they already hold.
- **A session coming back does not prove the token was spent on the right key.** The repository
  asserts the pubky that comes back **is the key it registered**, and a mismatch is a failure to
  surface rather than a session to keep. Only then is the token cleared.
- **The key is stored before it is registered.** If `signUp` fails half way, the key is still
  there, so a retry registers the *same* pubky. If the account was already created by then, the
  homeserver answers 409 and `registerKey` signs in to it instead, publishing the homeserver record
  first when there is none. Minting again on retry is precisely the Pubky Ring
  behaviour (`signupAction.ts` reuses a key only when the signup token matches) that strands a
  user's first identity — and `registerHeldKey` exists so the adopt-a-held-key path never mints at
  all.

### 7.9 Reports, and hiding what a followee reported

App Store guideline 1.2 needs a way to report objectionable content and block abusive users (#577).
Loopky runs no backend, so a report goes to **pubky.app's** `POST /api/report` — unauthenticated,
`{pubky, name, postUrl, issueType, reason}`, every field non-blank, reason ≤1000 characters — which
files it as a Chatwoot conversation in the Reports inbox pubky.app's moderators already triage.
`ReportClient` posts it to the build's `PubkyEnvironment.webBaseUrl`; `staging.pubky.app` is behind
HTTP basic auth, so a staging send answers 401 and only production builds can file one.

- **`postUrl`** is pubky.app's own profile URL for a profile (what its moderators open) and the
  deck's `loopky.app/deck/` link for a deck. The **reason** opens with a line naming the subject by
  its `pubky://` path — the path the homeserver admin API's `DELETE /webdav/{path}` and
  `POST /users/{pubkey}/disable` act on — then the reader's details (≤700 characters).
- **Then a tag, then a block.** The reporter writes `loopky-reported` on the reported
  `profile.json` (a profile subject, so `/pub/pubky.app/tags/`, §7.7) and the mute record. Both are
  best-effort after the report: the call fails only when the report did not arrive, and a block
  that failed comes back as `ReportOutcome.blocked = false` so the screen says so instead of
  closing.
- **Friend reports.** `FriendReports` asks Nexus for every profile tagged `loopky-reported`
  (`/v0/search/users/by_tags`) and keeps those whose taggers (`/v0/user/{id}/taggers/{label}`)
  include someone the reader follows. Discovery reads leave them out like blocks; a profile or deck
  reached by a link opens to a notice with Show anyway. Every failure hides nobody. The tag is
  public, so anyone can see who reported whom — the sheet says the report adds one.
- **pubky.app's moderation bot.** pubky-moderation sends `pubky.app` content (profiles, posts) to
  Checkstep and, on a verdict, has its bot tag the judged file with a violation label
  (`hatespeech`, `harassement`, `terrorism`, `violence`, `illegal_activities`,
  `il_adult_nu_sex_act`, `nudity`) under the bot's own `/pub/pubky.app/tags/`. A tagged profile is
  indexed like any profile tag, so `ModeratorFlags` hides an account whose label lists the bot
  (`PubkyEnvironment.moderationBotPubky`, from pubky.app's runtime `moderationId`) among its
  taggers — for every reader, guests included. **Decks are not covered**: the service also scans
  every non-`pubky.app` file on the homeservers it watches, Loopky's chunks and media included, but
  the bot tags the offending *file* under `pubky.app/tags/`, a subject Nexus refuses to index
  (§7.7), so Loopky cannot see it. Deletions and bans still reach Loopky, through the admin API.

### 7.10 Loopky as a signer

An account created or restored in Loopky holds its key here (§7.5), so Loopky approves other apps'
`pubkyauth://` sign-ins itself, the way Pubky Ring does: the `loopky` CLI's login, the Claude
connector's page, pubky.app. `SignerRepository` is the whole surface; Settings → Sessions
(`SessionsViewModel`) is the one screen.

- **Reading.** A link is parsed by the FFI's `parse_auth_url`, never in Kotlin, so the capabilities
  shown are the ones `auth` signs. Only `signin_grant` is approved. Refused before anything is
  shown: signup links (Loopky creates no accounts for others), legacy `pubkyauth:///?` links (they
  yield a cookie session that `list_grants` never shows, so it could not be revoked here), and a
  request for `/` or `/pub/` (the whole account, or every app's data), and any permission but `r`/`w`: `e` hands the requester encryption keys derived from the identity secret, which no revoke takes back and the sheet could not show. The `cid` is the requester's
  own choice of name, so control and bidi characters are stripped and the copy calls it a claim.
- **Approving.** `approve` re-reads the link and requires the held key to be registered and to be
  the signed-in account's. The ViewModel binds Approve to the link on screen and drops a second link
  while a sheet is open, so a link arriving mid-review cannot take the tap. Callbacks in the link
  (`x-success` …) are not followed.
- **Grants.** `list_grants`/`revoke_grant` need a root session, which is what a held key signs in
  with; a Ring session is scoped and would get a 403, which is why the screen is offered only with a
  held key. This device's own grant is found by revalidating (the stored `Session` keeps no
  `grant_id`) and is never revocable from the list: that is sign-out. A failed lookup fails both
  calls rather than leaving the row unprotected.
- **Android** answers the scheme through `.MainActivityPubkyAuth`, an activity-alias disabled in the
  manifest and switched by `PubkyAuthHandler` from `SignerRepository.canApprove`, so a Ring user's
  links keep going to Ring. It filters only host `signin_grant`, `Intent.signInLink` checks the same,
  and the link is dropped from the intent once read so a relaunch from recents cannot replay it.
  `AndroidPubkyRingPresence` ignores Loopky's own handler, or a device with no Ring would report
  Ring installed whenever the alias is on.
- **Search** recognises a pasted link and, with a key held, offers Approve in Loopky: the link goes
  through `SignInInbox`, an in-memory hand-off taken once, to `SessionsViewModel`. Without a key
  the row offers Pubky Ring, as before.
- **iOS** does not claim `pubkyauth`. A scheme cannot be switched on with the key, and iOS picks
  arbitrarily between apps claiming one, so a static claim would take Ring users' links. Scan
  (`QrScannerSheet`) and `PasteButton` are the way in, as in Bitkit.

Nothing records what was approved: the homeserver's grant list is the record, which is also why the
adoption dashboard cannot count sign-ins Loopky approved.

### 7.11 The Community tab

A forum for discussing what people learn, built from ordinary pubky.app posts so it is also
readable, and writable, from pubky.app. `CommunityRepository` is the whole surface; the feed,
a thread and the composer are three ViewModels in `presentation/community/`. Signed-in only: the
tab is hidden for guests, and every write needs a session.

- **Membership.** A post belongs to the Community when **its author** labelled it
  `loopky-community` (`ReservedTags.COMMUNITY`, so nobody can type it in a tag field). Nexus
  lists any post anyone labelled, so the stream is filtered: the author must be among the label's
  taggers, and a label with more taggers than the stream lists is asked about with
  `/post/{a}/{id}/taggers/loopky-community`. A stranger labelling someone's post does not put it in
  the feed. Deck requests and deck announcements carry the label from this release on; older ones
  are not back-filled.
- **Filters.** `/v0/stream/posts` with `tags=loopky-community` and `source=all`,
  `source=following&observer_id=me` (everyone the reader follows, never their own posts; not `source=friends`, which needs the follow returned) or
  `source=author&author_id=me`. A topic chip narrows the feed: Nexus ORs `tags`, so the AND is
  done here, reading up to four windows of 30 to fill a page. The chips are Discover's topics
  (`trendingDeckTags`) plus labels on loaded posts. The cursor is the last post's `indexed_at - 1`;
  an empty read ends the feed.
- **Hidden accounts.** The same three lists discovery uses: blocks (`BlockedAccounts`), pubky.app's
  moderation bot (`ModeratorFlags`) and followee reports (`FriendReports`), now Koin singles shared
  with `DiscoveryRepositoryImpl`. Nexus applies none of them.
- **Kinds.** Read from the author's own labels: both request labels make a deck request, `loopky-deck`
  an announcement, anything else a discussion. Reserved and request labels are badges, never chips.
- **Truncated labels.** A stream entry carries only a post's top five labels (highest score first,
  ties in reverse alphabetical order) and no parameter widens it. A post with five topics loses
  `loopky-community` from the list, and anyone can push the author's labels out by adding five of
  their own. So a reserved label missing from a list that `counts.unique_tags` says was cut is asked
  about, like a crowded label; reading the list as complete would drop the post from the feed, or turn
  a request into a discussion. A labelled **reply** is left out of the feed.
- **Writes.** `SocialPosts` writes a short post in whichever layout the account is on (§7.7, #616):
  `posts/{id}` in v0, `posts/{id}/{editId}.json` in v1, where an edit is a new version above the
  head and a delete removes every version. An announcement is never edited: the edit writes a plain
  short post and would drop its deck embed. Deleting a deck looks up the author's own announcements of
  it in the indexer (`announcementsOf`) and asks whether to delete them too, since they link to
  nothing from then on; a lookup that fails or takes over five seconds asks nothing. A new post's community label is written with
  `putReservedTag`; if it fails the post is deleted again, as a deck request is. Topics (at most
  five, folded by `TagLabels`) are best-effort. A reply is never labelled. Text is capped at
  2,000 characters and refuses a sign-in link.
- **Threads.** The root by `/v0/post`, then `source=post_replies` ascending, three levels deep like
  pubky.app; a reply at the third level with replies of its own links to a thread of its own. A
  deleted reply that still has replies stays as a placeholder. The user's writes are applied from
  `CommunityRepository.changes` at once, because the indexer takes seconds to see them; a deleted
  reply carries its parent, so the parent's reply count drops with it.
- **Deck links** in a post's text (`loopky.app/deck/?author=…&id=…` or `pubky://…/pub/loopky/decks/…`)
  are drawn as deck cards (`CommunityText`). pubky.app's `embed` is not used.
  A manifest that answers 404 draws the card as "This deck was deleted", with no tap; any other
  failure leaves the card opening the link, since it says nothing about the deck.
- **Answering a request.** "Make this deck" opens the Anki + AI import with the request's URI. It
  travels on the import draft (`ImportRepository.answerRequest`) and nowhere else: a new parse or
  `clear()` drops it, so no other publish can reply to it. When the undo window ends,
  `PublishDeckViewModel` previews the reply (a localized line and the deck's link) before posting
  it, then offers the usual announcement. A thread can also answer with one of the reader's own
  decks, for one made outside the app. Only a request the author put in the Community is answered.
- **Blocked authors.** A thread whose root is by a hidden account fails with
  `HiddenAccountException` and shows only the blocked notice, as a profile or deck reached by a link
  does. A block made from any community screen (a report blocks) goes through
  `CommunityRepository.accountBlocked`, so every open feed and thread drops that author at once,
  and a thread whose root they wrote turns into the notice.
- **Authors.** Tapping one opens their Loopky profile when they labelled their own profile
  `loopky-user`; otherwise the reader is asked whether to open pubky.app. A failed check offers
  nothing.
- **Reports** reuse §7.9 with a `ReportSubject.OfPost`, which links pubky.app's post page and
  blocks the author.
- **Saved feed.** The first visit writes the Community as a pubky.app saved feed, so it shows in
  pubky.app too. Its id is the spec's content hash, through the FFI's `createTagId` (blake3 of the
  input, which is split at its first colon and joined back): `/pub/pubky.app/feeds/{id}` in v0,
  the private `/priv/social/v1/feeds/{id}.json` in v1. `CommunityFeedRecordJvmTest` pins both ids
  against blake3 computed outside the app.
- **Delete account and migration.** A community post (short, no embed, the author's
  `loopky-community` label) and the community feed record count as Loopky's in
  `LoopkyPubkyAppRecords`; any other feed is another app's. Delete account removes them in step 4,
  with deck requests, whether or not the pubky.app delete was asked for — including one written in
  pubky.app, which carries the same label and cannot be told apart. The migrator moves the feed to its v1
  private path. **Known gap:** a reply, or a label on someone else's post, carries nothing that
  says Loopky wrote it, so an account that replied or tagged in the Community reads as Direct and is
  no longer offered the pubky.app delete or Loopky's own migration.

## 8. Data model & persistence

### 8.0 Homeserver layout (canonical)

Published decks live under the author's pubky as a manifest, a set of **card chunk** records, and media blobs. The homeserver is the source of truth; an in-memory per-session cache fronts it (see §8.3). There is no persistent cache (§8.1).

Cards are batched rather than stored one record per card, and the manifest carries no card index. See §8.4 for why, and for the numbers that forced it.

**Path layout:**

```
/pub/loopky/decks/{deckId}/manifest.json      — deck metadata + chunk table
/pub/loopky/decks/{deckId}/cards/{n}.json     — up to CHUNK_SIZE cards per record
/pub/loopky/decks/{deckId}/media/{sha256}.{ext}
/pub/loopky/srs/{authorPubky}/{deckId}/{n}.json        — your review state, chunked (see §8.3)
/pub/loopky/subscriptions/{authorPubky}/{deckId}.json  — a deck you follow (see below)
/pub/loopky/settings.json                              — your study settings (see §8.6)
```

- `{deckId}` and `{cardId}` are UUIDv4, generated client-side.
- `{n}` is the chunk ordinal, `0`-based. It starts sequential, but **compaction leaves gaps** (§8.4) — anything walking the table must read `chunks[].n`, never `0 until chunks.size`.
- SRS records live **outside** `/decks/` and are keyed by the deck's author: your review state for someone else's deck was never the owner's data. Author-scoping also stops two authors whose decks share a `deckId` colliding in your `srs/` tree. Chunked for the same reason cards are: one record per card made a studied 20k-card deck ~40,000 records. Written by `PubkyPaths.srsChunk` (#43 §2).
- Subscriptions live on the **follower's** homeserver, author-keyed for the same reason SRS is. A record's *existence* means "I follow this deck"; see the schema below.
- `{sha256}` is the hex digest of the blob; acts as a content address and enables per-deck dedupe.
- `.ext` is informational; MIME is carried in the card's media ref.

**Social records and the epoch rule (#616).** Profile, follows, blocks, posts and tags are not
Loopky's; they sit in the shared social layout, and which one depends on the user:

| Record | `v0` (pubky-app-specs 0.x) | `v1` (pubky-social-specs 1.x) |
|---|---|---|
| profile | `/pub/pubky.app/profile.json` | `/pub/social/v1/profile.json` |
| follow | `/pub/pubky.app/follows/{pubky}` | `/pub/social/v1/follows/{pubky}.json` |
| block (mute) | `/pub/pubky.app/mutes/{pubky}` | `/priv/social/v1/mutes/{pubky}.json`, private |
| post | `/pub/pubky.app/posts/{id}` | `/pub/social/v1/posts/{id}/{id}.json`, referenced as `posts/{id}` |
| tag | `/pub/pubky.app/tags/{id}` | `/pub/social/v1/tags/{id}.json` |

A user is `v1` once `/pub/social/v1/profile.json` exists on their homeserver: Nexus flips them when
it handles that write and ignores their `pubky.app` writes from then on, handling one homeserver's
events in order. `SocialEpochs` reads that file, not Nexus's `epoch` field, which can lag; `v1` is
kept for good and `v0` re-read after five minutes. `SocialLayout` holds both path sets. A `v1` post's
`embed` is the URI string and its short kind is `note` (`SocialPostDto`).

**Loopky moves its own accounts (#616).** pubky.app migrates the accounts that use it, with
`pubky-social-migrator`. An account only Loopky wrote to (`PubkyAppFootprint.LoopkyOnly`, or Empty)
is nobody else's to move, so `SocialMigrator` copies it the way that migrator would: same post ids,
`pubky.app` references rewritten to their v1 spelling, tag ids derived again from the rewritten
subject, mutes moved under `/priv/`, records the v1 reader refuses skipped, the v0 tree left in
place. It runs in the background on every session load and sign-in, and a profile edit goes through
it, which is how a new account starts in `v1`. Six things not to undo:

- It waits for production Nexus: `NexusClient.servesSocialV1` asks `/v1/info`, which #1129 added
  (200 on staging, 404 on production today). No flag to flip at release.
- `profile.json` is written **last**, because that write is the flip; Nexus ignores every `social/v1`
  record written before it. An interrupted run changed nothing indexed, and the next one deletes the
  copies whose source has gone since and writes only what is missing. Neither migrator overwrites a
  file the other wrote. A profile v1 refuses (a name outside 3–50 characters, a bio over 160) is
  never the flip.
- `/priv/social/v1/_migrated.json` follows the flip, in the reference's shape. pubky.app's sign-in
  reads it to know the account is done; without it, its migrator would copy back from the v0 tree
  everything the user removed since. A launch that finds it missing on a flipped Loopky account
  writes it. Delete account removes it with the profiles.
- Every social write runs inside `SocialEpochs.writing`, which holds its layout until the write is
  done; the copy and the flip run inside `SocialEpochs.exclusive`, which waits for those writes and
  keeps new ones out, and so does the social half of Delete account. Reads never wait. A write
  whose cached answer is `v0` asks again, since another device may have flipped the account.
- The tree is read and planned outside the hold, then read again inside it before the copy and
  before the flip, so a write that landed in between, or another device's, is not left behind.
- It needs a session holding `/pub/social/v1/` and `/priv/social/v1/` (#621). An older Ring session
  is left in `v0` until the user signs in again. The FFI's `put_with_session` refuses `/priv/`
  URLs, so private records go through `session_put_bytes` and `session_delete`.

**`manifest.json`:**

```json
{
  "schema_version": 1,
  "deck_id": "uuid",
  "author_pubky": "pk:...",
  "title": "Spanish A1",
  "description": "Greetings and basics",
  "cover_image_ref": { "path": "media/abc123.jpg", "mime": "image/jpeg", "sha256": "abc123" },
  "tags": ["spanish", "a1"],
  "created_at": 1739000000000,
  "updated_at": 1739000500000,
  "listen_enabled": true,
  "speak_enabled": true,
  "type_enabled": false,
  "speech_both_sides": false,
  "front_lang": "en-US",
  "back_lang": "es-ES",
  "card_count": 20000,
  "chunks": [
    { "n": 0, "count": 100, "updated_at": 1739000100000 },
    { "n": 1, "count": 100, "updated_at": 1739000200000 }
  ],
  "source": {
    "kind": "clone",
    "uri": "pubky://pk:other/pub/loopky/decks/uuid/manifest.json",
    "origin_id": null,
    "imported_at": 1739000000000
  }
}
```

- **There is no card index.** Membership is the union of the chunks. The manifest is bounded: a 20k-card deck's manifest is ~3 KB, against ~1.46 MB when it listed every card.
- `card_count` is denormalized so a deck tile renders from the manifest alone — it used to be `cardIndex.size`, which meant downloading 20,000 entries to draw one tile.
- `chunks[].updated_at` is the sync unit. A follower diffs it against their cache and re-fetches only the chunks that moved: one chunk GET when the owner edits one card, rather than re-reading a full index.
- `source` records provenance — one block rather than a field per origin, so clone / import / the AI-OCR-URL sources in spec §14 don't each churn the schema. `kind` is `original` | `clone` | `import`. Absent on decks written before it existed.
- Study order is **not** manifest position; it is the card's own `ord` (see below).
- Manifest `updated_at` bumps on any deck-metadata change or any card add/remove/reorder.
- `reorder_pending` is true from a whole-deck reorder's first write to its last (§8.4, #449). Additive and defaulted false — schema stays `1`. A reader ignores it; the next reorder reads it to know it is finishing someone's interrupted run.
- `media_rehost_cursor` / `media_rehosted` track the deferred media re-host (#53) and are meaningless unless `source.kind` is `clone`. Additive — schema stays `1`, and a manifest written before they existed decodes to `0` / `false`, so an older clone is simply swept once. See §8.0's clone paragraph for why the cursor is load-bearing.
- `listen_enabled` / `speak_enabled` are deck-level study opt-ins (TTS playback of the back / pronunciation practice). Both default `true`; manifests written before these fields existed decode to `true`. Additive — schema stays `1`.
- `type_enabled` is the third study opt-in (#115): the reader types the answer instead of reading it off the flipped card. Additive, schema stays `1`, and it departs from its two neighbours in both directions on purpose. It defaults **`false`**, and a manifest written before the field decodes `false` too — that manifest says nothing about whether its author wanted the mode, and off is the reading that cannot surprise anyone studying it. And it is **not** gated on the language pair below: a string comparison has no engine to substitute a locale into, so requiring a declared pair would withhold the one assisted mode from exactly the decks — every import predating the pair — that have no other. The flip is not blocked either; the card turns as it always has, and the input simply occupies the back where the answer will go. Matching lives in `AnswerMatcher` (`domain/model/`), which typing reads at `AnswerStrictness.Strict` — accents count, since typing them is the point — while `SpeakMatcher` is its `Lenient` view, because a recognizer never had accents to get wrong. Only a **correct** Check reveals the back: a wrong or near-miss answer reports itself and leaves the reader answering with their text still in the field, so one typo does not cost the card, and `TypePhase.Answering` carries the rejected attempt (`TypeMiss`) rather than there being a phase for it. Give up is the escape. Neither the match outcome nor Give up ever chooses an SRS grade.
- `speech_both_sides` decides where Listen and Speak appear (#595). Off, they appear only once the card is flipped and its answer is legible; on, the prompt face carries them too. Additive, schema stays `1`, and a manifest written before the field decodes `false`, so every existing deck lost its front-face buttons when it shipped. On the prompt the two features read or grade the question before the reader has tried to recall the answer, and Speak there transcribes with the prompt's language model what the reader meant to say in the answer's. "Prompt" is the face shown before the flip (`promptSide`), so on a reversed presentation it is the card's back. A masked typing answer carries neither, on or off. The gate is `StudySessionViewModel.speechOnFacingSide` behind `onSpeak`/`onSpeakTest`, and `Reviewing.showsListen`/`showsSpeak` for the screens. Inert without `listen_enabled` or `speak_enabled`, and so behind the language pair below too.
- **`front_lang` / `back_lang` are what make the two *speech* opt-ins mean anything, and a deck without them offers neither feature** (typing is unaffected — see `type_enabled` above). BCP-47 tags for the language of each card side. The OS speech engines — Android `TextToSpeech` / `SpeechRecognizer`, iOS `AVSpeechSynthesizer` — fall back to the **reader's** device locale when handed no language, so an undeclared Spanish deck is read aloud with English phonetics on an English phone and the spoken reply is transcribed by an English model. That is a wrong answer dressed as a working feature, which is why `Deck.speechReady` gates the buttons rather than any locale being guessed. Absent on manifests written before the pair existed, and additive — schema stays `1` — so those decks simply go quiet until their author sets a pair in the deck editor. Both sides are required, because Listen reads whichever side is facing the user and the two are routinely different languages.
- A media ref (`cover_image_ref`, `image_ref`, `audio_ref`) may instead carry a `"url"` field for a **web image** (e.g. an Unsplash photo). When `url` is set, `path`/`sha256` are empty (`""`) and no blob is stored on the homeserver; the client loads the remote URL directly.
- **A `url` ref does not have to come from Unsplash.** The image sheet's one text field is both the search box and the address box: `ImageLink.parse` (`domain/model/`) decides which, and text carrying an `http(s)` scheme becomes a remote ref exactly like a grid pick. Three things that path gets right and a reimplementation would not:

  1. **Done is gated on the preview loading**, where a grid photo needs only to be highlighted. The preview loads through the same Coil stack that will later draw the card, so a copied *page* address — the usual mistake, since that is what "copy link" gives you on a results page — is refused here instead of being saved as a card face that can never render. A host that refuses to serve the app fails here too, and that is the same answer.
  2. **A Google Images result address is unwrapped.** "Copy image address" on a result often hands over `google.com/imgres?imgurl=<the image>&…`, which is a viewer page. `imgurl` is unwrapped and percent-decoded — except escapes standing for a space or a control character, which stay spelled as escapes, because `%20` decoded is a string that is no longer a URL. Only `imgurl` is unwrapped: a generic `url=` would misread an image proxy's own address.
  3. **A `data:` URI is decoded and uploaded as a blob**, not stored as a ref. Thumbnails on a results page are routinely inline, and a `data:` URI in a manifest is an image nobody else can fetch.

  The **Paste** button beside "From gallery" is how a copied *address* reaches the field. **An image copied as bytes — Chrome's "Copy image" — is identified and refused without the provider being touched**, and that restraint is load-bearing rather than fussy: a clip from another app is a handle to *its* content provider, so `getType`, `openInputStream` and `coerceToText` are each IPC into a process that may do arbitrary work to answer. `coerceToText` is the trap — on a `content:` uri it does not format the uri, it opens and reads the stream — and calling it on a Chrome image clip on the main thread froze the app outright. Only `ClipDescription` and the item's uri are consulted, both local metadata that arrived with the clip; the read is off the main thread and time-bounded regardless, because `primaryClip` is itself a binder call. Taking those bytes is issue #168, and whatever does it must keep every provider call off the main thread and must not fall back to reading the clip as text.

  The clipboard is read only on that button press, never speculatively — from Android 12 it raises the system's "pasted from clipboard" toast, which is the right disclosure for a press and wrong for anything else.

  The Unsplash credit line is hidden while a link preview is up: crediting a photographer under someone's pasted address attributes an image that is not theirs.
- **Unsplash licensing.** Their API guidelines are licensing terms, and breaching them costs API access. Loading the remote `url` rather than re-hosting the bytes satisfies the hotlinking rule; the image picker credits the photographer on every grid cell and links both them and unsplash.com with `?utm_source=loopky&utm_medium=referral`; and `UnsplashClient.trackDownload` pings `links.download_location` when a pick is committed. **Known gap:** a media ref carries no attribution fields, so a published deck cover or card face displays its Unsplash photo uncredited. Closing that means adding `author_name` / `author_url` to `MediaRefDto` (additive, schema stays `1` — `ignoreUnknownKeys` keeps older manifests readable) and rendering a credit wherever a remote image is shown.
- **The Unsplash access key is the user's, not the build's.** `UnsplashKeyStore` (`data/storage/`, KVault → Android Keystore / iOS Keychain, under its own `loopky.secrets` service so signing out cannot clear it) holds a key the user enters in Settings; `BuildConfig.UNSPLASH_ACCESS_KEY_OBF` — XOR+Base64 obfuscated, unwrapped by `data/unsplash/UnsplashKeyObfuscation.kt`, which raises the cost of scraping it from the APK without pretending to be a secret — is only a fallback behind it. `UnsplashClient` resolves the key per call rather than capturing it at construction, and `isConfigured` is a `Flow` so a key saved in Settings reaches an image sheet that is already open.

  **Neither key is ever displayed.** The built-in one is only admitted to exist ("Using Loopky's shared key"); a user's own comes back as `maskedKeySuffix` — four characters, never more. The draft key is a parameter to `SettingsViewModel.onSaveUnsplashKey`, deliberately *not* a `SettingsUiState` field, so it cannot survive in a `StateFlow` or a state dump. The key stays in the `Authorization` header and must never move to a `client_id=` query param: URLs land in `HttpError` messages and logcat. Settings calls `SecureScreen()`, which sets `FLAG_SECURE` on release builds only.

  Failures are typed as `UnsplashError` — `MissingKey`, `InvalidKey` (401), `RateLimited` (403), `Unavailable` — rather than a message string, because the first three are fixed by changing the key and the image sheet offers a route to the field for exactly those. `UnsplashException`'s message is the error name and nothing else; it used to be the full request URL, rendered verbatim to the user.

**`cards/{n}.json`:**

```json
{
  "schema_version": 1,
  "deck_id": "uuid",
  "chunk": 0,
  "cards": [ /* CardDto, up to CHUNK_SIZE of them */ ]
}
```

Each entry in `cards[]`:

```json
{
  "schema_version": 1,
  "id": "uuid-1",
  "deck_id": "uuid",
  "updated_at": 1739000100000,
  "ord": 3000,
  "front": {
    "text": "hola",
    "image_ref": null,
    "audio_ref": { "path": "media/deadbeef.m4a", "mime": "audio/mp4", "sha256": "deadbeef", "duration_ms": 820 }
  },
  "back": {
    "text": "hello",
    "image_ref": { "path": "media/cafef00d.jpg", "mime": "image/jpeg", "sha256": "cafef00d", "width": 512, "height": 512 },
    "audio_ref": null
  }
}
```

- `ord` is the study order, sparse with a stride of 1000 (`ORD_STRIDE`). A card inserted between two neighbours takes the midpoint, so an insert rewrites one chunk instead of renumbering every following card — which, chunked, would mean rewriting every chunk in the deck. `ordBetween` returns null when two neighbours are adjacent and the caller must renumber.
- **Chunk assignment is sequential-append**: a new card goes to the last chunk with room, tracked by `count`. Hash-partitioning on card id would be stable under every mutation but would produce CHUNK_SIZE-many near-empty records for a 50-card deck. A delete leaves the chunk short; **holes are tolerated deliberately** — closing one would mean rewriting every following chunk. They are folded away off the critical path by `compactDeck` (§8.4).
- `CHUNK_SIZE` (100) is the single knob for the storage/write trade-off, and readers derive the chunk count from the manifest rather than assuming it, so it can be retuned with no migration. It is deliberately conservative: **the homeserver's per-record ceiling is undocumented** and has not been measured.
- A side must have at least one populated field; enforced in `DeckRepository.publish()`.
- **Cards carry no tags.** Tags are deck-level and live in `manifest.json`; there is no per-card tag field and no plan for one in v1 (spec §8).
- Media refs are relative to the deck path and resolved against `/pub/loopky/decks/{deckId}/`.

**`subscriptions/{authorPubky}/{deckId}.json`** — following someone else's deck (#33):

```json
{
  "schema_version": 1,
  "deck_uri": "pubky://pk:other/pub/loopky/decks/uuid/manifest.json",
  "author_pubky": "pk:other",
  "deck_id": "uuid",
  "followed_at": 1739000000000,
  "last_seen_updated_at": 1739000500000,
  "study": { "type_enabled": true, "reverse_enabled": false }
}
```

- The relationship is carried by the record's **existence**, like a pubky.app follow. It lives on the *follower's* homeserver, so listing your subscriptions is one `list()` on `subscriptions/`.
- Loopky's own namespace, not pubky.app's: a follow there means "I follow this *user*", and there is no ecosystem primitive for following a single deck.
- `author_pubky` is the load-bearing field. `DeckRepository.sync` reads the manifest from the **owner's** homeserver, which it cannot locate from a deck id alone — this is what makes a followed deck syncable.
- `last_seen_updated_at` is the manifest `updated_at` at the last open, so the library can tell "the author published changes" from "you have already seen them". `0` until first open.
- `study` is the follower's **own** study opt-ins for this deck (`listen_enabled`, `speak_enabled`, `type_enabled`, `reverse_enabled`, `speech_both_sides`), so changing how you study a deck no longer means copying it. Three decisions. It is on *this* record rather than one of its own, so the unfollow that deletes the subscription deletes it too — there is no second record to be left behind, and a re-follow starts from the author's opt-ins. Only the fields that **differ** from the author's are written, and the block is absent when none do: an opt-in the reader never touched keeps tracking the author's edits. And the overlay is applied in `DeckRepositoryImpl` on the way **out** of its cache (`getLocal`, `fetchRemote`), never stored in it — every consumer (study session, deck detail, the library snapshot) reads the reader's opt-ins in the deck's ordinary `…Enabled` fields with `Deck.authorStudy` holding the author's, and an unfollow takes effect without a refetch. `DeckRepository.customizeStudy` is the one writer; it shares a lock with `markSeen`, the other read-modify-write of this record. Listen and Speak still need the *author's* language pair (`Deck.speechReady`): the reader cannot declare one, so those two stay inert on a deck without it. A client older than this field drops it when it rewrites the record in `markSeen`, which costs the overrides once on a mixed-version account.
- **Keeping a deck is what earns review state.** `SrsRepository.review` rejects a deck you neither own nor follow, and deck detail offers Follow in place of Study for one you are only browsing. Otherwise grading from Discover would write SRS records under a deck absent from both the library and the due queue — progress the user can neither see nor resume.
- Following writes `loopky-followed` on the deck's manifest, so "N people follow this" falls out of the indexer's tagger count (§7.7). Unfollowing removes the record and that label — **and nothing else**: review state is yours, not the author's, and re-following must not reset your progress (§8.3).
- **A copy is reached from Edit, not from a pill beside Follow (#254).** Deck detail used to offer Follow and Clone side by side and equally weighted, which asked a reader who had just found a deck to choose between two words whose difference they had no reason to know yet — and made the cheap, reversible action look like half a decision. Follow is now the only offer on a deck you do not own; the **Edit** control appears once you follow it (`Content.canEdit` is `isOwned || isFollowing`) and raises the reader's own study options (`StudyOptionsSheet`, the `study` block above) with the copy one step further in — "Edit cards or details" — because the switches cost nothing, where a copy costs the author's updates and the reader's progress. The copy carries the opt-ins the reader was studying with and **no cover**, emoji or image: the cover is how the author's deck is recognised. The prompt states the two consequences in one sentence — no author updates, progress starts over — and collects the copy's **own title**, which is mandatory: `clone(source, title)` fails on a blank one rather than defaulting to the source's, and `Content.isSourceName` refuses the source's name case- and space-insensitively, because the copy lands in a library that already holds the deck it forked and two rows with one title are indistinguishable. The rule lives on the shared state so both platforms' prompts check it live rather than each reimplementing the comparison.
- **Cloning is the other half of #33 and stores nothing here.** A clone is a full copy under your own pubky with a new `deck_id`, new card ids, a **title the caller must supply**, and `source.kind = "clone"`; it never receives the original's updates. New card ids are what keep SRS state from bleeding between an original and its copy. Card media is copied **by reference** — each ref keeps the source author's blob in `uri` rather than re-uploading it, so cloning an Anki-sized deck costs card records rather than hundreds of MB. `MediaRepository.rehost` copies a blob under the clone's own path; because refs are content-addressed the digest is unchanged, so the swap is invisible. **Re-hosting happens on first fetch (#65):** `MediaRepository.get` emits a `PinnedBlob` once it has served a still-pinned ref, and `DeckRepository.rehostBlob` copies the blob and rewrites every ref carrying that sha — card sides through the chunk+manifest pair, the cover through the manifest. Three things that path has to get right: it is **ownership-guarded** at both the signal and the write, so a *followed* deck's blobs are never copied under your pubky at a deckId you cannot edit; it is **cache-only**, because there is no sha→card index and locating the card otherwise would cost ~200 chunk reads on a 20k-card deck; and it writes with `touchDeck = false`, since re-hosting changes no content and bumping `updated_at` would tell every follower the author published changes. A failed copy leaves the ref dangling rather than clearing it — a 404 today may be an outage tomorrow — and is not retried for the rest of the session. **Blobs the user never looks at are handled by the deferred sweep (#53):** `DeckRepository.rehostPendingMedia` walks the deck's chunks from a persisted cursor, copying every ref still pinned, at most `DEFAULT_REHOST_CHUNK_BUDGET` chunks per call. Two additive manifest fields carry the progress — `media_rehost_cursor` and `media_rehosted` — because re-host progress is *deck* state, not device state: it should survive a reinstall and hold across the user's devices. **The cursor is what makes the pass resumable**, and the reason is not obvious: a re-hosted ref loses its `uri`, but a chunk with nothing pinned in it is never rewritten, so without a cursor a budgeted run restarts at chunk 0 and a deck with more chunks than the budget never reaches its tail. The budget is counted in **chunks, not blobs** — a 200-chunk deck with media in ten of them still costs 200 reads to find them. The chunk record is the durable unit, written as each chunk is processed; the manifest is patched every `REHOST_MANIFEST_BATCH` chunks and once at the end. A **deleted origin** (`isNotFound()`) counts as *missing* and does not block completion — treating it as a failure would re-sweep the deck forever, on every device, for a blob that is not coming back — while a transient failure keeps it pending. Scheduling goes through the `BackgroundTasks` seam (§9.6), triggered after a clone and from `listOwned()` as a self-heal.

**Sync algorithm (client side):**

On deck open:
1. `GET manifest.json`.
2. Diff `chunks[]` against the local cache by `(n, updated_at)`.
3. For each chunk whose remote `updated_at` is newer: `GET cards/{n}.json`.
4. Rebuild the deck's cache entry from what was read. Deletions need no separate step — a card the author removed is simply absent from every chunk. *(The old step 4 diffed a card index and issued homeserver DELETEs for the difference, so a stale local cache could delete a live card.)*
5. Media is **not** prefetched. Blobs are fetched lazily when a card is displayed; bulk-prefetching every referenced blob is untenable for an Anki-sized deck with hundreds of MB of audio.

On single-card edit:
1. Rewrite the one chunk holding the card.
2. Patch that chunk's `updated_at` and `count` in the manifest, and `card_count`.
3. PUT manifest.

Both writes are owned by `DeckRepository.upsertCard` / `deleteCard` rather than split across repositories — splitting them is what previously let a card record and the manifest drift apart permanently. The chunk is written before the manifest: a chunk the manifest does not yet describe is invisible, whereas a manifest pointing at a chunk that was never written is a broken deck.

Locating the chunk that holds a card uses the mapping `CardRepository` records when it reads or writes a chunk. Falling back to scanning every chunk would cost 200 requests on a 20k-card deck — the very cost chunking exists to remove.

No cross-record transactions. A momentarily stale manifest vs a newer chunk is tolerated — the next sync reconciles. Last-write-wins; no tombstones, no conflict resolution in v1.

### 8.1 No local database

v1 has **no SQLDelight dependency and no local relational store**. Repositories cache in memory for
the session and re-fetch from Pubky; the homeserver is the source of truth (§8.3). This doc once
carried a full candidate schema for one — it described nothing that was ever built, so it is gone.

The question is not closed, just unforced. What would force it is cross-device SRS (§12 #1, #3): a
local DB as the SRS source of truth is the endgame, and it would reverse "Pubky is the source of
truth" for that one slice.

### 8.2 Preferences & secrets

multiplatform-settings is **not** wired, and no longer needs to be. Secrets — the signed-in
`Session` — persist only through `SecureSessionStore` (Liftric KVault → Android Keystore-backed
EncryptedSharedPreferences / iOS Keychain; see §7.5). Non-secret device-local state goes through
`AppPreferences` (SharedPreferences / NSUserDefaults) for flat values and through the small
structured stores beside it — `PendingReviewStore` for the unflushed-review journal,
`StudyProgressStore` for today's tally. Never a secret through either.

A preference that has to reach a second device does **not** belong in any of them; see
`/pub/loopky/settings.json` in §7.5 and §8.6.

### 8.3 Source of truth

- **Published decks:** Pubky homeserver is canonical. An in-memory per-session cache holds the last
  fetched copy; nothing is persisted to disk in v1.
- **Study progress (SRS):** Pubky-backed and canonical, under `/pub/loopky/srs/{authorPubky}/{deckId}/` — **on your own homeserver, for any deck, including decks you do not own**. An in-memory session cache fronts it. *(This row previously read "in-memory in v1; not synced to Pubky", which had been untrue since `SrsStateDto` landed.)*
- **Decks you follow but do not own:** the owner's homeserver is canonical for the deck content (manifest, chunks, media) — you cannot write it, and every `DeckRepository` write is ownership-checked. Your own homeserver is canonical for your review state over it, and for the subscription record itself (`/pub/loopky/subscriptions/{authorPubky}/{deckId}.json`, §8.0). Unfollowing removes the subscription, not the SRS state.
- **Import drafts:** in-memory only — each paste is a fresh canvas (spec §4 story 5).
- **Private decks:** out of scope for v1 (spec §11). They would need a local-only write path and a
  persistent store to hold decks that have no homeserver record (§8.1).

---

### 8.4 Deck-scale limits

Sizing targets are **Anki-proportional**: real decks (Core 2k/6k, kanji decks, Ultimate Geography) run 2k–50k cards with hundreds of MB of media.

What the chunked layout buys at 20k cards, against one-record-per-card:

| | Per-card records | Chunked (CHUNK_SIZE 100) |
|---|---|---|
| `manifest.json` | ~1.46 MB | ~3 KB |
| Publish requests | 20,001 | ~201 |
| Deck open requests | 20,000 | ~200 |
| One card edit uploads | ~1.46 MB | ~63 KB |
| Deck grid, 5 decks | ~7.3 MB | ~15 KB |

The trade-off is deliberate: editing one card now rewrites a ~63 KB chunk instead of a ~200 byte record. Publish-once / open-often / edit-rarely makes that overwhelmingly the right side.

**Measured:**

- **The homeserver rate-limits concurrent writes.** Publishing a 1,200-card deck with 8 requests in flight fails partway with `429 Too Many Requests`. `MAX_IN_FLIGHT` is therefore **4**, and the session-authenticated write helpers retry a 429 with exponential backoff (bounded, so a genuinely unavailable homeserver still fails rather than hanging). A 429 is transient and the request well-formed, so it must never reach the user. With both in place, the same import publishes cleanly in well under a minute.
- **An interrupted publish is recoverable.** The failed run above left the deck listed and openable, reading "900 due · 1200 cards" — the marker manifest doing its job. Re-running the publish repairs it, since chunk PUTs are idempotent overwrites.

**Still unmeasured and load-bearing:**

1. ~~**Homeserver per-record maximum.**~~ **Resolved (2026-10-04).** The homeserver's tenant routes carry `DefaultBodyLimit::max(100 * 1024 * 1024)` (`pubky-homeserver/src/client_server/routes/tenants/mod.rs`), and staging accepted and served back a single **4 MB** chunk record — about 15,000 text cards' worth — so nothing in front of it applies a smaller one at that size. `CHUNK_SIZE` is therefore a choice about how much one card edit rewrites, not a ceiling being avoided.
2. **Whether the FFI itself is concurrency-safe**, as distinct from the server's rate limit — is there connection pooling, and is parallel use of a single client sound? Bounded concurrency works in practice; the guarantee is unstated.
3. ~~**`list()` behaviour on large directories.**~~ **Resolved (2026-08-22).** The homeserver's `DEFAULT_LIST_LIMIT` is **100** records and `DEFAULT_MAX_LIST_LIMIT` **1000** (`pubky-homeserver/src/constants.rs`), so an unpaged `list()` silently returns only the first hundred — which lost whole decks out of a library, since the listing is flat and one deck is a manifest plus a chunk record per 100 cards plus every blob. All call sites now page. `shallow` is also **confirmed honoured** by the deployed homeserver: a five-deck library answered `entries=7 decks=7` in a single request, one entry per deck directory with its trailing slash. Paging is kept underneath it anyway, so a homeserver that ignores the flag still yields a complete listing.
4. **Real latency at 20k cards.** ~200 chunk GETs on deck open is untested at that size; 1,200 cards (12 chunks) is comfortable.

**The deck editor is paged** (#52). It reads one chunk record at a time as the list scrolls, and shows the manifest's `card_count` in the header rather than the length of what it happens to have read. Two rules follow, and both are load-bearing:

- **Saving an existing deck writes only the manifest.** The card list is a window, so rebuilding the deck's cards from it would delete everything not paged in. Renaming a 20k-card deck is one write, not ~201.
- **Card changes are written when they happen**, not on Save. Adding a card hands over to the card editor (`upsertCard`); moving one goes through `DeckRepository.moveCard`.

`moveCard` is what makes reordering affordable at that size. Order lives on `Card.ord`, and `chunk n` owns exactly `[n · CHUNK_SIZE · ORD_STRIDE, (n+1) · CHUNK_SIZE · ORD_STRIDE)` — a private slice of the ord line — so the landing chunk is renumbered inside its own range and no other chunk moves. A move is one chunk write plus the manifest, or two when it crosses a boundary; the **landing** chunk is written first, so a failure between the two leaves the card in both records rather than in neither. Destination positions come from `CardChunking.positionAt`, arithmetic over the manifest's chunk counts, so locating position 12,345 costs no reads.

`loopky card mv` is the same call from the CLI, with `--to <position>` or `--after <cardId>` resolved to an index over the deck without the moved card. Resolving a position needs every card before it, so a standalone `card mv` reads the whole deck for its one write; in `batch` only the first move does. A move does not touch anyone's review state: that is keyed by `card_id` (§8.0), and the SRS chunk a state lives in is recorded when it is first written and never re-derived from the card's position. Driven on staging with a follower mid-session (2026-10-04).

**A landing chunk only grows.** `moveCard` adds the card to the landing record and never splits it, and compaction merges neighbours but does not split either, so every move across a boundary leaves that record one card bigger for good. A person moving rows by hand never notices; an agent batching fifty late cards into episode 2 leaves chunk 0 at 150. It costs weight, not correctness — `renumber` spreads any count across the chunk's slice of the ord line, and every later edit in that chunk rewrites the larger record — which is why the skill keeps `card mv` to a few cards and sends anything larger to `card reorder`, which re-chunks.

**A whole-deck reorder re-chunks, and writes every changed record twice (#449).** `DeckRepository.reorderCards(deckId, cardIds)` takes the complete order — every card id exactly once, or it fails before the first write — and leaves full `CHUNK_SIZE` records in that order, reusing the table's chunk numbers lowest first. Card ids do not change, so no review state moves. The hazard is the one a merge has, multiplied: a card leaves one record and joins another in separate requests, and when two chunks each hold a card the other needs there is no order of single writes that never has a card in neither. So `DeckReorderer` does this, under the deck's write lock:

1. manifest — `reorder_pending: true`, nothing else;
2. each changed chunk as its new cards **plus** whatever it still held;
3. manifest — the new chunk table, old stamps;
4. each of those chunks as its new cards only;
5. manifest — fresh stamps on the rewritten chunks, `updated_at`, marker cleared;
6. delete the records the new table no longer lists.

Four things about it are load-bearing. **Both copies of a card in step 2 carry its new `ord`**, so a reader between the passes sorts correctly instead of by whichever copy it read last. **The stamps move only in step 5**, so a reader with a warm cache keeps the deck as it had it until the records are final. **A run that dies leaves the marker set, and the next run re-stamps every chunk**, not just the ones it rewrites: the dead run may have finished chunks the new one finds already in order, and without a new stamp a reader holding their old contents is never told to read them again. And **the plan is derived from the records as they are**, never from the manifest's counts, which is what makes "run it again" the whole recovery. A chunk already holding exactly its cards in order **and inside its own slice of the ord line** is not written, and a deck already in the requested order with no marker costs no write at all. The slice half of that matters: `appendCards` numbers on from the deck's highest `ord`, so a chunk refilled after deletes holds `ord`s past its slice, and leaving it alone while its neighbour is renumbered would sort the two into each other.

Two more rules follow from the marker. **Card writes are refused while it is set** — `upsertCard`, `appendCards`, `deleteCard` and `moveCard` throw `DeckReorderPendingException` (CLI exit 9, naming the command that fixes it), and compaction and the media sweep skip the deck. A moved card is in two records until the reorder finishes, so a delete would remove one copy and leave the card in the deck. `updateMetadata` keeps the marker whatever the caller's copy says; a full `publish` clears it, since it replaces every record. Any complete order finishes a pending reorder, including the deck as `card list` now prints it, so a lost order file is not a dead end. **A resumed run lists the deck's `cards/` directory** rather than trusting the table for what to delete: the run that died may already have written the shorter table, and the record it meant to drop is then on no list.

Measured on staging (2026-10-04): 700 cards in ~10 s, 5,000 cards (50 records) in ~25 s. With three other processes reading the deck throughout, every one of 24 snapshots held the complete deck. Killed at ten points across a 250- and a 5,000-card deck, no read afterwards was missing a card, and the same command again finished each one. What a kill *can* leave until then is a part-old, part-new order for a reader with a cold cache, when it lands in step 2.

Drag-to-reorder is therefore offered only while the whole deck fits in one page (`DRAG_REORDER_LIMIT`, 100). Above that the row's position number opens "move to position…", which can target a position the list has never loaded.

**Deletes leave holes, and a background pass folds them away (#51).** A card is assigned to a chunk by sequential append, and deleting one shrinks that chunk's `count` rather than resequencing every card after it — closing the hole in place would rewrite every following chunk, which is the write amplification the layout exists to remove. Holes never cost correctness (`card_count` is summed from the per-chunk counts, membership is the union of the chunks); they cost density, so a deck that imported 20k and deleted 15k opens with the request count of a 20k-card deck.

`DeckRepository.compactDeck` reclaims that, off the critical path:

- **One pair at a time.** `CardChunking.mergeTarget` finds the first two *neighbours in the sorted chunk table* whose cards fit in one record; the pair is folded into the lower-numbered one, renumbered inside its own slice of the ord line, and the other is dropped. Order survives because nothing sorts between them, and no chunk outside the pair moves.
- **It converges.** Every merge strictly shrinks the table, and the pass stops when no two neighbours fit — which is the record count the cards actually need. Merging up to a full `CHUNK_SIZE` is what stops it thrashing: a chunk left at 99 can only pair with an almost-empty neighbour, so a delete/add cycle does not re-trigger it.
- **Landing record, manifest, then the source record.** Every other chunk write here pairs "chunk, then manifest", but a merge *removes* a record: emptying it before the manifest drops its entry would leave a window where the manifest points at a chunk that 404s. This order only ever over-counts, and a card in both records reads as one because membership is keyed by id. A failure on the last step orphans a record the manifest cannot reach — swept by the next full publish or by `delete`.
- **Never on the delete path.** `deleteCard` and `listOwned` only *ask* for a pass, through `BackgroundTasks.scheduleDeckCompaction` (§9.6). Compacting inline would cost a merge per card in a bulk delete and rewrite records followers have cached, in the middle of the user's edit. `updated_at` is not bumped and no `changes` is emitted — nothing user-visible changed — but the per-chunk stamps are, which is what makes a follower re-fetch the folded pair.
- **Budgeted at `DEFAULT_COMPACTION_MERGE_BUDGET` merges per call**, and resumable with no cursor: each pass re-derives the next merge from the manifest, so an interrupted run simply picks up where the table now is.

A merge leaves a gap in the chunk numbering. Nothing downstream assumes the table is contiguous — `positionAt`, `appendTarget` and study order all read it in `n` order — but a full republish has to delete stale records **by number**, not by counting the previous chunks, or the high-numbered survivor is orphaned.

**Known gap:** a deck published before the chunk table existed has no page boundaries to walk, so the editor still reads it whole (small by construction — the layout landed before any Anki-sized import could).

### 8.5 Storage quota (507)

The homeserver enforces a **per-user storage quota** and answers **507 Insufficient Storage** on any write that would exceed it. The limit is set by the signup token at redemption, so it is a property of *how the account was approved*, falling back to the server's default; the free tier is advertised as **1 GB**. Every file also costs **256 bytes of metadata** on top of its content, which Loopky pays a lot of, since it writes many small records.

The body is plain text — `"Disk space quota exceeded"` — and the server builds a 507 in **two** places (a pre-flight check against `used_bytes`, and the storage layer's own quota error), so the wording reaching the FFI is not one fixed string. `isQuotaExceeded` therefore matches three independent substrings plus the status code, and the status code is matched as a **token**, not as a substring: every failure message carries a `pubky://` URL and ids are random alphanumerics, so a bare `"507" in msg` would classify an unrelated error as a full disk.

**507 is terminal, and that is what makes it different from everything else here.** A 429 and a transport error are transient and worth retrying; this one succeeds only after the user deletes something. Four consequences, all load-bearing:

- **`withWriteRetry` returns on it** before the rate-limit branch can claim it, and `toErrorReason` classifies it ahead of `isRateLimited`/`isNetworkFailure`. Nothing they match collides with the 507 body today, but "quota" is the word a future *bandwidth* limit will also reach for.
- **The background workers stop rather than back off.** `MediaRehostWorker` and `DeckCompactionWorker` return `Result.failure()`, not `Result.retry()` — WorkManager's exponential backoff against a permanent condition never converges. `DeckMediaSweeper` also ends the pass on the first 507 instead of trying every remaining blob, banking its progress first.
- **Re-hosting is itself a quota consumer.** Cloning a media-heavy deck pins its blobs to the source author and the sweep later copies each one under your pubky, so the mechanism that fills the quota is the one that then retries against it.
- **Compaction cannot dig you out.** A merge writes the landing chunk *before* emptying the source (above), so it temporarily *grows* usage — at a full quota the one job that would reclaim space is the one that cannot run.

**There is no client-facing way to read usage or quota.** The tenant router exposes only `GET /session` and `GET|PUT|DELETE /{*path}`; `storage_used` and `storage_quota` live behind the password-gated admin API. So Loopky cannot render a storage meter or warn before the wall — 507 handling is necessarily *reactive* until upstream exposes an unprivileged `used_bytes`/`quota_bytes`, which is what would turn this from an error state into a progress bar. Worth asking for.

**Still unmeasured:**

1. **How close 1 GB actually is.** Images are compressed (1024px max, JPEG q80 — call it 100–200 KB each), but **audio is not compressed at all**: `putAudio` writes raw bytes and `MediaProcessor` only handles images, so an Anki deck's native audio goes up untouched. Dedupe is **per-deck**, not per-user — blobs live under `decks/{deckId}/media/`, so the same asset in two decks is stored twice and a clone re-hosts its own copy. `MediaRepositoryImpl`'s own header already says an Anki deck with audio runs to hundreds of MB, which is the same order as the entire quota. The number wants a real probe: publish a realistic Anki import with audio and images, then read `storage_used` off the admin API against a test homeserver. Until then no copy should promise a deck count.
2. **Bandwidth quota is separate from storage quota**, enforced from the same signup token (`rate_read`/`rate_write`; the free tier's 1 MB/s is presumably it). Its rejection status is untraced, and a large publish could plausibly trip it — a *different* error wanting different handling.
3. **Tenant routes cap request bodies at 100 MB**, which is a real upper bound on a single media blob and belongs alongside the `CHUNK_SIZE` question above.

### 8.6 Study settings, and what counts as "due"

Two decisions from #101 that anything touching the scheduler has to know.

**A never-seen card is not overdue.** `SrsState?.isDue` used to return `true` for a card with no
state, so every counter in the app read a freshly imported deck as entirely overdue: a 1669-card
Anki import opened on `Start studying · 1669 due`. `isNew()` is now the separate question, and
counts come back as a `DeckCounts(due, new)` pair. Consequences worth keeping straight:

- The queue holds both and is **uncapped**. It serves due reviews first (soonest first), then
  never-seen cards in study order. Nothing in the queue-building path may consult the daily goal.
- "All caught up" requires `due == 0 && new == 0`. Due alone would congratulate someone who has
  never opened the deck.
- Home headlines `due + min(new, goal − newCardsToday)` — the day's intent, not the backlog. That is
  presentation only; the queue behind it is still everything.

**Grading is fixed-interval, not SM-2.** A grade schedules the card for `now + the days configured
for that grade` — Hard, Good and Easy each mean exactly one number, on the first review and on the
fiftieth. Only `Again` is fixed in code (`<10m`, a same-session retry rather than a date).

This replaced compounding growth (`interval × ease`), which made the settings screen a liar from the
second review onwards: a 3-day Good setting produced 8 days on review two and 20 on review three,
while the button said 3. `SrsState.easeFactor` and `repetitions` are still tracked — they record how
a card has gone, and growth cannot return without them — but nothing reads them for an interval.
The trade is deliberate and worth stating: intervals never lengthen as a card is learned, so a
well-known card keeps coming back on its Easy interval rather than drifting out to months.

Changing a setting is **not retroactive**. An already-scheduled card keeps the `dueAt` it was given
and picks the new number up at its next grade; nothing rewrites stored state.

**Study settings are a synced record, not a preference.** `/pub/loopky/settings.json` holds the
new-cards-per-day goal (default 10) and the Hard/Good/Easy intervals (1/3/7). They are on the
homeserver because they decide `dueAt` values, and review state already syncs. The record's keys are
still spelled `first_hard_days` / `first_good_days` / `first_easy_days` — a historical spelling from
when they were first-review-only, kept because renaming them would silently reset every existing
record to the defaults on read. `SettingsRepository` guards three things:

- `studySettings` is a `StateFlow` carrying a `SettingsOrigin` — `Defaults`, `Cached` (the
  `AppPreferences` mirror) or `Remote`. `update()` **refuses unless the origin is `Remote`**, at the
  repository rather than only in the UI. The failure that gate prevents is silent: a read fails, the
  flow holds defaults, one tap in Settings overwrites the user's real intervals.
- A **404 is a successful read** — every new account has no record. Treating absent as unread would
  leave Settings permanently disabled on first run.
- The record is written **whole**, and `update()` patches its JSON rather than re-encoding a decoded
  DTO, so a section added by a newer client is not dropped by `ignoreUnknownKeys` on the way in and
  gone for good on the way out.

Reviews are **buffered in memory and flushed per affected chunk**, on `SrsRepository`'s own
app-scoped coroutine scope rather than the ViewModel's: `viewModelScope` is cancelled in
`onCleared()`, so a flush kicked off as the study screen goes away would be killed before it
finished. It also flushes every N reviews, so a crash costs a few cards rather than a session.

`SrsRepositoryImpl.review()` calls `ensureLoaded()` itself rather than trusting that a queue was
built first. It is single-flight, so after the first load it costs a field read, and it turns an
ordering that merely happens to hold into an invariant — a grade scheduled from stale defaults would
not be noticed by anyone.

**The goal is a goal.** Reaching it raises a dismissible banner and nothing else; no method
withholds cards. Copy that calls it a limit describes a feature Loopky does not have.

**Mastered % is partial credit against a moving line.** Each card contributes
`min(intervalDays / threshold, 1)`, where the threshold is `StudySettings.maturityThresholdDays` =
the **longest of the three configured intervals**.

The threshold has to be reachable, and under fixed intervals that is the whole constraint: no card
can ever sit further out than the largest setting, so the old formula (`max(21, longest + 1)`)
would pin `masteryShare` below 100% and make `isFullyMastered` return false forever, on every deck,
with nothing reporting it — at 1/2/7 it asked for 21 days no card could reach. What the number now
means in practice is "this card is as far out as this scheduler can put it", i.e. normally that you
last graded it Easy; `Again` zeroes `intervalDays`, so a lapse drops it back to nothing, which is
what keeps it honest. "Fully mastered" is still the exact every-card-is-mature test, never
`share == 1f`: summing thirds lands on 0.99999994.

### 8.7 Studying a deck both ways

`Deck.reverseEnabled` (#46 §2). A fourth study opt-in beside Listen, Speak and Type, off by
default, ungated by the language pair — swapping two sides has no engine to substitute a locale
into. What it changes is the *session*, and the constraint that shapes all of it is below.

**One card, one review state, two presentations.** A reverse is never a second card record.
Importing one would double a deck's storage and chunk count for content already present and leave
two records that drift apart the moment either is edited. So the card list is unchanged and
`StudySessionViewModel` expands it into `StudyPresentation`s, each naming a card and which way
round it is asked.

**There is no reverse due date, and there cannot be a cheap one.** Review state is keyed by
`card_id` alone inside the `srs/{author}/{deckId}/{n}.json` chunks (§8.0), so scheduling the two
directions apart would mean a direction-aware key across `SrsStateDto`, `PendingReview` **and**
`SrsRepositoryImpl.StateKey`. A stored "show the reverse in a minute" is also wrong on its own
terms: close the app before it comes round and it is overdue forever. "Shortly after" is therefore
a position in the queue — roughly five presentations behind the card — and nothing about the
pairing is persisted.

**The pair is graded once, from its weaker direction.** Both directions share the one state, so
something has to decide what the pair is worth, and "a card is only as learned as its weaker
direction" is the same rule an Anki import takes for a note with two scheduled rows. Mechanically:

- the forward half is written as it happens, so a session abandoned before the reverse keeps it —
  this is why the grade is not deferred;
- a reverse graded **worse** re-schedules the card through `SrsRepository.reviewFrom`, from the
  state the pair *started* at. Applying it on top of the forward result would compound two reviews
  out of one;
- a reverse graded equal or better writes nothing; the forward result already stands;
- `reviewFrom` deliberately skips `recordStudied`. The pair is one review of one card, and counting
  it twice would double the day's tally and mis-classify the card as new a second time.

`previewIntervals` takes a matching `cap`, so on the reverse half the four buttons say what they
will actually schedule. Two of them reading the same interval is the honest outcome; a label
promising more than its button delivers is not.

**Everything that asks "which side is this?" has to ask the presentation.** `promptSide` /
`answerSide` on the ViewModel exist for that, and the language tags swap with them. Reading
`card.front` / `card.back` directly is how a reversed card gets typed-checked against the side it
just showed you, or read aloud in the wrong language — the exact failure `speechReady` exists to
prevent, arriving by another route.

**The gap shrinks to the daily goal, and that is not the capping §8.6 forbids.** At a
`newCardsPerDayGoal` of 2, a five-card gap puts every reverse past the point the reader stops, so
they drill one direction only. `reverseGapFor` clamps it. The goal decides **placement**; the queue
is still every card, uncapped, and nothing is withheld.

**Cards that cannot be asked backwards are skipped silently** (`Card.isReversible` — both sides
must carry something), the same fallback typing takes for a back no answer could match. Session
length therefore is not always double, and `position` stays unique per presentation, which the
study screen's advance transition keys on.

An `.apkg` whose dominant note type has two or more templates arrives with the opt-in on — a
suggestion at the commit screen, like the title and tags, not a schema change. See §7.4 for how
the collection is read.

### 8.8 The yearly recap

"Loopky Recap": a Wrapped-style summary offered from 16 to 31 December. Not "year in review" —
*review* already means grading a card here.

**It is built only from what the account already holds, and that decides what it can say.** Nothing
records history: no review log, no streak, no per-day count beyond today's on one device. What
exists is each card's current `SrsState` and the dated deck manifests. So the recap reports cards
studied, cards mastered, decks studied, the most-studied deck, decks and cards created, languages
and topics — and has no review total and no streak. A card reviewed forty times this year and one
reviewed once are the same card to it.

**"Studied this year" is recovered, not stored.** `SrsState?.review` writes
`dueAt = now + intervalDays × 24h` (or `now + 10 min` for Again, with `intervalDays = 0`), so
`SrsState.lastReviewedAt` reads the review time back out. Only the *latest* review survives, which
is why a card last touched in the previous year does not count however often it was studied before.

**It is computed twice, and the two must agree.** `YearRecap.from` in `commonMain`, and
`assets/js/recap-core.js` in `loopky.github.io`, which works out the same recap in a browser from
the same public records (`/pub/loopky/` is world-readable). `assets/js/recap.js` beside it is the
page's *loader*: what it fetches and how it hands it to the arithmetic. Three rules exist only to
keep the arithmetic equal:

- The recap is defined over **review states of decks currently owned or followed**, not over
  cards. Telling a live card from a deleted one needs every card chunk, which the page cannot
  afford; so a state whose card is gone still counts, on both sides.
- Year bounds and the December window are **UTC**, computed by `RecapWindow` with plain civil-date
  arithmetic — the one place the app does not use the reader's local day. A local boundary would
  have the app and the page disagree about a card graded on New Year's Eve.
- Sorting is by code unit (`compareBy` / JavaScript `<`), never locale-aware, or a tie between two
  deck titles breaks differently in two places.

**A fourth rule is about the inputs, and the fixture cannot see it.** The fixture proves the two
functions agree when handed the same decks and states. They are handed them by two loaders, and
that is where they can still differ with every test green:

- **One state per card.** The app keeps review state in a map keyed by card id, so a card whose
  state sits in two chunk records counts once. The page's loader has to drop the repeat itself.
- **A blank language is no language.** A manifest can carry `"front_lang": ""`. Both sides trim
  and discard it; before that the app drew an empty language pill and counted it toward Polyglot.

A change to how either side *reads* a manifest or a chunk needs the other side checked by hand.

`recap-fixture.json` (`shared/src/jvmTest/resources/`, copied byte for byte to the site's `tools/`)
is asserted by `YearRecapFixtureJvmTest` and by the site's `tools/recap.test.mjs`. A rule changed
on one side fails the other's suite only if the fixture is updated in both — change them together.

**The page reads only `homeserver.pubky.app`**, like the site's deck and profile pages, so a recap
link for an account on another homeserver (staging included) shows the page's own "not found"
state rather than numbers.

**Sharing gives each network what it can take.** `RecapShareTarget` names the image format and
character budget; the caption is the platform's localized string and `compose` appends the link,
shortening the caption rather than the link. The pubky.app post goes through
`DiscoveryRepository.postRecap` — a `link` post with a `link` embed and no attachments, for the
reasons in §7.7 — and is **not** gated by `shareOnPubky`: that preference silences an offer the app
makes unprompted, and this is a button the user pressed, behind a preview of the exact text.
The post is then labelled `loopky-recap` (`ReservedTags.RECAP`), which is what makes the shared
recaps one list an indexer can answer for: `/v0/search/posts/by_tag/loopky-recap`. It is also
labelled `loopky-community` (`ReservedTags.COMMUNITY`), so it appears in the Community feed, as a
Discussion: `kindOf` has no recap kind. Both labels are best-effort and after the post, like every
reserved label — a label that fails must not fail a post that was written, or the retry posts it
twice. Unlike `CommunityRepository.publish`, a missing community label does not roll the post back:
the recap's first audience is the author's pubky.app feed.

**A read that did not arrive whole is an error here, never a smaller year.**
`SrsRepositoryImpl.loadChunksFor` used to log and skip a chunk it could not read and then mark the
deck loaded for the life of the process; a failed *listing* did the same with no states at all.
On this screen that was a recap of 34 cards on one launch and 54 on the next, or "Nothing to recap
yet" stated as fact, with a Retry that re-ran a no-op. It now marks a deck loaded only when the
listing and every chunk arrived, `SrsRepository.isStateLoaded` says which decks did not, and
`RecapViewModel` shows an error with a working Retry instead. The same rule holds everywhere
review state is used (#494): a reset connection or a 429 on a chunk read is retried twice; Home
shows a dash for that deck's badge and leaves it out of the totals; a grade on such a deck retries
the load and is **refused** if it still fails (`ReviewStateUnavailableException`) — scheduled from
nothing, it would overwrite the card's real history, and could land the card in a second chunk
record; and a flush loads a deck before writing its chunks, deferring only that deck's reviews, so a
journal restored onto an unread deck cannot replace the states beside it.

**Driving it out of season.** `RecapClock` is the clock the window is read from. A debug build
moves it (`--el recap_now <millis>` on Android, `-recapNow <millis>` on iOS); the device clock is
not an alternative, because the homeserver refuses a session dated two months out. Journey 29.

### 8.9 Studying while driving

A drive session reads cards aloud and is worked with a car's media buttons, so the driver never has
to look at a screen. The loop is `presentation/drive/DriveStudySession` in `commonMain`; a platform
supplies the voice, its own translated lines (`DriveScript`) and the media surface.

| | Question | Answer |
|---|---|---|
| Next | hear the answer | Good |
| Next twice | the same | Easy |
| Previous | hear the question again | Again |
| Previous twice | the same | hear the card again |
| Play/Pause | pause, at once | pause, at once |

Hard has no button, only a control on the car's screen.

1. **Silence never grades.** A card nobody answered keeps its state and the session moves on. The
   driver was merging, not forgetting.
2. **Play/Pause is never part of a double press.** Waiting to see whether a second press follows
   would delay the one control that has to be instant, and Android turns a double Play/Pause into
   Next, which on an answer is a grade.
3. **A press aimed at the question must not grade the answer.** The answer can replace the question
   in the moment the driver reaches for the button, so for `ANSWER_GUARD` after it does, Next is
   ignored and Previous repeats. That holds however the answer was reached, resuming included.
4. **Only decks with `speechReady` are offered**, whatever `listenEnabled` says. Reading aloud is the
   whole mode here, so the author's Listen switch is not consulted, but the declared pair is: without
   it the engine reads in the phone's own language.
5. **Reviews are written on the repositories' scope, not the session's.** Every twentieth review waits
   for the homeserver, which in a tunnel is a long silence, and a grade given as the car is switched
   off must outlive the service. Each write checks that the account is still the one the queue was
   built for.
6. A deck studied both ways is asked forwards only, typing is ignored, and a side with no words or
   more than `MAX_SPOKEN_CHARS` leaves its card out of the queue. The card is untouched and waits for
   the phone. A prompt with a *picture* stays in: on a language deck it nearly always illustrates the
   word, and the odd card that needs it is one the driver can leave unanswered.

It is a plain class rather than a ViewModel because no screen of Loopky's owns it: a media service
does, and hands over its scope.

**Android Auto** (`androidApp/.../car/`) is that service: `DriveMediaService`, a media3
`MediaLibraryService`. Android Auto projects from the phone, so it runs in the phone app's process
and studies with the account already signed in there. It is a *media* app because that is the only
category that may run while driving and that receives the steering-wheel buttons; games are allowed
only while parked, and a Car App Library app gets no media keys.

- **`DrivePlayer` is a `SimpleBasePlayer` that always holds exactly one item.** With no neighbour to
  move to, Next and Previous still reach `handleSeek`, as button presses.
- **Play/Pause is handled in `onMediaButtonEvent`**, or media3 holds each press back to see whether a
  second follows and turns two into Next. A held button's repeats are dropped there for the same
  reason.
- **The player reports playing before it has the speakers.** Android 15 grants audio focus only to an
  app on screen or with a foreground service, and media3 starts that service because the player says
  it is playing. Asking first is refused every time the phone is in a pocket.
- **The service is exported, because Android Auto binds it, so `DriveCallers` decides who is
  answered.** Deck titles would otherwise be readable by any installed app, and its cards gradable.
  It judges by uid, because media3's `isTrusted` believes a pid the caller supplies. A media button
  sent with `startService` never reaches it, so the session's id is random and `onGetSession` refuses
  an intent that does not carry it.
- **Card text never goes in the metadata.** The car would draw it, for a driver to read.
- **Spoken answers are not offered in the car, and the reason is the platform's.** Measured on
  Android 15 (2026-12-24): with the app in the background, `AudioRecord` is silenced while
  `SpeechRecognizer` still reports ready and then "no match", so it fails looking like a driver who
  said nothing. It hears again only if a `microphone` foreground service was started while the app was
  on the phone's screen. Speech would therefore need starting on the phone before every drive.
- **`DriveButtonClaim` plays a moment of silence whenever the speakers are ours.** Android routes the
  media buttons to the last app that played sound itself, and speech plays from the engine's process.
  On a car that dispatches keys through the system, every steering-wheel press was dropped.
- **A problem is a row in the deck list, not a library error**, which a car draws as "Something went
  wrong". Icons and artwork are resource addresses by *name*: the form with an id crashes the car's
  media centre, and it ignores artwork sent as bytes.
- **The Help tab lists the presses as rows, from the phone guide's own strings.** A media app has no
  screen of its own to draw them on, and a row that cannot be played is refused by a car, so choosing
  one plays the spoken guide.
- **Deck covers go through a file and a provider of our own.** A car takes pictures only by address
  and cannot read a homeserver, so `DriveCovers` downloads and scales each cover into the cache, and
  `DriveCoverProvider` serves those files to the callers `DriveCallers` trusts. Three things not to
  undo. The provider **never fetches**, or any app could put the phone's network to work. A file is
  named by what it pictures, so a changed cover has a new address and no car shows a stale one. And
  the list goes out after a short head start and is sent again when the rest arrive: a slow picture
  must not hold up the decks. Signing out deletes them.
- The deck list is refreshed on `DeckRepository.changes`, and when the phone's account changes, which
  the service polls for because nothing announces it. The leaving account's cards are dropped too.
- The Android Automotive emulator (`system-images;android-34-ext9;android-automotive-playstore`) runs
  the same service in a car's own media screen. The driver is user 10, so press wheel buttons with
  `adb shell cmd car_service inject-key 87`; `cmd media_session dispatch` goes to user 0 and
  does nothing.

## 9. Cross-cutting concerns

### 9.1 Dependency injection

Koin, single graph shared across platforms.

```
shared/commonMain:
  dataModule          ← repositories (own business logic)
  presentationModule  ← ViewModels
  platformModule      ← expect fun platformModule(): Module

shared/androidMain / shared/iosMain:
  actual platformModule() {
    PubkyClient, HttpFetcher, NexusClient, HomegateClient, UnsplashClient,
    SecureSessionStore, AppPreferences, SignupTokenStore, UnsplashKeyStore,
    PendingReviewStore, StudyProgressStore,
    Speaker, SpeechRecognizer, MediaProcessor, BackgroundTasks, PubkyRingPresence,
  }
```

ViewModels are bound with Koin's `viewModel { }` DSL (`org.koin.core.module.dsl.viewModel`, from
`koin-core-viewmodel`) in `SharedModule.kt`; repositories stay `single { }`. Android resolves VMs in
composables via `koinViewModel()` (`koin-compose-viewmodel`), which scopes them to the nav/backstack
lifecycle. Android starts Koin in `LoopkyApp.onCreate` — the `Application`, so a WorkManager-started
process has the graph too (§9.6); iOS starts it from `iOSApp.swift` and hands VMs to SwiftUI views
via initializers.

### 9.2 Async

Kotlin Coroutines + Flow everywhere. ViewModels launch in `viewModelScope`; all public repository
methods are `suspend` or return `Flow`. The Swift↔Flow bridge **is wired**, hand-rolled rather than
SKIE: `IosFlowWatcher` (`shared/iosMain/util/`) exposes a `Flow` as a callback Swift can subscribe
to, and `FlowObserver` / `FlowEffectSink` (`iosApp/DI/`) wrap it as an `ObservableObject`. Generics
erase across the ObjC bridge, so values arrive as `Any` and are cast to the concrete `UiState` /
`Effect` type the framework exports.

**Not SKIE**, and not pending it: the bridge was hand-rolled because SKIE did not support the
Kotlin version this project was on when it was written, and nothing since has made it worth
revisiting. That would take SKIE catching up *and* the erased-generics casting becoming a burden —
and the more likely successor is Swift export (Alpha), which removes the ObjC bridge these
workarounds exist for rather than papering over it. **It was tried, on Kotlin 2.4.20** — it would
indeed delete both files, and it does not build; §9.7 has the measurement and the one line to
re-check when it does.

### 9.3 Error handling

```kotlin
sealed class AppError {
    data object Network : AppError()
    data object Unauthorized : AppError()
    data class Parse(val reason: String) : AppError()
    data class Pubky(val code: String, val message: String) : AppError()
    data class Unknown(val cause: Throwable) : AppError()
}
```

Repository methods return plain Kotlin **`Result<T>`** — no Arrow, no custom either type. Classifying
*why* a failure happened (transient vs. terminal, and which message to show) is `ErrorReason`
(`domain/model/`), which is what `isQuotaExceeded` / `isRateLimited` / `isNetworkFailure` feed; §8.5
turns on getting that ordering right. ViewModels map the reason to banners, toasts and snackbars.

Any `runCatching` over **suspending** code must be `runSuspendCatching` (`util/Coroutines.kt`) —
plain `runCatching` catches `Throwable` and so swallows `CancellationException`, turning "the caller
went away" into an ordinary failure.

### 9.4 Accessibility

Shared VMs expose semantic labels (e.g. `"Card 1 of 3 preview, front: hola"`) as strings on the state. Platform UIs wire them into VoiceOver / TalkBack. Reduce-motion and dynamic-type handling live in the platform UI (spec §12).

### 9.5 Logging

`util/Log.kt` is an `expect object Log` with `d`/`w`/`e` and a `debugEnabled` switch; the actuals go to Logcat on Android and `println` on iOS — **not** `NSLog`, whose `%@` formatting segfaults on Kotlin/Native strings. Telemetry is out of scope.

### 9.6 Background work

`platform/BackgroundTasks` is the seam for work that must outlive the foreground. A plain interface
bound per platform via Koin, **not** `expect`/`actual` — the repo has zero `expect class` /
`expect interface`, and both implementations wrap a stateful platform scheduler rather than a
top-level function. The job identifier is a shared `internal const` so the two sides cannot drift.

Two jobs use it: the media re-host sweep (#53) and chunk compaction (#51, §8.4). Deliberately separate rather than two stages of one job — they qualify different decks (clones vs. heavily edited decks), and folding them together would let a media-heavy sweep that keeps hitting its budget starve compaction indefinitely.

| | Android | iOS |
|---|---|---|
| Mechanism | `WorkManager` unique `OneTimeWorkRequest` (`KEEP`) | `BGProcessingTaskRequest` via `BGTaskScheduler` |
| Constraints | `UNMETERED` + battery-not-low | `requiresNetworkConnectivity` |
| Retry | `Result.retry()`, exponential backoff | re-submits on expiry, and on completion only when a deck is unfinished; never after a 507 |
| Registration | none — `work-runtime` merges its own `InitializationProvider` | `register()` from `doInitKoin`, before launch completes |
| Manifest | none | `Info.plist`: `BGTaskSchedulerPermittedIdentifiers` + `UIBackgroundModes: [processing]` |

Two things that are easy to get wrong:

- **A WorkManager-started process has Koin but no session.** `LoopkyApp.onCreate` runs, so the graph
  and `RustlsInit` are up, but `loadPersistedSession()` is only ever called from ViewModels. A worker
  must call it first or every write fails on "Not signed in", silently and forever.
- **Do not add `Configuration.Provider`** without also removing `WorkManagerInitializer` from the
  merged manifest — that initialises WorkManager twice. The default `WorkerFactory` is enough
  because workers resolve from Koin rather than through their constructors.

The iOS implementation is **unverified on a device**. On a simulator both handlers register, and
every submission is refused with `BGTaskSchedulerErrorCodeUnavailable` (error 1), so no task has
been observed running there. The refusal is logged, never raised. The next check needs a device:
submit, then trigger the task from the debugger with `_simulateLaunchForTaskWithIdentifier:`.

### 9.7 Swift export, measured (#273 §4)

**Answer: not yet, and the thing that blocks it is `Result<T>`.** Kotlin 2.4.20 turns Swift export
on by default — no `kotlin.experimental.swift-export.enabled`, which is now deprecated — so the
spike was two lines of `shared/build.gradle.kts` and a run of `embedSwiftExportForXcode`. It is
kept on the throwaway branch `spike/swift-export`, with the exact command in its commit message.
This section is the acceptance list for the next time somebody looks, so it records what the
generator *did*, not what the docs promise.

**`:shared` does not export at all today.** `iosSimulatorArm64DebugSwiftExport` succeeds and writes
a 38k-line `Shared.swift` and a 38k-line `Shared.kt` bridge — and then the bridge does not compile,
in five errors from two shapes of our own code:

- `fun interface SessionRevalidator { suspend fun revalidate(): Result<Session> }`. The generated
  SAM constructor erases the return type and then hands a `suspend () -> Result<*>` to something
  expecting `suspend () -> Result<Session>`.
- `SectionState<T>` in `DiscoverUiState`. The generated initializer casts each field to
  `SectionState<Any?>` and passes it where `SectionState<Tag>` is declared.

Both are the documented "generic type parameters erase to their upper bounds" limitation, reaching
the *generated code* rather than merely degrading an API. Neither has a workaround short of
changing the Kotlin: making `SectionState` `internal` starts a cascade through `SearchViewModel`,
`TagBrowseViewModel` and `PlatformModule.ios.kt` that ends at the whole discover package. Five
errors is the complete list, though — one compilation unit, so nothing is hiding behind them.

Against that, everything the issue's trap table predicted is real, and visible in the generated
Swift:

| CLAUDE.md trap | What the generator actually emits |
|---|---|
| `ErrorReason.sessionexpired`, `auto_`, `description_` | `public enum ErrorReason: CaseIterable, RawRepresentable` with `case SessionExpired` — names preserved, and a real `description`. 31 enums. |
| a sealed interface crosses as an ObjC protocol, so an erased cast yields `nil` | a `…_SealedType` Swift enum per sealed type, `switch`-able with a `.value` accessor. 250 of them. |
| `IosFlowWatcher` + `FlowObserver` | `any KotlinTypedStateFlow<T>` with a typed `.value` and `.asAsyncSequence()` → `KotlinFlowSequence<T>: AsyncSequence`, shipped as a generated `KotlinCoroutineSupport` module. 44 properties. Both files delete. |
| `suspend` cannot cross | every `suspend fun` is `async throws`. |
| the `value class` parameter-position segfault | **the shape is gone.** `Tag` exports as a boxed `final class` at *every* position, and the Kotlin bridge for `onTagSelected` does `dereferenceExternalRCRef(tag) as Tag` — an object dereference, not a pointer reinterpretation. The asymmetry that caused the crash (boxed in a `List`, erased to `NSString` at a parameter) does not exist here. Read off both sides of the generated bridge, not reproduced on a device — the module does not link. |

**And the reason it is still not worth doing.** `kotlin.Result` is itself a value class, and it
exports as an opaque, **untyped** `final class Result` whose `getOrNull()` returns
`any _KotlinBridgeable`. **100 exported declarations return it** — the entire repository layer, all
11 interfaces. So every call from Swift would need an `as!` per result, which is the erased-generics
casting §9.2 already does, moved from one place (`FlowObserver`) to a hundred.

That settles §4's question (a) directly. The cross-language inheritance in 2.4.20 is real — a Swift
class inherits an exported Kotlin `open class` and implements a Kotlin interface, which is what the
generated protocols' `KotlinRuntime.KotlinBase` constraint is for — so `IosPubkyClient` *could*
conform to `PubkyClient` and delete `RawPubkyClient` + `IosPubkyClientAdapter`. But `PubkyClient` is
`Result`-returning throughout, so the Swift implementation would have to build untyped
`Result.Companion.shared.success(value:)` boxes for Kotlin to cast back. The adapter exists to keep
`Result` on the Kotlin side; conforming directly would give that up to remove a layer. The
`[status, payload]` protocol stays until `Result<T>` carries its type across.

**Revisit when** the roadmap's *Swift Export: Alpha → Beta* (KT-86791) lands, and re-run the
branch. The acceptance list is one line: the generated `Shared.kt` compiles without touching
`SessionRevalidator` or `SectionState`, and `-> ExportedKotlinPackages.kotlin.Result` has a type
argument. Nothing else in the table needs re-checking — it already passes.

---

## 10. Testing strategy

**`commonTest` is the whole automated suite** — 105 files, ~1,300 tests per target, run with
`./gradlew :shared:allTests`. There is no Compose UI test tier, no iOS test target, and no
integration smoke target; earlier drafts of this doc listed all three as though they existed.

- `ImportRepository.parse()` — one test per rule in spec §6, plus every edge case in spec §9. The
  spec is written to be usable as the test matrix; keep it that way.
- Repositories against a `FakePubkyClient` (`commonTest/.../testing/`). Nothing to fake below it —
  the cache is in-memory.
- ViewModels over `FakeRepositories`, asserting state sequences. `kotlin-test` +
  `kotlinx-coroutines-test` only — **Turbine is not a dependency**. Drive `viewModelScope` with
  `Dispatchers.setMain(testDispatcher)` rather than injecting a scope.
- Scheduler and parser units (`SrsScheduler`, `CardChunking`, `SpeakMatcher`, `LanguageTags`) are
  pure functions and tested directly.

**End-to-end is manual, and scripted.** `journeys/*.xml` holds 27 numbered journeys — onboarding and
Ring auth, paste import, the study loop, discovery, deck management, offline errors, signup — driven
on a device or emulator with `android-cli` (`android run`, `adb shell input tap`, `android layout` to
assert on text). Each run's result goes in its PR description; `journeys/README.md` holds the driving traps and
what has not been run. This is the tier that catches what unit tests cannot: a green
`assembleDebug` says nothing about what the screen renders.

Two things the journeys have repeatedly caught and unit tests did not: Ring sign-in flakiness on the
emulator, and SRS flush failures that only appear when the network goes away mid-session.

---

## 11. Build & tooling

- **Gradle** with version catalog (`gradle/libs.versions.toml`). The wrapper is pinned at both
  ends and the two halves cover different things: `gradle/actions/wrapper-validation` (CI) checks
  the committed `gradle-wrapper.jar` against Gradle's published checksums, and
  `distributionSha256Sum` in `gradle-wrapper.properties` checks the bytes of the distribution that
  jar then downloads — `validateDistributionUrl` only ever checked the URL was well-formed. Move
  `distributionSha256Sum` with `distributionUrl`, from `https://services.gradle.org/distributions/<dist>.sha256`.
- **Plugins (actual):** `org.jetbrains.kotlin.multiplatform`, `org.jetbrains.kotlin.jvm` (`:cli` and `:cli-core` only), `com.android.kotlin.multiplatform.library` (`:shared`)/`com.android.application` (`:androidApp`), `org.jetbrains.kotlin.plugin.serialization`, the Compose-compiler plugin (`org.jetbrains.kotlin.plugin.compose`), `application` (`:cli`), and `io.gitlab.arturbosch.detekt`. Koin is a runtime dependency (no plugin). **No `app.cash.sqldelight` plugin** — SQLDelight is not adopted (§8.1).
- **iOS framework packaging:** `shared` is consumed as a static framework (`baseName = "Shared"`, `isStatic = true`) per `shared/build.gradle.kts`; an XCFramework / SPM packaging step can come later.
- **Compose:** AndroidX, not Compose Multiplatform (#273). One `androidx.compose:compose-bom` pins
  runtime, foundation, ui, material3, material3-adaptive and the icon pack to a set released
  together, so those artifacts carry no version of their own. Material 3 Expressive is **stable**
  on this line — `ShortNavigationBar` and `WideNavigationRail` need no opt-in, and
  `ExperimentalMaterial3ExpressiveApi` is internal.
- **Lifecycle and navigation are Google's `androidx.*`**, not the JetBrains `org.jetbrains.androidx.*`
  fork. Google publishes lifecycle as a multiplatform library itself now — iosArm64 and
  iosSimulatorArm64 variants included — so the fork `:shared` used for its `commonMain` `ViewModel`
  has nothing left to add. **Do not have both**: that is what broke `:cli:installDist` when
  lifecycle moved to 2.11.0, two builds of the same classes arriving under one jar name.
- **Notable runtime dependencies** beyond the ones §3 lists: Coil 3 (`coil-compose`, `coil-network-okhttp`) for images, `androidx.navigation:navigation-compose`, `androidx-core-splashscreen`, `play-services-code-scanner` for the Ring QR scan, `androidx.work:work-runtime-ktx` (§9.6), `com.google.zxing:core` (the tablet sign-in panel and the CLI's terminal QR), `org.xerial:sqlite-jdbc` (the desktop `.apkg` reader only — Android uses platform SQLite), and JNA for the UniFFI bindings. **SKIE is not in the build and is not planned** — the Swift↔Flow bridge is hand-rolled (§9.2).
- **`:cli` packaging:** `./gradlew :cli:installDist` produces `cli/build/install/loopky/bin/loopky`; `:cli:distTar` produces a tarball. Both need a JRE 17 on the target machine, which is short of the goal — see §13.11.
- **Lint:** detekt with `detekt-formatting` + `detekt-compose-rules` (`config/detekt/detekt.yml`) via `./gradlew detektAll`; SwiftLint via `./gradlew lintSwift` (`iosApp/.swiftlint.yml`, generated `pubkycore.swift` excluded).
- **`./gradlew ciCheck`** runs what CI runs, in one command — `detektAll`, the Android and JVM
  test suites, `:cli-core:test`, `:cli:test`, `:androidApp:assembleDebug`, `:cli:installDist`,
  `:androidApp:assembleDebug` (which runs `verifyPubkyCore`) — plus, **on a Mac
  only**, `:shared:compileKotlinIosSimulatorArm64` and `lintSwift`. That host-conditional half is
  the point: a Mac checkout is strictly stronger than CI rather than differently weak, and the two
  checks it adds are exactly the ones a Linux runner cannot perform. `:cli:nativeCompile` is
  deliberately *not* in it — it needs a GraalVM 25 in `GRAALVM_HOME`, which a checkout does not
  come with, and the one command every contributor is told to run must not fail on a machine where
  nothing is wrong.
- **CI** (`.github/workflows/ci.yml`), on **every** pull request and on push to `main`. The
  `pull_request` trigger deliberately carries no `branches:` filter: a stacked PR targets the
  branch below it, and a `branches: [main]` filter would give every PR in a stack but the bottom
  one zero checks — which GitHub renders as "no checks reported" beside a mergeable PR, an
  absence that reads like a pass. Per-job path filtering is what keeps the 10x-billed macOS rows
  off work that cannot affect them. Four jobs always, three more when the paths that can break them
  changed (#239):
  - *Kotlin lint* — `detektAll`, preceded by `gradle/actions/wrapper-validation`. This job has no
    path gate, so the wrapper check runs on everything.
  - *Unit tests + Android build* — `:shared:testAndroidHostTest :androidApp:testDebugUnitTest`, then
    `:androidApp:assembleDebug`.
  - *CLI on Linux x86_64* — `:shared:jvmTest :cli-core:test :cli:test`, then `installDist` and a smoke test of
    the jar's exit codes, envelope and completion scripts.
  - *CLI as a native binary* — `cli/Dockerfile` through buildx, then the one-file and FFI
    assertions on the artifact people install.
  - *CLI as a native binary (macOS aarch64)* — the second row, gated on `cli/**`, `cli-core/**`,
    `shared/src/jvmMain|jvmSharedMain/**` and the build definition. **The two rows fail
    differently**, and until #239 only one was built: `checkNativeImageIsOneFile` had always failed
    on macOS over one `reflect-config.json` entry that leaves Linux clean, and the first sign of it
    would have been the release job (§13.2).
  - *The iOS app links libpubkycore* — a Release build of the app for a device, unsigned, gated on
    `iosApp/PubkyCore/`, the Swift binding and the Xcode project.
  - *iOS compiles, and its Swift lints* — `:shared:compileKotlinIosSimulatorArm64` and `lintSwift`,
    gated on `shared/**` and `iosApp/**`. Business logic is shared, so a `commonMain` change breaks
    iOS as easily as Android; before this there was no iOS job at all. It does **not** compile the
    SwiftUI app — that needs a framework link plus `xcodebuild`, and the Swift half is checked by
    driving the app (`journeys/README.md`).

  Two mechanics worth knowing. The path gating is a `changes` job doing an inline `git diff` rather
  than GitHub's workflow-wide `paths:` filter or a third-party action, because `macos-15` bills at a
  10× multiplier and the filter has to be per-job; a range git cannot resolve falls back to running
  everything, which costs minutes and never costs correctness. And every job that runs tests prints
  its JUnit failures into the log through `.github/actions/failing-tests` — the HTML report is still
  uploaded, but reading a failure no longer requires downloading and unzipping it, which a human can
  do and an agent reading CI output cannot.

---

## 12. Open questions

Genuinely open items only. Three questions this list used to carry — the UI strategy, the Swift↔Flow
bridge, and secret storage — are settled and are recorded where they belong: §3 and §5, §9.2, and
§7.5 respectively. The UI question in particular gated "before the first screen ships", a gate that
passed roughly ninety Compose screens ago.

1. **Multi-module split timing.** Single `shared` module for v1; split into `:core / :data / :domain / :feature-*` if build times or ownership boundaries require it. Relatedly, **SRS at Anki scale is what forces the persistent-cache (SQLDelight) question** (§8.1): a local DB as SRS source of truth is the endgame for #43 §2, and reverses "Pubky is the source of truth" for that one slice.
2. **Private decks.** Not a v1 feature (spec §11). Adding them means a local-only write path on `DeckRepository` and a persistent store for decks with no homeserver record (§8.1) — the visibility toggle is the small half.
3. **Cross-device SRS conflicts.** Review state is last-write-wins like everything else, so two devices studying the same deck in one day can lose each other's grades. Nothing handles it, and the fix is the local DB in #1 rather than anything cheaper. How the state itself is stored is *not* open — chunked and author-scoped, see §8.0 and the flush rules below.
4. **AI / OCR / URL import** (spec §14) — all reuse `TriageViewModel` + `PublishDeckViewModel`, or skip triage for the bulk summary screen as `BulkImportViewModel` does. No architectural change needed, only new `ImportRepository` entry points and screens.
5. **Binding regeneration automation.** Today artifacts are copied in by hand from a release of the fork or its build scripts (§7.4). A Gradle task can automate this once the fork API stabilises.
6. **Local-key custody handover.** Exporting a key to Pubky Ring (§7.5) currently *copies* it — Loopky keeps its own copy and its session, and the UI says so. Whether "exported to Ring" should eventually mean dropping the local key and reverting to Ring-authorised sessions is deliberately unanswered: it is the strongest end state, but Ring gives no confirmation that the import succeeded, so a device that dropped its key on a failed export would be locked out. `LocalKeyStore` is shaped so this becomes a flag transition rather than a rewrite.
7. **Cookie sessions from older builds.** `signIn` and `signUp` are grant on every platform, verified against staging on 2026-10-16 and 2026-12-17. Accounts created in Loopky before that still hold a cookie session, which `restore_session` accepts and which upstream has deprecated. A rejected session on an un-backed-up held key is replaced by a grant `signIn` with that key (`SessionRevalidatorImpl`), so a homeserver dropping cookie sessions cannot lock that user out.
8. **Password-manager backup is verified on neither platform's real devices.** Android's `PasswordManagerSheet` saves the phrase under the account's full pubky through Credential Manager and reads it back to verify; the restore screen's third card raises the same picker and hands what comes back to the phrase path, which derives and looks it up like typed words — the entry's id is a filter for the picker, never evidence of whose phrase it is. Entries saved before the id was the pubky carry the app's name and are still accepted on both reads. On Android no domain association is involved: the credential is held against the app's own identity. iOS is the opposite: an app cannot write an arbitrary secret into Passwords, only a password for a domain that names it, so the Swift `PasswordManagerSheet` saves a `loopky.app` shared web credential (`SecAddSharedWebCredential`) and reads it with `ASAuthorizationPasswordRequest`, which needs `webcredentials` in both the site's `apple-app-site-association` and `Loopky.entitlements`. The simulator does not enforce that association, so the device half is open, as is whether a third-party manager ever sees the save (#472). Sharing the credential with pubky.app is #254.
9. **When the ObjC bridge goes.** Swift export is the successor to the `RawPubkyClient` pass-through and the `IosFlowWatcher` layer, and on Kotlin 2.4.20 it does not build here — §9.7 has the two shapes that stop it, the one line to re-check, and why `Result<T>` makes it worth waiting for rather than working around.

---

## 13. The headless client (`:cli`)

`loopky` is a terminal binary that creates and manages decks against the same homeserver layout
the two apps use (#54). The point is not a nicer keyboard UX: it is that **an agent can drive
Loopky**. Agents already write good flashcards; until this, the only way into a Loopky deck was a
phone screen.

### 13.1 Why it is a module here and not a rewrite

Three options were on the table: a JVM target on `shared`, a Rust CLI straight on the `pubky`
crate, or a Python CLI on the existing bindings. The last two are the same trade — skip the FFI and
the JVM entirely, at the cost of **reimplementing the deck protocol**, which is no longer just a
schema. `DeckRepositoryImpl.publish` writes an `incomplete: true` marker manifest *first* (§8.0),
then the chunks at `MAX_IN_FLIGHT = 4`, then sweeps trailing chunks when a deck shrinks, then
rewrites the manifest without the marker, then mirrors tags best-effort. Add the spec §6 parser,
the `.apkg` reader and SRS, and it is most of `data/repository/impl` in a second language that can
drift — and the marker ordering and the stale-chunk sweep are precisely where a second
implementation silently produces decks the Android app cannot open.

So: a `jvm()` target, and the CLI inherits `MAX_IN_FLIGHT`, `SessionRetry`'s 429 backoff, the
chunked layout and the parser for free.

What it cost was **not one `actual`**: five trivial ones, an `ApkgReader` on a JDBC driver, and a
`jvmPlatformModule` answering for ~15 bindings. Most are cheap for a headless client, but they all
have to exist — `:shared` is one Koin graph and a missing binding is a start-up failure.

### 13.2 Capabilities: Loopky's folder and the two tag folders, nothing else

The apps request `DEFAULT_CAPABILITIES` (`/pub/loopky/:rw,/pub/pubky.app/:rw,/pub/social/v1/:rw,/priv/social/v1/:rw`;
the `social/v1` pair since #616, ahead of the migration). The CLI and the MCP
server request `/pub/loopky/:rw,/pub/pubky.app/tags/:rw,/pub/social/v1/tags/:rw`, and the guarantee
that buys is **structural rather than a flag somebody remembered to set**: an agent session cannot
write a post, a follow or a profile edit under any bug or any prompt injection, because it was
never handed the capability.

Until #616 the scope was `/pub/loopky/:rw` alone, because deck tags lived in `/pub/loopky/tags/`.
pubky/pubky-nexus#1129 stopped indexing that folder (§7.7 point 0), so without the tag folders
`deck create --tag …` would publish decks nobody can find. The cost: an agent session can now tag
any post or profile, though it still cannot write one, and the headless client depends on
pubky.app's namespace. Nexus was asked (pubky/pubky-nexus#1247) for a tag folder no app owns, which would let the
scope shrink back.

A login or connection from before the change still holds `/pub/loopky/:rw` only. It keeps working
and writes the Loopky copy of each deck tag, which only the Nexus before #1129 reads. The CLI warns
on every command (`OLD_SCOPE_WARNING`, "run `loopky login` again"), and the MCP server adds a
reconnect note to `deck_create`, `deck_edit` and `import` results.

What is actually given up is the pubky.app-native writes a headless deck tool has no business
making: **announcing** (#39 — a post), tagging a *profile*, and editing `profile.json`. Reading
pubky.app is dropped too, and that is scope rather than capability — public `/pub/` records are
world-readable and no capability was gating them. One visible consequence: `whoami` reports pubky,
homeserver and environment and **not a display name**, because that lives in
`/pub/pubky.app/profile.json`.

The announce confirmation is therefore gone **by construction**, not behind a `--no-announce`
flag. There is nothing to confirm.

### 13.3 `--json` is the verification channel

An agent cannot look at a screenshot to check that the picture it attached is the picture it
meant. Reviewing candidate images by eye is what caught 15 of 27 state-map searches returning the
wrong kind of map, several book covers with the answer printed on them, and a food photo that was
a YouTube thumbnail of a presenter's face. What replaces that is reads that **echo back what was
actually stored** — fronts, backs, image refs, tags — so intent can be diffed against result
without rendering anything.

That makes `--json` an API surface with compatibility obligations, so it is versioned from the
first release (`"schema": 1`). Fields may be added; a field's meaning may not change under the
same version.

**stdout is held for the envelope at the file descriptor, not by agreement.** `libpubkycore`
installs a `tracing` subscriber whose default writer is stdout, so a DHT bootstrap error — routine
on a host that reaches the homeserver perfectly well over HTTPS — landed ahead of the envelope and
made it undecodable, where `2>/dev/null` could not remove it because it was never on stderr
(#229). `RUST_LOG` is the wrong lever: quieting the subscriber lowers the odds of a line rather
than the guarantee, and an error is exactly what should still be reported. So `dup2(2, 1)` points
fd 1 itself at stderr before the FFI loads and `System.out` is re-pointed at a `dup` of the real
stdout taken first (`StdoutGuard.kt`). Anything writing to the raw descriptor — the Rust layer,
anything it links, a dependency added later — goes to stderr with nothing above having to
cooperate.

The **failure** envelope carries `data` as well as `error`, and it is the same success shape the
command would have produced. A partly-applied batch is the outcome that needs it: "nothing
happened" and "35 of your 665 rows are on the homeserver" are the same exit code otherwise (§13.7).

Two fields ride on **every** result, success and failure alike: `environment` and `indexer`. The
reason is sharp. A Nexus read aimed at the wrong network does not error — it answers *normally,
for the other network*, so everything comes back empty. An agent that writes a deck tag, reads it
back, gets `[]` and concludes the write failed will retry, against the very requirement that says
a repeated `card add` must be detectable, with no signal anywhere that the read was aimed at the
wrong world. A silent empty is the one failure mode this design cannot absorb, so the answer
always says which network answered.

### 13.4 Exit codes, and why session expiry has its own

| Code | Meaning |
| --- | --- |
| 0 | ok |
| 1 | internal |
| 2 | usage |
| 3 | not signed in |
| 4 | **session expired** |
| 5 | network |
| 6 | not found |
| 7 | storage full (507 — terminal, never retried; §8.5) |
| 8 | environment mismatch |
| 9 | bad input |
| 10 | unsupported host (no `libpubkycore` for this OS/arch; §13.11) |
| 11 | `update` found a newer release and may not install it here (§13.12) |
| 12 | the homeserver answered 5xx |
| 13 | `login --timeout` ran out before anyone approved (§13.10) |
| 14 | a proxy refused the host or its credentials (§13.17) |
| 15 | the certificate is not trusted — usually a TLS-intercepting proxy (§13.17) |
| 16 | pkarr could not resolve the homeserver — transient, never an allowlist problem (#389) |
| 17 | the indexer answered 400, 405, 410 or 422 to a request this client built — a version mismatch, never retried (#532) |

4 is the reason this table is not three rows long. The homeserver session dies after roughly an
hour and nothing renews it (#165): writes start failing, reads keep working, and from outside it
is indistinguishable from a network wobble. An agent told the wrong one either retries a dead
session forever or abandons a working network. Told which it is, it can stop, say so, and resume
after a human runs `loopky login` — which is what makes `--resume` worth having at all.

12 is split out of 1 because this table documents 1 as "worth reporting as a bug", and a 500 from
the homeserver is not a bug in the client, not the caller's input, and — unlike every other row —
may well succeed on the next attempt. A batch told `internal` sends an agent looking through its
own file for the row that broke it; told `server_error` it retries the rows that did not land. It
is deliberately not 5, which promises the request never arrived: it did, and it may have been
applied, which is what makes a resumed write worth attempting.

Classification goes through `Throwable.toErrorReason()`, the same classifier the apps use, rather
than matching messages in the CLI: it already knows that "this pubky published no homeserver
record" and "the DHT did not answer" arrive through one call and are not the same thing.

**9 is also the answer for an operand that cannot address a record**, and that row was bought the
hard way (#240). `loopky card list ""` put the empty string into a homeserver path and the URI
parser's complaint surfaced as **1, internal** — the one code an agent is supposed to retry,
against an input that can never succeed, with a message about a URI pointing the diagnosis at the
network. So `Args.requireWord` refuses blank, whitespace, a separator, a URI delimiter and the two
relative segments *before* the value reaches a path, which is the same shape as `SupportedHost`:
refuse ahead of a failure that would be misclassified rather than teach a classifier to recognise
it afterwards. Deliberately **not** a charset allowlist — ids are twelve lowercase alphanumerics
today, and a stricter rule would refuse a shape a later release mints from a binary nobody in that
sandbox can upgrade.

Every reported message also has an adjacent repeated segment collapsed. The FFI wraps its own
error a second time on the way out — `"Request failed: Request failed: …"` was on every failure
observed in #240 — and this side cannot stop it being produced, only stop repeating it. Cosmetic,
and worth doing because this is the string an agent captures into a transcript.

**The table travels with the binary.** `loopky commands --json` (§13.13) carries every row with its
name and a line of what to do about it, plus the subset each command can produce — because a binary
is the only copy of this table an agent holding one has.

There is **no `expires_at`** to report, and `whoami` says so by omission. The FFI's session payload
carries a pubky, a secret, a homeserver and capabilities — no expiry — so a client cannot plan
around the wall, only discover it. `whoami` therefore *asks*: it revalidates and reports
`session_live`, which is the honest substitute and the thing to check before starting an hour-long
import rather than forty cards in.

### 13.5 Sessions: `LOOPKY_SESSION`, and a 0600 file

`LOOPKY_SESSION` is read **before** the stored session. That ordering is the requirement, not a
convenience: a cloud agent's sandbox is recreated per task, so `$XDG_CONFIG_HOME/loopky` is gone
every run, there is no "log in once", and nobody is watching that terminal to scan a QR code. The
variable is the only way in on such a box.

The secret alone is not a `Session` — the pubky, homeserver and capabilities are not in it. So
`IdentityRepository.adoptSession` trades it for the real thing via `revalidateSession`, which
proves it is still live in the same round trip. An injected session is deliberately **not
persisted**: it is the caller's, for this process, and writing it to `$XDG_CONFIG_HOME` would
leave a container's credential behind on the machine whose own session it was standing in for.

**The two channels are not equally exposed, and the weaker one is the one the docs recommend.** An
environment variable is readable by any same-uid process through `/proc/<pid>/environ`, is
inherited by every child the CLI spawns, and lands in shell history when set inline — where the
file is 0600 and nothing else can open it. That is still the right trade for an ephemeral sandbox,
which has neither a stored session nor a human to scan a code; what it means is that an injected
secret needs a way to be *withdrawn*, which is `IdentityRepository.revokeSession` and `logout`
with the variable set. Without it, a secret carried into a sandbox could not be revoked from this
tool at all and stayed live until it expired.

The same reasoning covers `--qr-out`: that PNG **is** the `pubkyauth://` URL, secret included, and
a QR code is an encoding rather than a protection. It is created 0600 before a byte is written and
deleted once approval lands, but for the length of the approval window it is a session anyone who
can read the file can take instead of the legitimate client. For the same reason the plaintext auth
URL is printed only under `--url-only`, where it is the deliverable — stderr is what an agent
harness captures into a transcript.

On disk it is a **mode-0600 file on Linux, as the default rather than the fallback**. libsecret is
usually present on a desktop Linux and usually absent on the headless box an agent runs on, so
making a keyring the default and the file the fallback would fail exactly where the tool is meant
to work. The trade-off is stated in `--help`, not only here: a session secret on that machine is
protected by file permissions and nothing else. What is stored is a capability-scoped, expiring
session, never a secret key — that never leaves Pubky Ring.

**None of that reasoning transfers to macOS, so that row does not inherit it** (#213). macOS is
the developer's-machine row: there is a human at the keyboard and the Keychain is always there.
`SecureSessionStore` is the seam, so this is a `PlatformModule.jvm.kt` binding chosen by OS and
nothing above it changes — `desktopSecureSessionStore` returns `SecureItemSessionStore` there and
`FileSecureSessionStore` everywhere else. Five things about it are decisions rather than details:

- **`security(1)`, not JNA into Security.framework.** `SecItemAdd` from the binary ties the item's
  ACL to *that executable*, and `loopky update` replaces the executable — so the upgrade users are
  told to run would start prompting for a Keychain password. A subprocess has no such identity.
  It also keeps the native image one file: `ProcessBuilder` needs no reachability metadata, where
  a new JNA surface needs three registrations and is the exact shape that has twice made the build
  emit a second file (§13.2).
- **The payload never appears in `argv`.** macOS lets any local user read another process's
  command line, so `add-generic-password -w <secret>` publishes what it is storing. The write goes
  through `security -i`, which reads its command from *stdin*. The cost is quoting — `-i` splits a
  line the way a shell does — so the session JSON is Base64 first, and a value that would need
  escaping fails the write rather than being mangled.
- **`-T /usr/bin/security` is honest about its ceiling.** It stops the confirmation dialog on
  every read, and therefore anything that can run `security` as this user can read the item. What
  the Keychain buys over the file is encryption at rest, a credential that goes away when the
  keychain locks, and a session that is not in a directory people tar up into bug reports.
- **The file store stays underneath, reached three ways**: the fallback for a Mac whose Keychain
  will not answer (locked over SSH, a CI runner with none), the migration source for every install
  that predates this, and the second thing `clear()` has to empty. One rule threads all three —
  never leave a usable credential in both places, so a successful write clears the file.
- **An explicit `LOOPKY_CONFIG_HOME` keeps everything in it.** The override exists so a container
  or a test can point state somewhere disposable; a Keychain item is not disposable, and one
  shared across every config home would make `LOOPKY_CONFIG_HOME=/tmp/x loopky login` overwrite
  the caller's real session. The Keychain is used only when the resolved home is the platform
  default.

`whoami` therefore reports **both** `config_home` and `session_store`: the rest of the state is
still under the directory, and an agent debugging a box that has lost its session needs to be told
which of the two to look at. `login`'s `stored_at` is the store, not the directory.

**There is no Windows row.** Windows users reach Loopky through the hosted MCP connector (§13.19),
which needs no install. A native Windows row existed briefly (#301) — a DPAPI session store, ACL
owner-only files, `%LOCALAPPDATA%` as the config home, a rename-aside self-update and a VC++
redistributable precondition — and was removed because it cost a `windows-latest` runner on every
PR and a third set of host-specific code paths for an audience the connector already serves.
`git log` holds that code if the decision is ever revisited. Windows is refused at all three ends
below, with a message pointing at the connector and at WSL.

The same issue closes the other half of the macOS row. Only `darwin-aarch64` is built — one row
rather than two and a `lipo`, because no part of the workload that motivated this runs on an Intel
Mac — and an x86-64 Mac used to get *no message*: the JNA lookup missed and the first homeserver
call failed as a transport error, a wrong diagnosis pointing at the user's network. The refusal
now exists at all three ends. `cli/install.sh` refuses `Darwin:x86_64` (and Windows shells) before downloading;
`SupportedHost` refuses at the CLI's command boundary with exit 12; and
`requireSupportedDesktopHost` refuses in `jvmPlatformModule` before `UniffiPubkyClient` is
constructed, which is the end every *other* desktop consumer of `:shared` arrives by. The host
table itself is `DesktopNativeRow`, in `:shared` beside the libraries — one table, because a copy
in the CLI would drift from the one the FFI actually loads.

### 13.6 Which network, and why it must be said out loud

The apps pick the network from the build type — debug is staging, release is production, pinned
and un-overridable (#42). A binary has neither a build variant nor a Settings screen, and the
sandbox it runs in has no `local.properties`. So `--env` / `LOOPKY_ENV`, **defaulting to
production**, for the same reason `PubkyEnvironment.fromNameOrProduction` falls back that way: an
unrecognised value must not quietly point at a network the user does not publish to.

One value, never three flags. `PubkyEnvironment` exists so the Homegate, the default homeserver
and the indexer cannot be configured apart, and there is deliberately no `--nexus-url` beside a
`--homegate-url`.

A session and an environment that disagree is an **error at startup**, code 8, not a warning. The
homeserver half would work either way — pkarr resolves both networks — and only the
indexer-backed reads would be silently wrong, which is §13.3's failure mode. The check fires only
when the session sits on the *other* environment's known default homeserver, which is a fact; it
is not an equality check against `defaultHomeserver`, which would refuse a legitimate self-hosted
one.

### 13.7 Resumability and idempotence

Both are v1 requirements rather than polish, and for one reason: the hourly expiry means an
agent's normal recovery is to re-run the command.

- **`card add` is idempotent by front/back**, image included. Text alone would collapse two cards
  asking the same question about different pictures — a flags deck is exactly that. Rows that
  match are *reported* as skipped, so a caller can tell "already there" from "did nothing".
- **`import --resume` checkpoints against the deck on the homeserver**, not a local cursor file.
  The deck already records exactly which cards arrived, it survives the sandbox being thrown away,
  and it cannot disagree with reality the way a cursor can. It costs one deck read. It is matched
  on the deck's **title**, which is why `--title` is mandatory and never derived from a filename:
  a resumed run has to name the same deck it named the first time.
- **`deck edit` overlays and replaces, and a no-op is not a write** (#222). Editing a deck's
  metadata used to mean `deck delete` plus `deck create --from-file` — a **new deck id**, so every
  `pubky://…/decks/<id>/` link breaks and every card goes back to new in the scheduler, and only
  possible at all if the original card file still exists, which a deck built with `card add` never
  had. It is one `updateMetadata` call: the manifest and the tag records, never the chunks, so it
  costs the same on a 20k-card deck as on an empty one. A flag that is absent leaves its field
  alone (`card edit`'s rule) and an explicitly empty value clears it (`--description=`, which is
  `--back=`); `--tag` **replaces** the set rather than appending, because appending makes "the tags
  are exactly these" unsayable and makes a retry after an expiry grow the list. And an edit whose
  fields all already hold that value writes nothing and reports `changed: false` — a manifest write
  bumps `updated_at`, which is what every follower's "the author published changes" badge reads.
  The language labels a declared pair contributes are reconciled whenever the invocation **names**
  a pair (`--front-lang`/`--back-lang`), not only when the pair moves — restating the pair a deck
  already has is the repair for a deck published before the CLI derived labels at all (#225), and
  the alternative was retyping it to a different *region* of the same language and back, which is
  a trick rather than a command. Reconciling changes no tag when there is nothing to do, and a
  no-op is still not a write. An edit that names **no** pair leaves the labels entirely alone, so
  `--clear-tags` on a language deck stays empty: they are ordinary author-removable tags (§7.7),
  not a reserved family, and that gesture has to be believed. The same rule is why `--tag` on a
  language deck may drop them — the set is exactly what was asked for — and why passing the pair
  alongside puts them back.
- **A declared language pair labels the deck here too, and a deck that declares none is left
  alone.** `deck create` and `import` derive `"spanish"` and the `"language"` umbrella from
  `--front-lang`/`--back-lang` (`deckTags`, §7.7 point 4) exactly as `PublishDeckViewModel` does on
  the pick. The second half matters as much as the first: most decks are not language decks, and
  `LanguageTags.forPair` returning nothing for an undeclared deck is what keeps `"language"` off a
  deck of capital cities. A hand-typed `--tag spanish` beside a declared pair stays one chip.
- **The card-writing rules that can be decided from the cards are checked, not only taught.**
  They were prose in the agent skill and nowhere else, and a dry run of a file breaking five of
  them with every mode on answered `ok`. `CardChecks` (`domain/model`, so an editor can use it too)
  finds a front asked for two answers, a back likewise under reverse, an aside holding a word of
  its answer, alternatives joined by a slash, and an answer nothing typed or spoken could match;
  the CLI reports them as `card_advice` and, on a dry run, a per-stretch `composition`. Three
  decisions. **Advice, never a refusal**: every rule has honest exceptions, and a check that can be
  wrong must not stop a publish. **A prompt's key is its text as written and its picture**, never
  `AnswerMatcher.normalize`: that keeps letters and digits only, which is right for grading and
  makes `C++`/`C#`, two flag emoji and Hindi words differing by a vowel sign one prompt. The aside
  stays in the key too, since it is what tells `começar` from `começar (formal)`. **`card add`
  checks the new cards together with the deck** and reports only findings a new card is part of.
  The one refusal in the change is `--listen`/`--speak` without both languages (exit 2), because
  that is a deck that silently does not do what was asked — and only when the invocation is what
  causes it, so a deck published before the pair existed stays editable.
- **One writer per deck is a file lock, and it is best effort by design.** `DeckWriteLock` holds
  `locks/<deckId>.lock` under the config home around the whole command, the read included, since a
  manifest read before another process's write is the stale copy. A second command waits and says
  so, again every half minute. `import --resume` finds its deck by title, so it takes the lock
  itself once it knows the id and looks the deck up again inside it. It cannot see another machine or another `LOOPKY_CONFIG_HOME`, and a home that cannot hold
  the file runs unlocked: a write must not fail over bookkeeping.
- **`--tag` is folded, and the envelope says what it became** (#479, §7.7 point 5a). `--tag café`
  is stored as `cafe`, and `tags_normalized: [{"from": "café", "to": "cafe"}]` reports it on
  `deck create`, `deck edit`, `import` and their `--dry-run`s — the verification channel has to say
  what was *stored*, and before this the two spellings put two decks on two shelves with both
  commands echoing back exactly what they were sent. A label that folds into `loopky-*` or past 20
  characters is `bad_input` rather than dropped: five tags asked for and four stored with exit 0 is
  a loss nobody goes looking for. `deck edit` also folds the tags a deck already carried, so an
  edit about something else repairs a deck tagged before the fold and names `tags` in `fields`. A
  carried tag that cannot be stored at all is removed and reported as `tags_dropped` plus a note on
  stderr; `tags_normalized` lists only what was kept.
- **`card edit --from-file` is idempotent, which is why it has no `--resume`.** A row already
  holding what it asks for is skipped rather than rewritten, so re-running the same file *is* the
  resume: no cursor to keep, nothing to pass, and no `updated_at` churn on rows that did not
  change. Three properties come with it, all from one 665-row batch that 500'd after 35 writes and
  reported nothing about the 35 (#229). Everything is validated before the first write, so a bad
  row 400 fails with the homeserver untouched rather than 399 rows in. One refused row does not
  end the batch — when a batch fails and the same rows apply singly, the row is not the problem —
  while a failure that will refuse everything identically (expiry, full disk, unsupported host)
  does, as does a run of five, and the result says how many were never reached. And the result
  travels on the failure envelope as `data`, with per-row file line, card id, exit code and
  message. A homeserver 500 is retried twice with backoff before it counts: `withWriteRetry`
  already recovers an expiry, a 429 and an unreachable session round trip (§8.5), and a 500 was
  the gap.
- **`deck create --id` makes a killed create addressable; `--if-not-exists` makes the retry a
  no-op** (#240). This one is reasoned from the failure modes above rather than observed: given the
  hourly expiry and a 2.5 s round trip per command, an agent *will* have a create killed
  mid-flight, and with no client-supplied id its only recovery was `deck list` plus a match on
  title — neither cheap nor race-free — while a plain re-run published a second deck. Two
  decisions come with it. An id that is already taken and no `--if-not-exists` is **refused**
  rather than published over: `publish` replaces the manifest and its whole chunk table, so a
  reused id takes the deck's cards with it, and nothing here prompts, so this is the only place
  that can say no. And a read that failed for any reason other than a miss is rethrown — treating
  an unreachable homeserver as "no such deck" is exactly how this flag would publish the duplicate
  it exists to prevent. `--if-not-exists` without `--id` is a usage error rather than a title
  match, because matching on title is the recovery path being replaced.

  Two more things the check has to get right, both found in review and both silent. **An
  `incomplete` manifest is not a finished deck**: `publish` writes that marker *before* uploading
  chunks, so the killed create this flag exists for leaves one behind — accepting it reported
  success over a deck whose cards were never uploaded and never would be, so it falls through and
  re-publishes instead (chunk writes are idempotent overwrites). And **a deck someone else authored
  does not occupy your id**: `sync` resolves an unknown id's author through the caller's follow
  records before falling back to the session, so a `--id` colliding with a *followed* deck came
  back as that author's manifest — `--if-not-exists` accepting a deck you cannot write, or a
  refusal for an id that was free all along. `publish` was never at risk; it writes under the
  session's pubky and asserts the deck agrees.
- **Batch mutation, not just batch creation.** `card edit --from-file` exists for the same reason
  the surface steers agents away from `card add` in a loop, with more force: editing is what you
  do *after* an import, and it is the shape an agent naturally reaches for. One card write is one
  chunk read-modify-write plus a manifest patch plus a `/session` round trip (#105) either way;
  what a batch saves is the process start, the sign-in and the deck read, which is most of the
  wall clock.

### 13.8 The import format, and the image columns

`loopky import` runs the **app's own parser** — `ImportRepository.parseBulk`, spec §6 separator
rules and §9 edge cases, with the file-sized caps. A deck imported here and a deck imported on a
phone are split identically, which is what "the Android app opens it without a repair step" rests
on.

A tab-separated file with **image columns** takes the other entry point:

```
front <TAB> back <TAB> front_image_url <TAB> back_image_url
```

Splitting that on tabs is reading a format this client defines, not reimplementing §6; the rows
then go through `parseBulkNotes`, which is the same body minus the splitting step. That entry
point exists because dedupe *renumbers* rows, so a picture cannot be re-attached afterwards by the
index it was read at.

**Two tests decide whether a file is in that format, and both are needed**: every non-blank line
has three or more tab fields, *and* every non-empty image column holds an `http(s)` URL. The first
keeps a stray third column from being read as a format. The second keeps a three-column Anki
export — Front / Back / Example sentence, a very common shape — from publishing every card with
`MediaRef.Image(url = "una manzana roja")`, which both apps then try to load as a picture while
the column's real content is lost and `--json` reports success. Every app-side constructor of a
remote image ref takes its URL from a picker; this is the first path where an arbitrary string
reaches one. A file failing either test falls through to the shared parser — the right answer for
`import`, where the file is text somebody wants imported, and the wrong one for
`card add --from-file`, where the four-column TSV is what the user explicitly asked for and a
non-URL is an error.

A JSONL row may also be **the shape `card list --json` emits** — sides as objects, the picture as
`{"url": …}` — so a deck can be read, edited with `jq` and fed straight back. The two shapes
disagreeing was a real cost: answering "has this row already been applied?" needed a shape check
*and* a percent-decode, and getting it wrong silently rewrote all 665 rows on every pass (#229).
The tri-state survives the translation — an absent key leaves the field alone, an explicit null
clears it — and because `card list --json` writes explicit nulls, feeding its output back sets
every field to exactly what it read. The one thing a card file cannot name is a **blob** picture
(`sha256`, no `url`), so those are left unchanged rather than cleared: clearing would strip every
picture off an `.apkg`-imported deck the moment someone round-tripped it.

`--check-images` is the opt-in that asks a host what the string cannot say. Three failures produce
exactly the same silent blank card and no rule over the URL can see any of them: a Wikipedia lead
image that resolves to `.stl` or `.webm` behind an ordinary-looking address, a renamed or deleted
file, and a host refusing an unfamiliar client. One `HEAD` per **distinct** URL catches all three.
It warns and never refuses — a host having a bad minute must not be able to fail an import — and
it sends a real user agent, because `403 Please set a user-agent` is Wikimedia's answer to a
generic client and is the very failure it exists to catch. What it does *not* report is the point:
a URL that answers 2xx with an image type produces no row, since a finding buried in 900 lines of
"this one is fine" is no better than no check. **Nor may a finding be buried in 432 lines of
`429`**, which is what shipping it at eight requests in flight produced on a 475-picture deck: the
check rate-limited itself, called every throttled answer a broken picture, and scrolled the run's
one real finding off the screen (#257). Three fixes, and the first two are the load-bearing ones.
"Wrong" and "could not be checked" are now separate answers — a `429`, a timeout or a `5xx` says
nothing about the picture, so it is `unverified` in `--json` and counted apart in the summary. The
default concurrency is **3**; measured against
`upload.wikimedia.org`, more in flight is *slower* as well as noisier (100 URLs: 32 s at three,
42 s at six; 250 came back 250/250 clean in 83 s), so `--check-images-concurrency` exists for a
host that is not Wikimedia rather than as a speed dial. A `429` that arrives anyway is the
**host's** to pace, not the URL's (#454): retrying each URL on its own clock sends the whole burst
back together, so 650 URLs at eight in flight ended half unverified. The first `429` moves every
remaining URL on that host into one lane — wait `Retry-After` or a doubling back-off, whichever is
longer, then one request at a time. Other hosts keep their pace, which holds only because the
concurrency permit is taken per request and never across a wait: held for the whole probe, three
URLs queued on the slow host's lane starve everyone else. Waiting that draws nothing but `429`s
is budgeted at two minutes a host, because this runs in front of a write, and any real answer
resets it — a total would cut off a 650-URL list on a host that was answering all along. `card check-images <deckId>`
runs the same probe over the pictures a deck already has and writes nothing, which is what makes
an unverified answer something to finish rather than to redo by hand. And neither bucket prints more than 20
lines on stderr, with the static advice held back and printed **after** the network block, because
what a string is knowably wrong about survives a noisy run only if it is last — capped there too,
since each entry is several lines and a deck of 1210 bad widths would bury the block just capped to
stay readable. That cap is only safe because the advice also travels in `--json`, as
**`image_advice`** rather than as rows in `image_checks`: it is reported whether or not the flag
was passed, and folding an always-on finding into the opt-in flag's field would change that field's
meaning under the same schema version. It is on every command that writes a card, not only
`import` — `deck create --from-file --dry-run` is *documented* as the pre-flight for a file about
to be published, so an envelope there carrying the opt-in network findings and omitting the
always-on knowable ones is the gap in the wrong place. Collecting it also fixes the ordering and
the cap for those three commands, which printed one multi-line note per row as the file was parsed,
ahead of the probe's block. It is grouped **by URL** for the reason `--check-images` asks about one
— the same broken picture on forty cards is one thing to fix, and forty copies of the same
paragraph would be the redundancy this whole change set removes, reappearing in the array that
replaced it — with the per-card labels kept as a `where` list rather than deduplicated away.

`card list` pages over the **chunk table** rather than the deck: `--limit`/`--cursor` fetch only
the records a page needs, and `--missing-image`/`--has-image` narrow what comes back. There is no
server-side filter to offer instead — the homeserver stores opaque records and Nexus indexes tags,
not cards — so a filter without `--limit` saves the output and the caller's work, not the fetch.
A cursor is a place in the deck rather than a snapshot of it: one naming a chunk compaction has
since folded away resumes at the next one that exists (§8.4).

The columns are there from day one because they close the gap neither bulk path can express: both
`.apkg` and TSV carry an image only when a field is *nothing but* that image
(`AnkiField.imageSrc`), so "this side has text **and** a picture" had no representation, and ~190
pictures had to go through the card editor by hand even though the decks imported in one shot.
Since #167 an image can be a remote ref — a URL, no bytes on the wire, no media quota — which is
what makes fixing it cheap.

### 13.9 Anki `.apkg`, headlessly

Bulk Anki import is the most CLI-shaped job there is (#46), and it is why a JVM `ApkgReader` actual
was on the critical path rather than a nice-to-have — the field notes behind #54 are eleven AnkiWeb
decks imported by driving a phone with `adb`. #208 built the reader; #211 gave it an entry point.

**One verb, not two.** `import` sniffs the operand — extension, then the zip magic `ApkgReader
.canRead` reads from four bytes, the same order `readCardFile` picks its format in — and routes to
the shared reader or the paste parser. Both converge on `parseBulkNotes`, which is §13.8's rule
rather than a coincidence: every import source reuses one spine, and that entry point exists for a
source that knows its own structure. The extension is the *stronger* test on purpose, so a file
named `.apkg` that is not a zip fails as an `.apkg` rather than as "nothing importable". `.apkg`
cannot arrive on stdin at all, because a SQLite driver opens a path.

**The field picker, as a flag and a dry run.** `readNotes(path, mapping = null, …)` calls
`chooseDefaultFields`, which scores fields on what is in them; the app's answer to disagreeing with
it is a picker screen. Here it is `--front-field` / `--back-field`, taking a field's name or its
**1-based** number — 1-based because an unnamed field arrives from `RawCollection.fieldNames`
labelled "Field 1", and a surface where `Field 1` is `--front-field 0` is a trap. Naming a field
costs a second pass over the archive, which is the app's design too ("a second pass over an already
spooled file, not a second pipeline"): field *names* are only knowable by reading the collection,
so a name cannot be resolved before the first read. That probe pass discards its blobs, so the cost
is a re-read rather than a second copy of the deck's media in heap.

**`--dry-run` is `--json`-as-verification-channel applied to the import where guessing wrong is
likeliest.** It reports the field names with a real sample of each, the note count, the chosen
mapping, the drop breakdown and the image spend, and writes nothing. It deliberately requires **no
session** — reading a local file is not a homeserver operation, and putting a sign-in between an
agent and the check that stops it publishing 9,213 cards of database ids (#96) inverts the point.
It is also where `--title` stops being mandatory, since a preview is frequently what decides it.

**The drop accounting reaches the envelope**, which is most of the value of doing this on a CLI:
`ApkgDropped`'s `empty` / `halfEmpty` / `missingMedia`, `noteCount`, `imagesImported`,
`imagesSkipped`, `reversible` and `isLegacyStub` all travel on the result, not only on a dry run.
#96 exists because those counts were computed from rows that no longer existed.

**This is the one command that uploads bytes, and it uploads them uncompressed.** Everywhere else a
card's picture is a remote ref (#167) — a URL, no quota. An `.apkg`'s pictures are blobs written
against the 1 GB allowance §8.5 describes, with no endpoint that reports what is left and a 507
that is terminal. And the CLI cannot re-encode them: `JvmMediaProcessor` reaches `javax.imageio` and
therefore AWT, which is what makes `native-image` ship five JDK `.so`s beside the executable
(§13.11) — so the binding is `PassThroughMediaProcessor` and the `.apkg` path does not reach for it
at all, taking the reader's `compressImage` parameter directly. A phone sends 1024px JPEG where this
sends the original. So the byte total is reported before the spend and warned about on stderr in
both modes, and that is the whole mitigation: there is no "compress it anyway" available.

Three consequences of that upload worth not undoing. Blobs are **memoised per run**, because
`MediaIndex` hands back one `DraftCardImage` per distinct `src` and a picture on forty cards must
cost one write. A failed publish of a **new** deck sweeps what it uploaded, since media goes up
before the manifest exists and orphans it otherwise — but a failed `--resume` **append does not**,
because blobs are content-addressed per deck and the shas this run wrote are the shas the already
published cards point at. And `--resume` on an image-heavy `.apkg` re-uploads the archive's blobs:
`identityOf` distinguishes cards by their image's `sha256`, so deciding whether one is already
published needs the sha, and the sha needs the upload. Bounded (500 pictures, memoised) and
quota-neutral (same digest, same path), but not free in wall-clock on an hourly session.

**Anki's deck description and note tags are reported, never adopted.** The description is "Please
see the shared deck page for more info" on every AnkiWeb deck, and a tag is a **public** record
Nexus indexes network-wide (§7.7) — neither is something a headless client should write on a deck
nobody asked it to. `--description` / `--tag` are the channels. A reversed note type *does* set
`--reverse` by default, because that is a fact about the deck rather than a label on the network.

**The three `ApkgFailure` reasons keep one exit code and three messages.** `BadInput` (9) already
means "an input file could not be read, or held nothing importable", which is true of a zstd
`collection.anki21b`, a legacy-stub-only export and a corrupt zip alike; what differs is the advice,
and that is what `ApkgFailure` exists to carry. Adding codes would have split a category that is
genuinely one — every one of them is "give me a different file" — while leaving an agent to branch
on which flavour of unusable it got.

### 13.10 Login on a machine with no phone in it

`beginSignIn(returnToApp = false)`. The mobile flow appends Ring's `x-success`/`x-cancel`/
`x-error` callbacks so Ring can deeplink back into the app; a CLI must not, because there is no app
to return to and a dangling `x-success` pointing at `loopky://` bounces the user into Loopky on
their phone after a desktop login. Nothing else about the flow changes: the session still arrives
over the relay in phase 2.

The URL is printed as a terminal QR — one text row per two module rows, with `--qr-out FILE` for a
PNG and `--url-only` for a box whose output is going into a log. Two things about the rendering,
both of which produce a code no scanner will read when they are got wrong.

**Every module is a colour, not glyph ink.** The cell is always `▀`, foreground the top module and
background the bottom one. Choosing `█`/`▀`/`▄`/space against a fixed background is the obvious
shape and it is broken: a terminal fills a cell's background across the whole line box but draws a
block glyph at the font's ink height, so Terminal.app's 28px line against a 22px glyph left a 6px
stripe of background at every text-row boundary. That cut the top-left finder's 98px bar into three
22px pieces, and finder detection is run-length ratios — Pubky Ring saw nothing at all. Painting the
pair as foreground/background makes a run of dark modules a run of dark *backgrounds*, so only a
light/dark boundary inside one cell still rides on the glyph. iTerm2, Kitty and WezTerm special-case
U+2580 and fill the cell, which is why this only ever showed up on Terminal.app.

**Black-on-white explicitly, from the 256-colour cube.** A terminal's own theme is unknown and
frequently dark, so drawing in the default foreground produces an inverted code. Indices 16 and 231
rather than ANSI 30/47 because 0–15 are exactly the range themes remap — the theme in the report
above painted "white" at 78% grey.

Two constraints worth knowing. `GRANT_AUTH_FLOW` in the FFI is a **single global slot**
(`static GRANT_AUTH_FLOW: Mutex<Option<…>>`), so there is one in-flight auth per process — fine
for a CLI invocation, relevant the moment anyone wraps this in a daemon serving several agents. And
`awaitAuthApproval` *takes* that slot. A relay poll that dies mid-wait is resumed inside the FFI on
the **same** channel (`grant_resume.rs`): the relay inbox is store-and-forward and holds the
approval for ~5 minutes, so the code already on screen stays valid and nobody approves twice. It
resumes only when the failing URL is the relay's own — a failure in the homeserver exchange comes
after the approval was ACKed, and a restored listener would wait on an empty inbox forever. It
rides out an outage for up to 90 seconds — measured on the emulator: after a 20-second network cut
the system resolver kept failing for another ~43 — and stops at 170 seconds. The app sets no
deadline of its own: a timeout cannot interrupt the blocking call, and the three-minute one it used
to have threw away approvals that arrived after it (#299); after 90 seconds the screen says it is
still waiting instead, with Cancel. A failure that surfaces is final: recovering means running
`loopky login` again, which mints a new secret and a new code.

**`--timeout <seconds>` bounds the wait, and the reason it lives inside the process is the
cleanup** (#240). Without it the only tool an unattended caller had was `timeout -s KILL`, which
skips the shutdown hook that deletes a `--qr-out` file — leaving a live auth URL on disk, the
failure the 0600 mode is only half of. Exit 13, its own code: nothing was signed in and nothing was
stored, which is not what 5 (the relay was unreachable) says.

It is **not** `withTimeout { complete() }`, and that is worth writing down because the wrong
version passes every test that checks the exit code. `complete()` blocks in the FFI on a
`Dispatchers.IO` thread, and `withContext` does not hand control back until its body returns:
measured, a 300 ms timeout around a 5 s blocking call returned after 5 s. So the await runs on a
daemon thread of its own and the timeout is applied to a `CompletableDeferred`, which is a real
suspension point. The thread is left parked in a native call nothing on this side can interrupt;
the process exits immediately after. `LoginTimeoutTest` asserts the wall clock for that reason.

### 13.11 Native library and packaging

`libpubkycore` ships **inside a jar** per host, under JNA's own resource layout
(`linux-x86-64/libpubkycore.so`, `darwin-aarch64/libpubkycore.dylib`), which `Native.load` extracts
at runtime. Nobody installing the CLI fetches a native library by hand or sets
`-Djna.library.path`. The jars are published by the fork (§7.4).

`UniffiPubkyClientJvmTest` is what proves a row actually loads. The 1,271 shared tests run against
`FakePubkyClient` and pass identically on a machine where the directory is empty, the architecture
is wrong, or the file is one level off — none of which surfaces until the first homeserver call,
as an ordinary-looking transport error.

**What ships is a GraalVM `native-image` binary** (#210): one file, no runtime, ~5 ms to answer
`--version` where the jar takes ~50, and nothing installed on the machine it lands on. That last
property is the primary constraint rather than a footnote — for a cloud sandbox, non-root as often
as not, ephemeral, configured by a setup script, `curl -fsSL … -o ~/.local/bin/loopky && chmod +x`
is one line and needs no root, and "install a JDK" is exactly what a one-line install cannot be.
`jlink` was the fallback and was not needed.

**JNA was the sharp edge and the whole of it.** The library extraction described above is
reflective resource loading, which is the one thing a closed-world image has to be told about
explicitly. Three registrations carry it, in
`cli/src/main/resources/META-INF/native-image/…/loopky-cli/`: the `.so`/`.dylib` as an embedded
resource, JNA's `Structure` subclasses and `Callback` interfaces for reflection and JNI, and
`UniffiLib` as a **dynamic proxy** — which is what `Native.load(name, Interface::class.java)`
actually returns. They were collected with the tracing agent against a *real* homeserver, since
`FakePubkyClient` never loads a library. Everything else was ordinary: kotlinx.serialization is
compile-time, Koin's DSL is explicit constructor calls, and nothing scans the classpath.

The community reachability-metadata repository is **off**, which is worth recording because
switching it on is the obvious first move. Its JNA rows turned out to be a subset of what the
agent had already recorded, and enabling it pulled `java.awt` into the image — see below.

**"One file" is a property that has to be enforced, not assumed.** `native-image` does not fail
when it cannot fold a JDK native library into the executable: it emits the library *beside* it and
reports success. Anything reaching `javax.imageio` pulls in AWT, and on Linux the output becomes
eight files including `libawt_xawt.so`, an X11 library, in a sandbox with no display. The build is
green, the tests are green, and the one-line install is dead. `:cli:checkNativeImageIsOneFile`
fails the build instead, and it has already caught this twice — the `--qr-out` PNG writer (now ~30
lines of chunk-and-CRC in `TerminalQr`, because a QR code is the one image needing no image
library) and the Koin binding for `MediaProcessor` (now `PassThroughMediaProcessor`; a card's
picture here is a URL, so nothing is ever decoded).

Two build flags are load-bearing for a *downloaded* binary. `-march=compatibility`, because
`native-image` targets x86-64-v3 by default and a v3 binary dies with SIGILL on a host without
AVX2 — a CPU nobody chose. And the Linux binary is built inside `ubuntu:22.04` rather than on
whatever runner is current, because a native image links against its builder's glibc and the floor
is not ours to pick: `libpubkycore.so` already needs GLIBC_2.34. Newer builder, narrower audience,
with `version 'GLIBC_2.39' not found` as the only clue.

**There is no start script any more, so `RUST_LOG` is set through libc.** The jar's script exports
`RUST_LOG=warn` in one line of shell; a binary has none, and a process cannot change its own
environment through `System.getenv` — that map is a copy, and Rust reads the real `environ`. So
`RustLog.kt` calls `setenv` through JNA, which is already linked in for the FFI. Without it the
SDK's own tracing writes ANSI-coloured INFO/DEBUG lines to stderr, interleaved with the QR code,
on the channel an agent harness captures.

**The host matrix is refused at start-up rather than at `Native.load`**, and this is the reason
exit code 10 exists. An unshipped host does not merely fail vaguely: JNA throws
`UnsatisfiedLinkError("… not found in resource path …")`, and `isNotFound()` matches those two
words, so the classifier answers **6, not found** — an agent is told the deck it asked for does not
exist, on a machine that could never read one. `SupportedHost` checks the pair before Koin starts
and says which host it is and why there is no build for it. It matters most for the *jar*
distribution, which is architecture-blind and runs anywhere a JRE does.

The jar distributions remain, and are **per row**: `linuxDistTar` and `macosDistTar` each carry
one `libpubkycore`, where `distTar` carried both and a Linux box hauled 11 MB of macOS dylib it
could never load. They need a JRE 17, but they can be built for **any** row from **any** host,
which a binary cannot — `native-image` does not cross-compile, so the release runs one job per host
and the Linux one runs in a container.

`-march=compatibility` is gated on `jnaPrefix.endsWith("x86-64")` rather than on the Linux row by
name: its reason is arch-shaped — a *downloaded* x64 binary must not SIGILL on a host without AVX2.

Two hosts are refused, both by decision. An **Intel Mac**: one `darwin-aarch64` row and no `lipo`
(#54). **Windows**: no row at all; the refusal points at the hosted connector and at WSL, where the
Linux build runs unchanged.

### 13.12 Knowing the client is stale, and one command to stop being it

The two apps get updates from a store. `loopky` is installed by a `curl` into `~/.local/bin`, baked
into a container image, or dropped into a sandbox by a setup script — and **none of those paths
ever comes back to check** (#209). For an ordinary tool that is a distribution problem. Here it is a
correctness one, for two reasons specific to this client: `--json` is a *versioned API surface*, so
a consumer branching on `schema: 1` has to be able to find out that 2 exists; and the homeserver
layout moves, so an old binary writing an old shape is exactly the "decks the apps cannot open"
failure the shared-logic route was chosen to avoid. Sharing the code stops helping the moment the
binary is stale. And the audience cannot notice on its own — an agent in an ephemeral sandbox has
no scrollback and no memory between tasks, so "the user will find out" is not a mechanism.

**The check reports and never acts.** A newer release arrives on stderr as one line, and in the
`--json` envelope as `update_available` — null when there is nothing to say, and otherwise an
object carrying `version`, `schema` and `schema_changed`. Never on stdout: one extra line there
makes `--json` undecodable, which is the rule everything else in the client follows. A nullable
object rather than a boolean because a caller branches on truthiness either way, and because a
schema bump is a *different severity* from a version bump — a newer CLI at the same schema is a
convenience, a newer CLI at a different one means the reader's parser may be wrong. That answers
the "should a schema bump be louder" question with a field rather than a second one.

**It points at the release page, not at the API.** `releases/latest/download/latest.json`, which is
the same path `cli/install.sh` fetches the binary from — so an allowlist that permits *installing*
`loopky` permits checking for it, and the check adds no host to anybody's proxy configuration. The
GitHub REST API was the obvious alternative and is worse on both counts: one more host, and an
unauthenticated rate limit. The manifest is generated by the release workflow **from the binary it
just built** (`--version` is parsed for the schema) rather than from a source constant, so it
cannot announce a version or a schema the artifact beside it does not answer with.

**Three properties make it safe to leave on.** It runs concurrently with the command, so on the one
invocation a day it actually goes to the network it overlaps a homeserver round trip rather than
adding to it, with a 2-second budget. The answer is cached for a day beside the session
(`update-check.json`) — and a *failed* check is cached too, or a box with no egress pays a DNS
timeout on every invocation, which is precisely the cost an agent doing 200 writes notices. A
failure moves the timestamp but **keeps the last answer**: a release that was published stays
published, so a wobble must never leave the client knowing less than it did a minute ago. And
every failure path returns "nothing to say": no egress, an allowlist proxy, a rate limit and a
release with no manifest on it yet are all ordinary here, and none is a reason a `deck create`
should not happen. `--no-update-check` / `LOOPKY_NO_UPDATE_CHECK` switch it off entirely.

**`loopky update` replaces the binary, and refuses wherever the file is not ours.** It is the one
command that fetches an executable and then runs it as the user, so it verifies the download
against the `.sha256` published beside it and **refuses on a mismatch or a missing digest** —
where `install.sh` degrades to "digest NOT checked" on a minimal host, because there the
alternative is a plain `curl` with no check at all, and here the alternative is simply not
updating. The write is a temp file in the same directory and an atomic rename, so a killed process
cannot leave half an executable under a name the next command runs.

The refusals are the interesting half. A Homebrew Cellar file, a `dpkg`-owned `/usr/bin/loopky`, a
container layer and the jar distribution's directory are each detected and answered with *their*
upgrade command (`brew upgrade`, `dpkg -i`, `docker pull`, re-download) — overwriting one leaves
the package manager describing a version that is no longer installed, and the next reinstall
silently reverts the update. That refusal exits **11**, never 0: an agent that asked for an update
and got a zero would carry on believing it had one, which is the exact failure the check exists to
prevent. The image sets `LOOPKY_CONTAINER=1` so it says what it is rather than being guessed at,
and the *check* still runs there — an image pinned to an old tag in a long-lived sandbox is
precisely the stale-client problem, and naming the right command beats silence.

**Only a downloaded file in a directory the user owns may self-update.**
`Installation.canSelfUpdate` also requires a known path: `/proc/self/exe` first, `ProcessHandle`
for macOS, and null rather than a guess — the consumer of that answer writes 60 MB over a file.

The bytes are **re-hashed from disk** before the swap rather than carried over from
memory: `fetchVerifiedBinary` proved the download matched its published digest, and this proves what
*landed* is what was downloaded — which is what catches a short write, a directory somebody else can
write to, or an anti-malware product that quarantines a freshly written executable in the moment
between the write and the rename.

**The installer itself is a release asset**, at the tag, and the documented one-liner fetches it
from there rather than from `raw.githubusercontent.com/.../main/cli/install.sh`. Piping `main` into
`sh` makes the one command that runs unreviewed shell as the user track a moving branch, while
every artifact it installs is pinned to a tag.

### 13.13 Tab completion, generated rather than shipped

`loopky completion bash|zsh|fish` prints a completion script on stdout. Four decisions in it.

**It is generated from a table, not checked in as three files.** `CommandSurface.kt` describes the
commands, their options and what each option accepts; the three generators read that and nothing
else. Checked-in scripts would be right on the day they were written and wrong from the first flag
added afterwards — in the direction nobody notices, because a completion cannot fail loudly. It
offers a flag the parser refuses, or stays silent about one that works, and the user shrugs and
types it out. `CompletionTest` holds the table against `Args.SWITCHES` and against the usage
block, so a new flag that nothing describes fails the build instead. The `.deb` and the Homebrew
formula generate their copies by *running the binary they are packaging*, for the same reason.

**Nothing it offers touches the network.** The obvious next feature is completing a deck id after
`deck show`, and it would put a homeserver round trip on a keypress: a tab that hangs for a second
on a good network and forever on a dead session, in the one place the user cannot interrupt
without losing the line. Deck ids are `Operand.Opaque` — zsh and fish name the word, and offer
nothing. A test asserts no generated script contains an address.

**`completion` runs before Koin, beside `update`, and with the update check off.** Before Koin
because generating a static string must not depend on `libpubkycore` loading — a host outside the
shipped matrix can still install completions. With the check off because the script's documented
home is a line in `.bashrc`, which puts this command in the path of every new shell; the check is
awaited before exit, and a terminal that opens a second slower once a day is a bug nobody would
trace back to a completion script.

**Each script walks the line rather than counting words.** `loopky --env staging deck create` is
legal, so "the command is the first one or two words" reads `staging` as the command and completes
nothing. All three step over every option and the value it consumes. fish's own
`__fish_seen_subcommand_from` has the same flaw one layer up — it answers yes to a word anywhere
on the line, including one that is an option's *value* — so the fish script computes the command
itself.

The installer only *mentions* completions. Enabling them means writing to a shell rc file or a
system directory, and an installer that edits `~/.bashrc` behind you is one you cannot cleanly
undo — on a box where the whole install is "copy one file", that is the wrong trade.

**`loopky commands --json` is the table's second consumer, for the reader that is not a shell**
(#240). To construct a valid invocation, an agent driving this binary read the `USAGE` constant out
of the repository, because parsing prose was easier than parsing `--help` — a fine outcome for
somebody with the source checked out and no outcome at all for an agent holding only the binary,
which is this client's whole audience. So the same table emits every verb, the operands it takes
**and their arity**, its flags and whether each takes a value, whether it needs a session, and the
exit codes it can produce. `loopky --help --json` prints the same thing, and it runs before Koin
beside `completion` for the same reason: a table this binary was compiled with must not depend on
`libpubkycore` loading.

Two shapes follow from it. `Operand.Opaque` holds a *list* of names rather than the string
`"deckId cardId"`, because arity is part of the surface and `card edit`'s second word is optional.
And a command's exit codes are **derived** from three declared facts — `needsSession`, `writes`,
`local` — rather than listed by hand, so they cannot drift as commands are added. The derivation
over-lists rather than under-lists where it is unsure, because an agent that meets a code it was
not told about has no rule for it. The *absences* are the useful half: `tag trending` never
answering `session_expired` is how a caller knows not to sign in before calling it.

### 13.14 `batch`, and the 2.5 seconds before anything happens

Measured on the native binary, warm, macOS arm64 against staging (#240): `--version` is 0.00–0.02s,
so `native-image` is doing its job and process start is **not** the cost. `whoami` is 2.40–2.63s
and `deck list` 3.09–3.17s. The binary starts instantly and then spends two and a half seconds
before it does anything — invisible to a person, and about two minutes of pure session overhead for
an agent driving fifty single-card operations. It is §13.7's "one card edit = one round trip"
measured from the other end.

The bulk-file paths already amortise that where they apply. What had no amortised form is a
**sequence of different commands** — create a deck, add cards, edit two, read them back — which is
the shape an agent actually produces. `loopky batch` is that shape: one process start, one FFI
load, one session, and the repositories' per-session cache warm across the whole run. Measured on
staging, six operations took 28.7s and 29.4s as separate invocations against 10.6s and 11.0s as one
batch; eight read-only operations, 26.9s against 8.7s.

**"One session" is a property that had to be built, not one that fell out.** Every homeserver arm
goes through `authed`, which resolved the session on every call, so the first version of this
command collapsed only process start and the FFI load while its own header claimed all three. Under
`LOOPKY_SESSION` — the documented way an agent runs this — that was an `adoptSession` →
`revalidateSession` **homeserver round trip per operation**; without it, a `sessionStore.load()`
each, which on macOS forks `security(1)` (§13.5). `SessionCache` resolves once and the batch arm
passes the same instance down. It is safe to memoise for exactly the reason the command exists: a
process has one session for its lifetime, since `login` and `logout` are separate invocations and
neither may appear inside a run.

Four decisions.

**Every line goes back through `dispatch`.** A line is `{"argv": [...], "id": "..."}` (or the bare
array), parsed by `Args` and handed to the same `when` a command line reaches. So a batch cannot
accept a flag the CLI does not have, cannot spell a verb differently, and cannot drift. `Batch.kt`
knows nothing about Koin — `Main` passes the dispatcher in as a lambda, which keeps §13.15's "one
function per command taking plain values" intact.

**It is not transactional, and does not pretend to be.** The homeserver offers nothing to roll back
to. So the whole file is validated before the first operation runs — a malformed line 400, **and a
verb this binary does not have**, both fail with the homeserver untouched rather than 399
operations in. That second half is why `CommandSurface.kt` is the authority on what may appear in a
batch: `notBatchable` sits on the table entry, the runner validates against it, and `commands
--json` draws `batch`'s own relayed exit codes from the same list, so a second list kept beside the
runner would make the published surface wrong the moment the two disagreed. A failed operation does
not end the run unless `--stop-on-error`, and the result — on the failure envelope too — says
exactly which operations landed. Re-running is the recovery, which is what §13.7's idempotence is
for.

Three things the streaming had to get right, all found in review. An operation's rendered result
goes to **stdout** in the human mode — it went to the `note` sink, which is stderr, so
`loopky batch ops.ndjson > out.txt` captured the summary line while every actual answer went to the
terminal, against the contract at the top of `Main.kt`. Each operation's envelope carries
**that operation's** `ok`, not a hardcoded true — `eventEnvelope` was written for `login`'s
`auth_url`, which cannot fail, and branching on the envelope is the obvious way to read a stream of
them. And `--json` is threaded into `dispatch` as a parameter rather than read off the `Args` it is
handed: a batch operation's `Args` comes from a JSON `argv` array and never carries the flag, so
deriving it there printed a 20,000-card import's whole progress stream to stderr in exactly the
mode that suppresses it.

**The exit code is the first failure's, never the batch's own.** `session_expired` and
`storage_full` say entirely different things about whether re-running the file is worth anything,
and a code meaning "some operation failed" would hide both.

**One session for the run means one hour.** Nothing here renews anything (#165), so a long batch
hits the expiry exactly where a long sequence of separate commands would. That is the pressure
§13.15 names: a process that outlives one command is the natural place to renew a session, and
`batch` is the closest this design gets without becoming one.

### 13.15 Shape for a second front end

The chat-only audience — Claude's analysis tool, ChatGPT's code interpreter — has no shell and no
network egress, so a client needing a homeserver, a relay and DHT resolution cannot function there
under *any* packaging. For that audience a remote MCP server is not a later evolution of the CLI;
it is a **parallel channel** and the only integration that exists.

The command layer is therefore shaped to be wrapped: one function per command, taking plain values
and returning its `--json` shape, with **no logic in the arg parser**. `dispatch` is a `when` over
verbs and nothing else. An MCP server should be a binding over those functions rather than a
second implementation of them.

**Those functions are a library module, `:cli-core`, and `:cli` is a front end over it (#488).**
An MCP server cannot depend on an application module, and should not pull in what `:cli` also
holds: `Main`, the native-image metadata, install and update, completions. The rule for the line
is *anything a hosted server would call goes in `:cli-core`; anything about being a terminal
binary on someone's machine stays in `:cli`*:

- `:cli-core` — the deck, card, import and tag commands (`Decks`, `DeckCreate`, `DeckEdit`, `Cards`,
  `CardList`, `Import`, `ApkgImport`, `ImageProbe`, `Tags` …), and the types they answer in:
  `CommandResult`/`result`/`cliJson`, `CliError`/`asCliError`/`ExitCode`, `Args` and
  `requireUsableOperand`, the views, `DeckWriteLock` and `CliEnvironment`. Also
  `generateCliVersion`, because the image prober sends `CLI_VERSION` as its User-Agent, and the
  command table (`CommandSurface.kt`) with `requireKnownOptions`, since #214: the table is data
  about the commands that both front ends read, and the validation beside it is the one every
  front end has to run. It depends on `:shared` and kotlinx only — **no Koin**: callers hand the
  commands their repositories.
- `:cli` — `Main`/`dispatch`, the Koin start-up and the session (`startCli`, `SessionCache`,
  `requireSession`), the envelopes and `StdoutGuard`, `login`/`logout`/`whoami` (sign-in by QR is
  the human-in-the-loop path; a server signs in another way), `doctor`, `update` and install
  detection, `batch`, completions, `commands --json` and the near-miss hints over the table
  (`CommandLineHints.kt`).

Three things not to undo. The packages did **not** move — `com.github.jvsena42.loopky.cli…` in
both modules — because the reachability metadata under `cli/src/main/resources/META-INF/
native-image/` names classes, and a renamed one drops out of it with nothing reporting it. The
commands still take `Args` rather than plain values, so the "plain values" above is looser than it
reads; narrowing the signatures is for when `:mcp` needs it, not part of the move. And
`CommandSurface` moved down with `:mcp` (#214): it is the authority `commands --json`, the
completions, `batch`, `AgentPluginTest` **and** the MCP tool list are checked against, and a
table two front ends read belongs in the module both depend on.

Whether such a server is hosted — and therefore holds users' session secrets, with everything that
implies — or runs on the user's own machine over stdio is open. Finding 1 pushes the same way for
a different reason: a process that outlives one command is the natural place to renew a session
before it expires, which a per-invocation CLI can never be.

### 13.16 Saying what was wrong, at the moment it can still be fixed

Three of this surface's rough edges came from the same place: an agent built three decks with it
and each cost it a round of guessing (#257). None was a bug — every command did what it said —
and all three were the client failing to say something it knew.

**A flag a command does not take is refused, by name.** The parser accepts any `--long` it sees,
so `import --dry-run --check-images --from-file deck.tsv` parsed, silently dropped `--from-file`,
and failed with "Missing \<file\>" followed by sixty lines of manual. Nothing in that output named
the flag. `Args.requireKnownOptions` now checks what was typed against `cliCommands()` — the same
table completion and `loopky commands` read, so it costs nothing to keep true — and the message
names the flag, says which command it belongs to, and for the one substitution worth spelling out
(a path-taking flag on a command whose file is an operand) says so outright. A usage error is
followed by that command's help alone (`commandHelp`, from the same table), not the whole usage
block: a terminal keeps its last lines and an agent capturing stderr reads the tail.

**`--dry-run` goes through the command's own path.** It existed only on `import`, so pre-flighting
a `deck create --from-file` meant running `import --dry-run` over the same file — a *different*
parser, which is why the two disagreed about a well-formed four-column TSV. It is now on
`deck create` and `card add` too, each stopping just before its own write; unlike `import --dry-run`
those two need a session, because what is worth checking there — is this id free, is this row
already in the deck — is a homeserver read. The exception is `deck create --dry-run` without
`--id` (#367): a minted id cannot be taken, so it runs with no session and says so in `id_checked`. `deck create --dry-run` answers the first in `created`:
`true` for an id that is free, `false` for one already taken, so that field plus `dry_run` makes
all four outcomes distinct. Reporting `false` for both preview branches left the one question
`--id X --if-not-exists --dry-run` is asked with nothing able to answer it. Relatedly, the reported `separator` no longer says
`"none"` for that TSV: both structured entry points stamp `Separator.Tab` on a draft, so the draft
cannot tell an `.apkg` (never split) from a four-column file (split on tabs), and `ParsedSource`
carries the answer instead.

**`card add --from-file` appends in groups of 100.** One `upsertCard` per card is a chunk write
plus a whole-manifest read-modify-write each — 170 cards took ten minutes and printed nothing until
the end, where `deck create` writes 1210 in seconds. It goes through `appendCards` now, the same
call `import --resume` uses and for the same reason (§13.7), and reports `N/M` as it goes: 170
cards measured at 7.9 s. Groups rather than one call for the whole file, because a group is what
survives a failure — an append is all-or-nothing, so a batch that dies partway leaves every
completed group on the homeserver and re-running skips them. A failed group is **not** retried
in-process: `appendCards` writes its chunk records before patching the manifest and refuses an id
already in the target chunk, so a second attempt reads its own cards back and fails an assertion.
Re-running the command is the recovery, and the dedupe reads chunk *records*, so cards a
half-finished append left behind are seen and skipped.

The rest were documentation the binary already knew: `1920` belongs in the Wikimedia thumbnail-width
list (measured — 800, 1600 and 2560 answer 400, 1920 answers 200), an undecodable format is matched
on the **final** extension only so a rendered `…/Cell.tif/lossy-page1-500px-Cell.tif.jpg` is the
ordinary JPEG it is, the width rule reaches `thumb.wikimedia.org` because that is the host the
`imageinfo` API hands back, and `--help` now shows the `--json` envelope's shape — `data.cards[]`,
with `front` an object carrying `.text` — since two failed parses is what discovering that costs.

### 13.17 Behind an allowlist proxy (#212)

The question was whether the client can run over HTTP alone to a known set of hosts. **It can**,
measured rather than read, in a container whose only egress is a Squid allowlist and everything
else — UDP included — is dropped rather than refused (`cli/sandbox-sim/`):

- **pkarr needs no UDP.** Resolution races the DHT against the HTTP relays (`pkarr.pubky.app`,
  `pkarr.pubky.org`), and the relays answer alone in ~0.7s — the same as on an open network.
  The FFI drops the DHT entirely when an HTTPS proxy is configured (pubky-core-ffi-fork#10),
  because all it did there was log an ERROR every two seconds onto the stderr of every command.
- **The homeserver is a fixed name after all.** Its pkarr record names a direct address *and* an
  ordinary domain (`homeserver.pubky.app` for production). `pubky` probes the direct address for
  1.5s — the probe does not go through the proxy, so a sandbox always fails it — then falls back
  to the domain over ordinary TLS and caches the choice for 60s. The cache lives in the SDK
  client, which dies with each process, so for the CLI that is ~1.5s on **every** command that
  touches the homeserver — `loopky batch` pays it once — and the fallback's WARN is quieted in
  the default `RUST_LOG` for the same reason.
- **The JVM side was the part that did not work.** reqwest reads `HTTPS_PROXY`;
  `HttpURLConnection` does not. Nexus, the update check and `--check-images` connected directly,
  timed out after 15s, and `tag trending` answered `ok` with no tags. `ProxyEnvironment` maps the
  variables onto the JDK's properties at startup, and trending now fails rather than returning
  `[]`.
- **A refusal is its own exit code**, 14 `proxy_refused` (§13.4), because 5 says "retry as-is" and
  an allowlist answers the same every time. Both sides classify: the Rust side (relay,
  homeserver) because `libpubkycore` reports its errors' full source chain
  (pubky-core-ffi-fork#9) — the proxy's 403 sits two links below what `Display` prints.
  `login`'s relay check (#360) is a JVM probe and reads 14 too.
- **`loopky doctor` answers the host list** for the environment and homeserver at hand, since the
  homeserver's host comes from its own record. It needs no session: a sandbox without egress is
  exactly where signing in fails. It also says what to do — an agent cannot change its sandbox's
  network, so the report ends with `next_step`: which hosts to ask the human for, and where each
  product keeps the setting.
- **Neither product's default allowlist includes Pubky.** Claude Code on the web's *Trusted* list
  and Codex's *Common dependencies* preset are both package registries, source hosts and cloud
  SDKs (`cli/sandbox-sim/allowlists/` holds them verbatim, with their sources). Codex's default is
  no internet at all in the agent phase, and its GET/HEAD/OPTIONS-only option would refuse every
  write — and, being enforceable on HTTPS only by decrypting it, implies a TLS-intercepting proxy.
  Every other `doctor` probe is a `GET`, so it sends one unauthenticated `PUT` to the homeserver:
  a 401 is the homeserver, a 403 or 405 is a filter in front of it (`method_blocked`, exit 14, #363).

A **TLS-intercepting** proxy works once `SSL_CERT_FILE` or `SSL_CERT_DIR` names its CA, and that
takes one reader per stack, because neither reads the system store. The JDK keeps its own, so
`CertificateEnvironment` layers the variables over it at startup (#362) — the only route the native
binary has, since it ignores `JAVA_TOOL_OPTIONS`. The pubky SDK bundles Mozilla's roots, and
`libpubkycore` adds the same certificates to both its ICANN client
(`add_root_certificates_pem`, pubky/pubky-homeserver#649) and the relay client the fork builds
itself (#384) — one certificate at a time, because the upstream call rejects a whole bundle on one
it cannot use. Without them it is exit 15, `tls_untrusted`, and `doctor` still compares the two
stacks rather than trusting the JVM's view. A
**black-holed** relay used to make `login --timeout` report 13 ("nobody approved") rather than 5,
because the FFI's grant resume (§13.10) keeps rejoining a relay it never reached; `login` now asks
the relay with `doctor`'s probe before showing a QR and fails 5, 14 or 15 there (#360).

### 13.18 One repository graph per user (#214)

A hosted MCP server is one JVM process serving many Loopky users, and the repositories were
written for a process with one. Every repository caches per session — decks, cards, review state,
settings, the session itself — over one `MutableSessionProvider`, so "which user" is a property of
the *graph*, not of any call. Keying every cache by `(user, deckId)` was the alternative and it was
rejected: it is a change to every repository, it has to be kept up by every future one, and a
single missed key is a cross-tenant read with nothing reporting it. Isolation is structural
instead. `TenantGraph` (`shared/jvmMain/.../di/TenantGraph.kt`) is one isolated Koin instance per
user — `koinApplication`, never `startKoin` — built from `sharedModule()` plus a tenant platform
module in which **every store is in memory** (`InMemoryStores.kt`): there is no file under a
config home that a second graph could read, and a closed graph leaves nothing behind. What tenants
share is `TenantServices`: the one `PubkyClient` (the FFI is process-global and takes its session
secret per call), the `HttpFetcher`, `NexusClient` and `HomegateClient`, and a
`PassThroughMediaProcessor` typed as such so `JvmMediaProcessor` cannot come back through a
`MediaProcessor` parameter.

Three things not to undo, each found by the first two-tenant test rather than by reading.
**`sharedModule` is a function.** Koin keeps a `single`'s instance inside the module's own factory,
not inside the `Koin` that resolved it, so a module *object* loaded into two `koinApplication`s
hands both the same session provider — two "isolated" graphs with one user between them. Every
graph builds its own module; `KoinGraphTest` asserts two graphs share no singleton. **The
repositories' fire-and-forget scope is a graph binding** (`REPOSITORY_SCOPE`, cancelled by
`Koin.close()`), not a per-repository default: a graph on a server is opened and closed many times
per process, and a scope that outlived its graph kept writing with a session the tenant had been
handed back. **A graph adopts one session, once.** `adoptSession` refuses a second rather than
compare pubkys, because a comparison runs after the session is already in place and the window
between the two is where a request writes as the wrong user; a rotated credential means a new
graph. The client id is per `UniffiPubkyClient` instance now (`clientId`, default `loopky.app`),
so the server identifies as `mcp.loopky.app` and Ring lists — and revokes — it separately from the
phone.

Two things it does not do. It does not sign in: the server runs its Ring flow outside any graph,
through the FFI's id-addressed flows (§13.19), and hands the secret in. And it does not bound
anything: how many graphs live at once, and for how long, is the server's LRU (#214), not the
graph's concern.

### 13.19 The hosted server (`:mcp`, #214, #486)

The audience the binary can never reach — Claude with no shell, a phone — gets a hosted remote MCP
server: one deployment per network (`switchNetwork` is process-global), each a Ktor app that is an
OAuth 2.1 authorization server *and* the MCP resource it protects. Claude registers dynamically,
the user approves a **grant** in Pubky Ring for the CLI's scope only (§13.2), under the server's own
client id, and every tool call runs a `:cli-core` command on that user's `TenantGraph` (§13.18).
The tool layer's rules are in CLAUDE.md's `mcp/` bullet; this is the part around it.

**Custody.** What the server keeps is a ~2-year grant credential per user, so it is held as
narrowly as the design allows: AES-256-GCM per credential, the AAD binding it to the pubky and
the environment, the master key in a root-owned file outside the database; OAuth tokens are opaque
handles stored as SHA-256 hashes. The credential never leaves the process. Unlinking — a revoked
last refresh token, or 90 days without one — revokes the grant on the homeserver from the stored
secret alone (`revoke_own_grant`, a proof logout that needs no live bearer) before the row goes.
`loopky-mcp admin revoke-all` is the mass-revocation path a leak calls for, and it keeps the row
of any grant it could not revoke so a rerun retries it.

**Four things not to undo.** *A re-link replaces the credential, and the pool follows it*: a
second sign-in revokes the first grant, so a tenant still holding it would fail its next write,
and that refusal used to unlink the user's new, valid link — found by an end-to-end run against
staging, not by a test. The pool reopens a graph whenever the secret on record changed, and
reports a refusal only for the secret still on record. *An approval is exactly the asked-for
scope*, or it is revoked on the spot rather than stored. *The `/mcp` gate is a route-scoped
plugin*, not a Plugins-phase interceptor (that answered `/healthz` with a 401), and it runs before
the handlers, because inside `sse {}` the response is already a 200. *The FFI is configured for a
server*: id-addressed grant flows instead of the global slot §13.10 describes, polled without
blocking and capped below the OAuth half's own pending-login cap, and an LRU session cache with
single-flight minting sized to the pool, because two concurrent re-mints of one grant replace each
other's bearer.

**What a production run cost (#559), and the four answers.** An agent with no binary hit four
walls, and each fix lives in `:cli-core` so the CLI has it too. *`deck list` grew `--limit`/
`--cursor`, `--query` and `--compact`*, because ~70 decks answered with ~148k characters, past a
client's tool-result limit; the manifests are still all read, so these save the answer, not the
fetch. *A dry run reports `content_hash` and the real call takes it as `--expect-hash`*: the
digest covers the metadata as stored and every card side in order, never minted ids, timestamps
or the dedupe outcome, so a retry after a partial write still matches. It does **not** spare the
resend the issue asked about — that would need a plan stored between two calls, and a server that
keeps a tenant's pending content is a second store to bound, expire and isolate; the hash only
guarantees the two payloads are the same one. *`deck_delete` is served, behind `confirm_title`*:
optional on the CLI, required by the tool (`McpTool.required`), destructive, and a mismatch does
not name the real title. *`card_reorder` is served with `card_ids` inline*, written to the scratch
file `cards`/`text` use and run through the same `DeckRepository.reorderCards`, so the crash-safe
write order (§8.4) is the repository's alone; its count cap is 20,000 rather than 2,000 because a
reorder names every card. A note field on a card, the issue's fifth item, is a data-model change
and was left out.

**Deployment.** `mcp/Dockerfile` (jammy for `libpubkycore`'s glibc floor, non-root, read-only
root) is built and booted on every PR by CI's `mcp` job. `/tmp` must be an **exec** tmpfs: JNA and
sqlite-jdbc load their native libraries from it, and Docker's default tmpfs is `noexec` — the
smoke test caught the server dying at its first database open. `RUST_LOG=warn`, because
`libpubkycore` logs a pending sign-in's relay channel at INFO. `mcp-deploy.yml` rolls staging on
every push to `main` and production, by the same digest, behind the `production` environment's
reviewers; on the VPS a forced-command SSH key can run `deploy.sh` and nothing else.
`mcp/deploy/README.md` is the operator's half.

### 13.20 Still open

- **A TLS-intercepting proxy** (§13.17) needs the pubky SDK to trust a CA it was not built with.
  Upstream work; until then such a sandbox exempts Loopky's hosts from interception.
- **Ring phishing goes around the MCP server's authorize page, and nothing in the server can
  stop it.** The page shows who is asking — the registered client name and the callback's domain
  — but an attacker never shows the victim the page: they open `/authorize` in *their own*
  browser, with a client they registered for free, and put the `pubkyauth://` QR it renders on a
  site they control, under any wording they like. The victim scans it, Ring shows a request for
  the CLI's scope from the relay and nothing the server can put a name to, and the approval
  lands in the attacker's flow. This is inherent to the relay model: the grant is decided between
  Ring and the relay, and the server learns of it afterwards. What the server's pieces do and do
  not buy against it, honestly. **Pinning registration to Claude's callback** means the code can
  only be redeemed through `claude.ai`, so the attacker ends up with the victim's decks linked to
  *their own Claude account* rather than with a raw bearer in a script — bounded by Claude's
  connector behaviour and attributable to that account, but still the victim's decks. **The
  scope** bounds what is reachable: decks, cards and tags, never a post, a follow or the profile.
  **Ring lists the grant** under `mcp.loopky.app`, apart from the phone's, so the victim can
  revoke it there, and `admin revoke-all` ends every grant at once. What would close it is a
  client name Ring shows and the server cannot forge — a signed request the relay carries through
  to Ring's prompt — which is Ring's and the relay's to build, not this server's. The reverse
  direction, an attacker's approval landing in a victim's flow, is not possible: the txn the page
  polls with is random, header-borne and keyed in memory.
- **Its own repo, and the `core` / `presentation` split.** Starting in-tree is cheaper while
  `shared` is moving; the trigger for extracting is the first *out-of-tree* consumer, which needs
  a published artifact — and that artifact is the module boundary. `:cli-core` (§13.15) is the
  module that would be published; the MCP server stays in-tree beside it until `:shared` stops
  changing under #214, because each of those changes would otherwise be a publish and a bump. The seam is real and these two
  consumers name it: the CLI wants repositories and treats VMs as dead weight, while the watch
  (#73) wants `presentation/`.

---

## 14. References

- [`docs/specs.md`](./specs.md) — Paste-to-Import product spec.
- `pubky-core-ffi-fork` — local sibling repo at `../pubky-core-ffi-fork`.
- Pubky Ring deeplink contract — §7.8.

---

*End of architecture doc. Update it alongside the code; do not let it drift.*
