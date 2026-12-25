# Journeys

40 numbered `*.xml` scripts, driven by hand on a device: `android-cli` on Android, `xcodebuildmcp`
on iOS. The CLI has none — it has no screen — and its equivalent is the `cli-linux` and `cli-binary`
jobs in `.github/workflows/ci.yml`.

**Where a run's result goes: the PR description.** Say which journeys you ran, on which device, and
what happened, including what you could not reach. This file is not a log. Edit it in place, and
only when one of the three lists below changes — a gap closes, a new one opens, or a driving trap is
found. Results up to 2026-10-06 were kept in `RESULTS.md`, which is in this directory's git history
(`git log --follow -- journeys/RESULTS.md`).

## Driving notes

### Android

- **Chain the sign-in taps in journey 01.** Sign in, "I have Pubky Ring on this device", the
  identity row and Authorize go with ~1s, 2s and 1s between them and nothing in between — no layout
  dump, no screenshot. At ~15s from `beginSignIn` to Authorize the flow fails with "the
  authorisation relay isn't responding" on a healthy network; at ~3s it passes first try. Verify
  after the chain, and on failure retry the whole chain.
- **Signing out on the emulator can be a one-way door** when the relay is in that state, so do not
  sign a working account out to test something else.
- **The sign-in deeplink is `pubkyauth://signin_grant`, which needs Ring v2.0 or newer** (#321).
  v1.19 rejects it as "Unknown input format" (pubky/pubky-ring#375). Install Ring from the v2.0
  release APK, not an older one.
- **Ring does not return to Loopky by itself** after approval: its success screen shows OK and never
  fires `x-success`. Switch back by hand. Bitkit as the signer does the same, and also drops a deep
  link that arrives during its cold start, so launch it and let it settle first.
- **The emulator image has no on-device speech recogniser.** `SpeechRecognizer` either reports
  unavailable or accepts a listen and never finishes it, so only the permission path and the
  failure sheet are testable there.
- **`Expect rustls-platform-verifier to be initialized`** turns up intermittently in the Pubky
  stack on the emulator and clears after toggling the radios.
- **`Pixel_Tablet` often refuses to rotate** (`user_rotation`, `accelerometer_rotation` and
  `adb emu rotate` all leaving `rotation=0`) and sometimes boots with no network. `wm density 240`
  on a phone AVD reaches the expanded width class through the same `currentWindowAdaptiveInfo`
  path; say so in the PR when that is what was done.
- **An AVD's clock can be days behind**, and then every sign-in fails as a bare "Something went
  wrong" with `signInWithKey: FAILED — PubkyError` in logcat, because the auth token is dated in
  the past. Compare `adb shell date` with the host's; `adb shell cmd alarm set-time <epoch ms>`
  sets it without root, which `adb shell date` cannot.
- **On a landscape tablet the keyboard covers `restore_phrase_submit`**, and it then is not in
  `android layout` at all. One `input keyevent 4` dismisses the keyboard without leaving the screen.
- **Insets are only wrong in the configurations nobody holds a device in** (#339). Check a layout
  change with a cutout and three-button navigation, rotated both ways:
  `cmd overlay enable-exclusive --category com.android.internal.display.cutout.emulation.tall` and
  `…systemui.navbar.threebutton` (`…navbar.gestural` to go back). The frames to compare against are
  in `dumpsys window | grep 'InsetsSource id'` — `statusBars`, `navigationBars`, `displayCutout`
  and `ime`.
- **An AVD with `hw.keyboard=yes` never shows the soft keyboard**, so every keyboard check passes.
  `settings put secure show_ime_with_hard_keyboard 1` brings it back.
- **The keyboard's state is readable:** `adb shell dumpsys input_method | grep mInputShown`. Poll
  it for a second after an action — a keyboard that flashes is seen in one sample out of twelve.
- **Chrome's "Copy image" wedges the emulator**, with or without Loopky in the foreground, and
  `cmd clipboard clear` does not exist on the image.
- **Measuring jank:** `dumpsys gfxinfo <pkg>` for frame counts and `atrace --async_start view gfx`
  for what a slow frame was waiting on. Bench a control (a tab switch on the same build) first: two
  runs of one build have disagreed by ten points. Architecture.md §5.1 has the flip's numbers.

### iOS

- **A simulator signs in by QR**, scanned from a real phone: Pubky Ring cannot be installed on one.
  A signed-out iPad simulator therefore stays signed out unless a phone is at hand.
- **`ui-automation type-text` is lossy** in a SwiftUI `TextEditor`. Prefer `--replace-existing`,
  re-read the element ref between steps (it changes), and use `key-press --key-code 40` for a
  newline; multi-line `--text` is rejected.
- **The automation cannot reach out-of-process system UI:** the document picker, the share sheet,
  the paste menu and ⌘V, Slide Over and Split View.
- **`BGProcessingTaskRequest.submit` throws on a simulator.**
- **The saved-password "Sign In" sheet ignores synthetic input.** `snapshot-ui` does not list it,
  and AXe's coordinate `tap` and `touch` report success and do nothing. "Use Password" needs a
  hand on the Simulator window. The "Save Password" alert before it is an ordinary alert and taps.
- **Apple's model answers in a simulator only when its iOS is as new as the Mac's.** An iOS 26.5
  simulator on macOS 27 reports the model as available and fails every request; iOS 27.2 works.
- **A translation is checked with `-AppleLanguages "(ja)"`** as a launch argument.

## Not run on a device yet

Carried over from the last recorded run of each, not re-checked when this file was written. Remove
a line when you close it.

- **07 — Triage edit, on Android.** Passed on iOS 2026-09-01; the Android script has never been run.
- **08 — the system photo picker** (gallery path), and pasting an image as bytes (#168).
- **09 — the Correct/Wrong outcome of Speak**, the `LanguageUnavailable` sheet, and which language
  each engine actually uses. Needs a device with Google speech.
- **15 — a deep link while signed out**, on both platforms. An unpinned `https://loopky.app/…`
  link on a Play install, where `pm get-app-links` should read `verified`. And a `https://loopky.app/…` link
  tapped in Notes on a TestFlight build: a simulator opens them (`simctl openurl`, warm and cold),
  but that delivery has never called `onContinueUserActivity`, so the fallback is unexercised.
- **22 — the rest of a local signup.** Invite code → minted key → Home with the backup reminder
  sheet was driven on Android against staging on 2026-10-16. The retry check, the backup screens
  and the unbacked sign-out warning are covered by unit tests only.
- **18 — a paid-for token surviving the app dying.** Never driven against the local flow, and the
  code suggests it fails: nothing offers a stored token on the next launch (see the journey).
- **29 — the share legs inside the real apps.** No emulator has X, Threads, Instagram or WhatsApp,
  so only the fallbacks (the browser's composer, the system share sheet) have run. Also never
  driven: confirming the Pubky post (`recap_post_confirm`), the empty state, the failed-read
  error, TalkBack, and a real `Pixel_Tablet` (the wide layout was reached with `wm density 240`
  on a phone AVD). **All of 29 on iOS**: that half has never been built.
- **30 — most of it.** On iOS (iPhone 17e, staging, 2026-12-06) a request was typed, previewed
  with its three labels, posted, confirmed and seen in Community, then deleted. On Android only
  the sheet opening from "Ask the community" has run. Not driven anywhere: the search, topic and
  Discover-foot entry points, the sign-in-link refusal, offline, guest, tablet and dark.
- **35 — iPad, and the error paths.** Driven on 2026-12-02 against production (staging was
  down) with debug builds pointed at it: Android pt-BR at phone/medium/expanded widths, iOS on an
  English iPhone Air. Order matched the indexer's counts on both. No iPad size class, and nothing
  has exercised an indexer outage on a device.
- **31 — the pubky.app half, guest, dark and the study queue.** Block, cancel, confirm, the
  homeserver records, Discover, search, both links, Blocked accounts, unblock, offline and the
  expanded width were driven on Android (Pixel_9, staging); block, the profile link, Blocked
  accounts and unblock on iOS (iPhone 17e). Not driven: a mute made on pubky.app, the guest and
  dark-theme steps, the study queue (the test deck had no cards) and the iOS deck link.
- **32 — a report that succeeds, and the friend branch.** Staging builds post to
  `staging.pubky.app`, which is behind HTTP basic auth and answers 401, so on a staging build every
  send fails: the sheet, Cancel, the issue gate and the failure branch were driven on Android
  (Pixel_9) and the sheet on iOS (iPhone 17e), the guest sign-in prompt on iOS (iPhone 17) and the
  deck header's More menu on both, the Android one also at expanded width. Never driven: a
  successful send (it needs a production build and files a real report), the loopky-reported tag
  and the block that follow it, the "Someone you follow reported this account" notice, the
  moderators' notice (no profile on production carries a bot flag yet: all seven labels answered
  zero candidates on 2026-11-06), and dark.
- **33 — the "another app uses this account" branch, an unreachable check, a Ring account and
  dark.** Delete with and without the pubky.app option was driven on Android (a new
  `medium_phone` AVD, staging, also at 2560×1600) and iOS (iPhone Air), on throwaway invite-code
  accounts, with the homeserver read back after each. No account here has records another app
  wrote, so the Direct line has only run in unit tests; nor has the Unknown line, a Ring sign-in's
  identity line, or dark.
- **28 — the password manager, end to end.** On Android, saving, the read-back check and restoring
  all need a device with a credential provider; no emulator here has one, so only the empty path
  (no provider: the save fails, the restore picker returns nothing) has been driven. On iOS the
  simulator saves and raises the "Sign In" sheet for the right pubky, but nothing has accepted
  that sheet, so the verified state and a restore from a saved entry are undriven — and nothing at
  all has run on a device, which is the only place the `webcredentials` association is enforced.
  Also undriven: whether that association makes Password AutoFill offer the phrase on the
  recovery-file passphrase and Unsplash key fields (a simulator with a hardware keyboard shows no
  QuickType bar), the unchecked state, and a rotation with either sheet up.
- **Backup and restore by file, and Ring export** — the confirmed-write halves end in system UI the
  automation cannot reach.
- **In-app update prompt:** Play's consent screen, the download and the installing restart need a
  build from a Play track. The iOS path now has a listing to answer it (`id6818114611`), but needs
  a build whose `MARKETING_VERSION` is below the live one, and has not been driven.
- **The store rating prompt on Android:** Play's card needs a build from a Play track (internal
  testing has no quota). A debug build only shows that asking changes nothing on "All done!" or Home.
- **iOS, written on Linux and not driven:** the store rating prompt (03; StoreKit shows it in a
  debug build and never in a TestFlight one), Discover paging and its error state (04, 13), the
  several-topic filter, the deck-detail feature badges, preview → sign in auto-follow, and the
  de/es/fr/it/vi/ja/ko/zh catalogs — the ja pass should include the study grade row, which clipped
  "もう一度" on Android.
- **Tablets:** 04's two-pane browse grid full of decks, in both orientations; the study screen's
  grade column in a signed-in session; Today's hero card on Android at either width class.
- **A landscape tablet hides Check and Give up behind the keyboard** on a typed card. The
  keyboard's action key still checks the answer; Give up needs the keyboard dismissed first.
- **A phone in landscape cannot type on a card** — at `h411dp` the keyboard leaves the card a
  ~40 px strip. A height problem, not a width-class one.
- **37 — iOS, the lockout and tablets.** Driven on Android (Bitkit_Phone_API36, staging,
  2026-12-03): choose/mismatch/confirm, the tabs and selection, both profiles' pubky.app controls,
  persistence over a relaunch and a reinstall, a wrong PIN, turning off, and sign-out → restore
  wiping it. Not driven: anything on iOS (written on Linux, never built), the five-miss lockout
  message (unit tests only), the request-a-deck callouts, a pubky.app link in a description, and
  the nav rail at expanded width.
- **38 — Kids mode, dark, and Android's Home.** Driven on 2026-12-06: Android (Pixel_9, staging)
  through Library — the four rows, each destination, back to Library, and the sheet at expanded
  width; iOS through Library on iPhone 17e and Home's empty state on the iPad Pro 11-inch. Not
  driven: the three-row sheet in Kids mode, the dark theme, Android's Home empty state (the test
  account owns a deck), the keyboard over the request field, and the edited request surviving a
  rotation.
- **39 — a phone with its own model, and everything in system UI.** Android ran on an emulator with
  no Gemini Nano: the flow was driven with a temporary model bridged from a Mac, so **Gemini Nano
  itself, its download, its quota and its errors have never run**. iOS ran on the iOS 27.2 simulator
  with Apple's real model, and the files reached the reader through a temporary launch argument,
  because the pickers are out of reach. Not driven: the document scanner, the two iOS pickers, a
  phone still downloading its model, and VoiceOver and TalkBack.
- **40 — Android Auto itself.** Driven on 2026-12-24 on the `medium_tablet` emulator (Android 15,
  staging) through a platform `MediaBrowser` client, because the image has only a stub of Android
  Auto: signed out, browsing, voice search by name, every press, and studying with the screen off.
  Then on an Android Automotive emulator (Android 14) in the car's own media screen: the deck list,
  the guide, every press but a wheel double Previous on a question, and a sign-in and a sign-out
  reaching the car live.
  **Never run in a car, on the Desktop Head Unit or on a phone**, and nobody has listened to it. Also
  not driven: a navigation prompt, a call, Bluetooth, and a refused third-party app.
- **CLI:** `card edit` clearing an image and `card check-images`, against staging (#453, #454); a
  write behind a refusing proxy from the macOS binary; a host without AVX2; a
  **failed** remote revoke on `signOut`, which tells the user "Signed out" while the token is live.

## Seen once, not explained

- **The first restore-with-phrase on a fresh iOS install** returned "That's not a valid recovery
  phrase"; two later attempts with the identical phrase signed in, and
  `validate_mnemonic_phrase` had answered `true`. Not reproduced since 2026-08-29; do not assume it
  is fixed.
- **#423, a band above the deck-detail cover on iOS.** Not reproduced on 2026-10-01; no change made.
- **A second code scanner after rotating the first one** (04, Android). On `Pixel_Tablet` (API 35),
  scan → rotate with the scanner open → Back once left a fresh scanner on screen, with Loopky
  already told the scan was cancelled. Not reproduced in nine further runs on 2026-10-08, in either
  direction, nor in one on `main`.
