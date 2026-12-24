# Loopky

Loopky is a free, open source flashcards app with spaced repetition, and a full replacement for
Anki for most learners. Import your Anki decks, study on your phone or tablet, and manage decks
from your computer with the command line tool. It reads cards aloud, checks your pronunciation, and
shares decks with your class through one link.
[Get it on Google Play](https://play.google.com/store/apps/details?id=com.github.jvsena42.loopky) ·
[Download on the App Store](https://apps.apple.com/app/id6818114611) ·
[loopky.app](https://loopky.app)

## Features

- **Spaced repetition** with Again, Hard, Good and Easy. Each button shows the interval it gives,
  and you can change the intervals.
- **Import** Anki `.apkg` files, `.txt` and `.csv`, or paste a list straight in.
- **Android Auto**: due cards from decks with both languages set are read aloud, and you answer with
  the car's own buttons.
- **Listen, Speak and Type** modes in 35 languages: hear the card, say the answer and have your
  pronunciation checked, or type it.
- **Reverse cards and images** on either side of a card.
- **Two-pane tablet layouts**, not a stretched phone screen.
- **Share decks by link.** Publish a deck, follow and copy other people's, and find new ones in
  Discover.
- **Loopky Recap.** Each December, a summary of your year — cards studied and mastered, your
  most-studied deck, the languages you worked on — to keep or to share.
- **Decks built by Claude**, three ways:
  - **The Loopky connector**, for Claude in the browser, the desktop and mobile apps, or a cloud
    session. It is in Claude's connector directory: open Settings → Connectors → Browse
    connectors, find [Loopky](https://claude.ai/directory/loopky), connect, and sign in once with
    Pubky Ring. It can only write Loopky's own data, and it takes cards inline: no local files, and
    no Anki `.apkg` upload.
  - **The agent plugin** for Claude Code and Codex, which teaches the workflow: see
    [`plugins/loopky/`](./plugins/loopky/).
  - **A desktop command line tool** to manage decks and cards in bulk, for you or an agent on your
    own machine — Linux and macOS: see [`cli/README.md`](./cli/README.md). On Windows, use the
    connector.
- **No ads and no analytics.**

## Guides

- [Switch from Anki](https://loopky.app/anki-alternative/)
- [Loopky for language learning](https://loopky.app/language-learning/)
- [Loopky for medical students](https://loopky.app/medical-students/)
- [Loopky for teachers](https://loopky.app/teachers/)
- [AI flashcards](https://loopky.app/ai-flashcards/)
- [Compare Loopky with Anki and Quizlet](https://loopky.app/compare/)
- [FAQ](https://loopky.app/faq/)

## How it works

Loopky blends Duolingo TinyCards' playfulness, Anki's spaced repetition, and Pubky's decentralized
identity and social graph. iOS + Android, built with Kotlin Multiplatform.

There is no Loopky account, and the app runs on no Loopky server. You sign in with a key held by
[Pubky Ring](https://pubky.org), and your decks and study progress are written to a Pubky
homeserver you hold the key to. The one server the project runs is the optional connector for
Claude.

- **Architecture:** [`docs/Architecture.md`](./docs/Architecture.md) — module layout, layering,
  homeserver data model, Pubky/Nexus integration, what is still open. Start here.
- **Import spec:** [`docs/specs.md`](./docs/specs.md) — the paste-to-import flow and the parser
  rules the test suite is written against.
- **Privacy:** [`PRIVACY.md`](./PRIVACY.md) — what reaches a homeserver, and whose it is.
- **Terms:** [`TERMS.md`](./TERMS.md) — no warranty, no Loopky server behind the app, and what you
  publish is public.

---

## Screenshots

Captured against a live Pubky homeserver on both platforms. Full-resolution files live in
[`screenshots/`](./screenshots) and double as the store asset sets.

### Android

Captured on the v1.16.1 release APK at 1080×2400 and at 2560×1600 in landscape, the two width
classes the adaptive layouts target. The sign-in, paste import and signup shots are older (v0.6.0).

#### Tablet

Home, deck detail and onboarding are real two-pane layouts at expanded width, with a navigation
rail in place of the tab bar — not a stretched phone column.

<table>
<tr>
<td align="center"><img src="screenshots/tablet/01-home.png" width="380" alt="Loopky on an Android tablet: today's queue beside the deck grid"><br><sub><b>Today</b> — queue beside the deck grid</sub></td>
<td align="center"><img src="screenshots/tablet/02-decks.png" width="380" alt="Loopky on an Android tablet: the deck library in four columns"><br><sub><b>Library</b> — four columns at expanded width</sub></td>
</tr>
<tr>
<td align="center"><img src="screenshots/tablet/03-deck-detail.png" width="380" alt="Loopky on an Android tablet: deck details beside the full card list"><br><sub><b>Deck</b> — metadata beside the full card list</sub></td>
<td align="center"><img src="screenshots/tablet/04-study-front.png" width="380" alt="Loopky on an Android tablet: studying a picture card, before the answer"><br><sub><b>Study</b> — the prompt side</sub></td>
</tr>
<tr>
<td align="center"><img src="screenshots/tablet/05-study-answer.png" width="380" alt="Loopky on an Android tablet: the grade buttons beside the card"><br><sub><b>Grade</b> — grades move beside the card</sub></td>
<td align="center"><img src="screenshots/tablet/06-discover.png" width="380" alt="Loopky on an Android tablet: Discover, with trending tags and decks to follow"><br><sub><b>Discover</b> — trending tags and follows</sub></td>
</tr>
<tr>
<td align="center"><img src="screenshots/tablet/07-profile.png" width="380" alt="Loopky on an Android tablet: your profile and study totals"><br><sub><b>Profile</b> — identity and totals</sub></td>
<td align="center"><img src="screenshots/tablet/00-onboarding.png" width="380" alt="Loopky on an Android tablet: sign-in on one side, what Loopky is on the other"><br><sub><b>Sign in</b> — split across two panes</sub></td>
</tr>
<tr>
<td align="center"><img src="screenshots/tablet/10-create-deck.png" width="380" alt="Loopky on an Android tablet: the four ways to create a deck"><br><sub><b>Create</b> — AI, file, paste or community</sub></td>
<td align="center"><img src="screenshots/tablet/11-ask-ai.png" width="380" alt="Loopky on an Android tablet: writing a request for an AI to build the deck"><br><sub><b>Ask your AI</b> — the prompt that builds a deck</sub></td>
</tr>
<tr>
<td align="center" colspan="2"><img src="screenshots/tablet/12-community.png" width="380" alt="Loopky on an Android tablet: the community feed of posts and new decks"><br><sub><b>Community</b> — posts and new decks</sub></td>
</tr>
</table>

#### Phone

<table>
<tr>
<td align="center"><img src="screenshots/phone/00-onboarding.png" width="170" alt="Loopky on an Android phone: sign in with Pubky Ring, no account or password"><br><sub><b>Sign in</b><br>A key, not an account</sub></td>
<td align="center"><img src="screenshots/phone/01-home.png" width="170" alt="Loopky on an Android phone: today's queue of cards to review"><br><sub><b>Today</b><br>The daily queue</sub></td>
<td align="center"><img src="screenshots/phone/02-decks.png" width="170" alt="Loopky on an Android phone: the deck library"><br><sub><b>Library</b><br>Your decks</sub></td>
<td align="center"><img src="screenshots/phone/03-deck-detail.png" width="170" alt="Loopky on an Android phone: a deck with its cover, tags, study stats and cards"><br><sub><b>Deck</b><br>Stats, tags, cards</sub></td>
<td align="center"><img src="screenshots/phone/04-study-front.png" width="170" alt="Loopky on an Android phone: studying a picture card, before the answer"><br><sub><b>Study</b><br>The prompt side</sub></td>
</tr>
<tr>
<td align="center"><img src="screenshots/phone/05-study-answer.png" width="170" alt="Loopky on an Android phone: the answer side, with Listen, Speak, Again, Hard, Good and Easy buttons showing each interval"><br><sub><b>Grade</b><br>Listen, Speak, and the interval on the button</sub></td>
<td align="center"><img src="screenshots/phone/06-discover.png" width="170" alt="Loopky on an Android phone: Discover, with trending tags and decks to follow"><br><sub><b>Discover</b><br>Decks and tags</sub></td>
<td align="center"><img src="screenshots/phone/07-profile.png" width="170" alt="Loopky on an Android phone: your profile and study totals"><br><sub><b>Profile</b><br>Your Pubky identity</sub></td>
<td align="center"><img src="screenshots/phone/08-paste-import.png" width="170" alt="Loopky on an Android phone: importing a deck by pasting a list of cards"><br><sub><b>Paste import</b><br>Separator auto-detected</sub></td>
<td align="center"><img src="screenshots/phone/09-signup.png" width="170" alt="Loopky on an Android phone: creating an account by SMS, Lightning or invite code"><br><sub><b>Signup</b><br>SMS, sats or invite</sub></td>
</tr>
<tr>
<td align="center"><img src="screenshots/phone/10-create-deck.png" width="170" alt="Loopky on an Android phone: the four ways to create a deck"><br><sub><b>Create</b><br>AI, file, paste or community</sub></td>
<td align="center"><img src="screenshots/phone/11-ask-ai.png" width="170" alt="Loopky on an Android phone: writing a request for an AI to build the deck"><br><sub><b>Ask your AI</b><br>The prompt that builds a deck</sub></td>
<td align="center"><img src="screenshots/phone/12-community.png" width="170" alt="Loopky on an Android phone: the community feed of posts and new decks"><br><sub><b>Community</b><br>Posts and new decks</sub></td>
</tr>
</table>

> Settings and the recovery-phrase screens are `FLAG_SECURE`, so they cannot be screenshotted —
> that is deliberate, and why they are absent here.

### iOS

Captured on the **Release** build (production Nexus + Homegate) against a live homeserver, on the
iPhone 17 Pro Max simulator (1320×2868) and the iPad Pro 13-inch simulator (2064×2752) — the two
sizes App Store Connect asks for. The SwiftUI screens are native, not Compose Multiplatform, and
the iPad has its own regular-size-class layouts rather than a stretched phone column.

#### iPad

<table>
<tr>
<td align="center"><img src="screenshots/ios-tablet/03-deck-detail.png" width="380" alt="Loopky on an iPad: deck details beside the full card list"><br><sub><b>Deck</b> — metadata beside the full card list</sub></td>
<td align="center"><img src="screenshots/ios-tablet/02-decks.png" width="380" alt="Loopky on an iPad: the deck library in several columns"><br><sub><b>Library</b> — multi-column at regular width</sub></td>
</tr>
<tr>
<td align="center"><img src="screenshots/ios-tablet/04-study-front.png" width="380" alt="Loopky on an iPad: studying a picture card, before the answer"><br><sub><b>Study</b> — the prompt side</sub></td>
<td align="center"><img src="screenshots/ios-tablet/05-study-answer.png" width="380" alt="Loopky on an iPad: the grade buttons beside the card"><br><sub><b>Grade</b> — grades move beside the card</sub></td>
</tr>
<tr>
<td align="center"><img src="screenshots/ios-tablet/06-discover.png" width="380" alt="Loopky on an iPad: Discover, with trending tags and decks to follow"><br><sub><b>Discover</b> — four columns of decks and tags</sub></td>
<td align="center"><img src="screenshots/ios-tablet/07-profile.png" width="380" alt="Loopky on an iPad: your profile and study totals"><br><sub><b>Profile</b> — identity and totals</sub></td>
</tr>
<tr>
<td align="center" colspan="2"><img src="screenshots/ios-tablet/00-onboarding.png" width="380" alt="Loopky on an iPad: sign in by scanning a QR code with Pubky Ring on your phone"><br><sub><b>Sign in</b> — a simulator has no Pubky Ring, so the QR handoff is raised automatically</sub></td>
</tr>
<tr>
<td align="center"><img src="screenshots/ios-tablet/10-create-deck.png" width="380" alt="Loopky on an iPad: the four ways to create a deck"><br><sub><b>Create</b> — AI, file, paste or community</sub></td>
<td align="center"><img src="screenshots/ios-tablet/11-ask-ai.png" width="380" alt="Loopky on an iPad: writing a request for an AI to build the deck"><br><sub><b>Ask your AI</b> — the prompt that builds a deck</sub></td>
</tr>
<tr>
<td align="center" colspan="2"><img src="screenshots/ios-tablet/12-community.png" width="380" alt="Loopky on an iPad: the community feed of posts and new decks"><br><sub><b>Community</b> — posts and new decks</sub></td>
</tr>
</table>

#### iPhone

<table>
<tr>
<td align="center"><img src="screenshots/ios-phone/01-home.png" width="170" alt="Loopky on an iPhone: today's queue of cards to review"><br><sub><b>Today</b><br>The daily queue</sub></td>
<td align="center"><img src="screenshots/ios-phone/02-decks.png" width="170" alt="Loopky on an iPhone: the deck library"><br><sub><b>Library</b><br>Your decks</sub></td>
<td align="center"><img src="screenshots/ios-phone/03-deck-detail.png" width="170" alt="Loopky on an iPhone: a deck with its cover, tags, study stats and cards"><br><sub><b>Deck</b><br>Stats, tags, cards</sub></td>
<td align="center"><img src="screenshots/ios-phone/04-study-front.png" width="170" alt="Loopky on an iPhone: studying a picture card, before the answer"><br><sub><b>Study</b><br>The prompt side</sub></td>
</tr>
<tr>
<td align="center"><img src="screenshots/ios-phone/05-study-answer.png" width="170" alt="Loopky on an iPhone: the answer side, with Again, Hard, Good and Easy buttons showing each interval"><br><sub><b>Grade</b><br>Listen, Speak, and the interval on the button</sub></td>
<td align="center"><img src="screenshots/ios-phone/06-discover.png" width="170" alt="Loopky on an iPhone: Discover, with trending tags and decks to follow"><br><sub><b>Discover</b><br>Decks and tags from people you follow</sub></td>
<td align="center"><img src="screenshots/ios-phone/07-profile.png" width="170" alt="Loopky on an iPhone: your profile and study totals"><br><sub><b>Profile</b><br>Your Pubky identity</sub></td>
</tr>
<tr>
<td align="center"><img src="screenshots/ios-phone/10-create-deck.png" width="170" alt="Loopky on an iPhone: the four ways to create a deck"><br><sub><b>Create</b><br>AI, file, paste or community</sub></td>
<td align="center"><img src="screenshots/ios-phone/11-ask-ai.png" width="170" alt="Loopky on an iPhone: writing a request for an AI to build the deck"><br><sub><b>Ask your AI</b><br>The prompt that builds a deck</sub></td>
<td align="center"><img src="screenshots/ios-phone/12-community.png" width="170" alt="Loopky on an iPhone: the community feed of posts and new decks"><br><sub><b>Community</b><br>Posts and new decks</sub></td>
</tr>
</table>

---

## Status

**Android is feature-built end to end.** Onboarding and Pubky Ring sign-in, homeserver signup
(SMS / Lightning / invite code), the daily study queue, the SRS study loop with Listen / Speak /
Type, deck library and editor, paste import and bulk file import (`.txt` / `.csv` / `.apkg`),
publishing, discovery and tag browse, profiles and follows, and settings.

**iOS is at feature parity.** Browse without an account, then sign in with Pubky Ring — by
deeplink, or by scanning a QR from the phone that holds your key — or create an account on a
homeserver (SMS, Lightning or invite code), restore one from a recovery phrase or file, and back a
key up three ways. Then the daily study queue, the SRS study loop with Listen / Speak / Type and
reverse cards, the deck library and editor, paste import and bulk file import
(`.txt` / `.csv` / `.apkg`), publishing, discovery and tag browse, profiles and follows, and
settings including the synced study intervals. Driven against a real homeserver on the iPhone 17
simulator; [`journeys/README.md`](./journeys/README.md) records what could not be
reached there and why.

iPad and every width but a phone is [#173](https://github.com/jvsena42/loopky/issues/173).

Roughly 1,300 shared tests run on every PR.

---

## Architecture at a glance

**Business logic is shared; UI is native per platform.** That is the one rule to internalize.

- `shared/` — KMP module holding domain models, repositories (which own the business logic — there
  is no use-case layer), and the ViewModels both platforms consume. Platform glue (Pubky FFI, TTS,
  speech recognition, background work) is either `expect`/`actual` or a Koin-bound interface.
- `androidApp/` — the Android app. Jetpack Compose screens, Navigation Compose, Koin. Android-only,
  and a plain `com.android.application` module rather than a KMP one; Compose Multiplatform UI is
  not used for iOS.
- `iosApp/` — the iOS app. SwiftUI screens, `NavigationStack`, Koin bootstrap.

Pubky is reached through one interface, `PubkyClient`, over the UniFFI bindings generated and
published by `pubky-core-ffi-fork`. Published decks live on the author's homeserver as a manifest
plus chunked card records; the homeserver is the source of truth and the app is not offline-first.
Global questions a single homeserver cannot answer — trending tags, search, "who else uses Loopky"
— go to the Pubky Nexus indexer.

### Module layout

```
loopky/
├── shared/
│   └── src/
│       ├── commonMain/kotlin/com/github/jvsena42/loopky/
│       │   ├── domain/        # models (pure Kotlin, no framework imports)
│       │   ├── data/          # repositories, PubkyClient, Nexus, storage
│       │   └── presentation/  # ViewModels (StateFlow + SharedFlow)
│       ├── commonTest/        # the whole automated suite
│       ├── androidMain/       # Pubky FFI, TTS, speech, WorkManager, Koin
│       └── iosMain/           # Pubky adapter, TTS, speech, BGTaskScheduler, Koin
│
├── androidApp/src/main/kotlin/com/github/jvsena42/loopky/
│   ├── ui/                    # Compose screens + navigation
│   ├── LoopkyApp.kt           # Application; starts Koin
│   └── MainActivity.kt
│
├── iosApp/iosApp/
│   ├── Views/                 # SwiftUI screens
│   ├── Navigation/            # NavigationStack
│   ├── DI/                    # Koin bootstrap + Flow→SwiftUI bridge
│   ├── Pubky/                 # IosPubkyClient + generated bindings
│   └── iOSApp.swift
│
├── cli/                       # `loopky`, the headless client — a GraalVM binary on :shared's
│                              # jvm() target, so an agent can drive Loopky without a screen
├── cli-core/                  # the CLI's commands as a library, shared with the connector
├── mcp/                       # the hosted connector: a remote MCP server over cli-core
├── plugins/loopky/            # the agent skill Claude Code and Codex read
│
└── journeys/                  # scripted end-to-end journeys
```

### Stack

| Concern | Choice |
|---|---|
| UI (Android) | Jetpack Compose + Material 3 Expressive |
| UI (iOS) | SwiftUI + NavigationStack |
| Shared logic | Kotlin Multiplatform (`commonMain`) |
| DI | Koin |
| Async | Coroutines + Flow; hand-rolled Swift bridge (`IosFlowWatcher` / `FlowObserver`) |
| Persistence | Pubky homeserver + in-memory session cache — no local database |
| Secrets | Liftric KVault → Android Keystore / iOS Keychain |
| Identity / social | Pubky (`pubky-core-ffi-fork`, UniFFI) + Nexus indexer for global reads |
| Navigation | Per-platform native |
| Lint | detekt (Kotlin) · SwiftLint (Swift) |

Android `minSdk` 29, `targetSdk` 36.

---

## Build and run

### Android

```shell
./gradlew :androidApp:assembleDebug
```

Or use the run configuration from your IDE's toolbar.

### iOS

Open [`/iosApp`](./iosApp) in Xcode and run. `shared` is consumed as a static framework.

### Tests and checks

```shell
./gradlew :shared:allTests              # shared KMP tests (~1,300)
./gradlew :shared:compileKotlinMetadata # fast commonMain compile check
./gradlew detektAll                     # Kotlin lint (add --auto-correct to fix formatting)
./gradlew lintSwift                     # Swift lint (needs `brew install swiftlint`)
```

CI runs detekt, the unit tests, and an Android debug build on every PR.

End-to-end coverage is manual and scripted: [`journeys/`](./journeys) holds 28 numbered journeys
driven on a device with `android-cli` and `xcodebuildmcp`; each run's result goes in its PR, and
[`journeys/README.md`](./journeys/README.md) lists what has not been driven. A green build says nothing about what the screen
renders.

---

Learn more about [Kotlin Multiplatform](https://www.jetbrains.com/help/kotlin-multiplatform-dev/get-started.html).
