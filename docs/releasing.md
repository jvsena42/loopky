# Releasing

**A tag is the release.** `.github/workflows/release.yml` builds, signs, verifies and publishes
everything a version consists of; the human half is bumping four numbers, merging that, pushing the
tag, and doing the few things a workflow cannot do. `.claude/skills/release/SKILL.md` is the
runbook that walks it.

## What the tag produces

| Artifact | Where it ends up |
| --- | --- |
| `Loopky-<version>.apk` | attached to the GitHub release |
| `Loopky-<version>-mapping.txt.gz` | attached to the GitHub release. Reads stack traces from that build — see [Minified builds](#minified-builds) |
| `Loopky-<version>.aab` | the **`play-bundle` workflow artifact** on the run — never a release asset, because an AAB cannot be installed. Download it from the run page and upload it to the Play Console. |
| `Loopky-<version>-native-debug-symbols.zip` | in the same **`play-bundle`** artifact. Upload it to the Play Console with the bundle, so a crash inside `libpubkycore.so` shows function names |
| `loopky-linux-x86-64`, `loopky-macos-aarch64`, their `.sha256`s | attached to the release |
| `loopky_<version>_amd64.deb` | attached to the release |
| `install.sh`, `install.ps1`, `latest.json` | attached to the release — the installer *at this tag*, the Windows tombstone that tells an old `irm … \| iex` link where Windows went, and the manifest every installed `loopky` reads to learn it is stale |
| `ghcr.io/<owner>/loopky:<version>` | pushed to the registry |
| `Formula/loopky.rb` in `<owner>/homebrew-loopky` | pushed, if `HOMEBREW_TAP_TOKEN` is set |
| The `plugin` branch | moved to this release's `plugins/loopky/`, for a final version only. It is what Anthropic's plugin directory downloads: the repository's own archive (~112 MiB) is over its 50 MiB limit. the same job checks the pushed branch against the tag and validates the archive GitHub serves |
| Agent plugin eval report | the **`plugin-evals` workflow artifact**. The one place the paid `claude plugin eval` runs (~$0.40 on Sonnet, `ANTHROPIC_API_KEY`); it gates nothing, so a red *Agent plugin evals* job is read, not obeyed |

`latest` — the GitHub release flag, the `:latest` image tag and the Homebrew formula — moves only
for a final version. A pre-release tag (`v1.0.0-rc1`) leaves all three where they are, so
`curl …/releases/latest/download/…` and `docker run … ghcr.io/…/loopky` keep handing people the
last stable build.

## One-time setup

### Repository secrets

`Settings → Secrets and variables → Actions → New repository secret`. Four are required; without
`KEYSTORE_BASE64` a tag fails on the `Signed Android artifacts` job rather than publishing a
release with no APK in it.

| Secret | Required | What it is |
| --- | --- | --- |
| `KEYSTORE_BASE64` | **yes** | the upload keystore, base64-encoded — see below |
| `KEYSTORE_PASSWORD` | **yes** | `KEYSTORE_PASSWORD` from your `local.properties` |
| `KEY_ALIAS` | **yes** | `KEY_ALIAS` from your `local.properties` |
| `KEY_PASSWORD` | **yes** | `KEY_PASSWORD` from your `local.properties` |
| `UNSPLASH_ACCESS_KEY` | no, but | `UNSPLASH_ACCESS_KEY` from your `local.properties`. Left unset the release builds fine and the "from web" image search silently degrades to gallery-only — `UnsplashClient.hasFallbackKey` just answers false. |
| `HOMEBREW_TAP_TOKEN` | no | a PAT that can push to `<owner>/homebrew-loopky`. Unset, the tap is skipped with a warning in the run summary. |

The keystore is a binary file, so it goes in as base64. From the repository root, with
`KEYSTORE_FILE` pointing at the same `.jks` your local release builds already use:

```shell
base64 -i "$(sed -n 's/^KEYSTORE_FILE=//p' local.properties)" | pbcopy
```

Paste that as `KEYSTORE_BASE64`. `base64` on macOS emits one long line; on Linux use
`base64 -w0`. The workflow decodes it into `$RUNNER_TEMP`, never the workspace, so no artifact glob
can pick it up.

**The same key that signed every previous release.** Play App Signing pins the upload key: a new
one is rejected at upload time, not at build time. The workflow asserts the key is RSA at 2048 bits
or more with a certificate valid past 2033-10-22 — that check exists because v0.6.1 published
cleanly and only the Play upload rejected it, with a message naming neither the key nor the cause.

### The Homebrew tap, once

`HOMEBREW_TAP_TOKEN` needs somewhere to push. Create `<owner>/homebrew-loopky` as a public
repository and **give it at least one commit** — a README will do. An empty repository has no
default branch, and `actions/checkout` cannot check out a ref that does not exist, so the job
fails on a tag before it renders anything. Do not try to satisfy this with an empty `Formula/`
directory: git cannot hold one, and the job creates it anyway.

Then mint a fine-grained PAT scoped to that one repository with **Contents: read and write** and
add it as the secret. `cli/packaging/loopky.rb` is the template the job renders; the `__…__`
placeholders are filled from the release's own `.sha256` assets, so the formula can only ever
describe bytes that were actually published.

Skipping this is a fine outcome to have, and a bad one to have by accident: `loopky update`
*refuses* on a Homebrew install with exit 11 and tells the user to run `brew upgrade`
(Architecture.md §13.12), so a stale tap makes the one instruction the binary gives them lead
nowhere. The run summary says so on every release where the token is missing.

## Cutting a release

1. Bump the version numbers on a `chore/version-<x.y.z>` branch and merge the PR. `main` is protected;
   nothing is committed to it directly.
   - `androidApp/build.gradle.kts` — `versionName`, and `versionCode` + 1
   - `iosApp/Configuration/Config.xcconfig` — `MARKETING_VERSION`, and `CURRENT_PROJECT_VERSION` to
     the **same number as the new `versionCode`**
   - `gradle.properties` — `loopkyCliVersion`
   - `plugins/loopky/.claude-plugin/plugin.json` and `plugins/loopky/.codex-plugin/plugin.json` — the
     agent plugin's `version`, which `/plugin update` compares; the `version` in `.claude-plugin/marketplace.json`; and
     `source.ref` in it and in `.agents/plugins/marketplace.json` to the new tag
     (`v<x.y.z>`), which is the copy of the skill users install (`AgentPluginTest` fails until they match)

   The `check-version` job compares all of them against the tag before anything is built. Half a bump
   is the normal way this fails and the tag is already public by then, so it reports every mismatch
   at once rather than one per re-tag.

2. Preview the notes the tag will publish — the same script the workflow runs:

   ```shell
   .github/scripts/changelog.sh v0.9.0
   ```

   The tag does not exist yet at this point, so the script reads `HEAD` instead and says so on
   stderr; the version is still what names the compare link, so what you see is what the tag will
   publish. Pass the previous tag as a second argument to override the one it works out itself.

   It groups `feat:`/`fix:`/`perf:` subjects and drops everything else. It is a floor, not a
   ceiling: rewrite them afterwards with `gh release edit <tag> --notes-file <file>`, which a
   workflow re-run then leaves alone.

3. Tag the merge commit and push it. **This is the irreversible step** — it publishes a public
   release and pushes a container image to `ghcr.io`, and a registry push cannot be taken back.

   ```shell
   git switch main && git pull origin main
   git tag -a v0.9.0 -m "Release v0.9.0"
   git push origin v0.9.0
   ```

4. Watch it, then do the manual things:

   ```shell
   gh run watch "$(gh run list --workflow=release.yml --limit 1 --json databaseId -q '.[0].databaseId')"
   ```

   - Download the **`play-bundle`** artifact from the run and upload the `.aab` to the Play Console.
   - Upload `Loopky-<version>-native-debug-symbols.zip` from the same artifact: App bundle explorer →
     the version → Downloads → native debug symbols.
   - Read the generated notes and rewrite them if they need it.

   The run summary lists them, with the release URL and the image tag.

## When it goes wrong

- **`check-version` fails.** The tag is public but nothing was built and nothing was published.
  Bump the missing number on a branch, merge it, delete the tag locally and on the remote, and
  re-tag the new merge commit.
- **A build job fails.** No release exists yet — the `release` job runs behind all of them. Fix
  forward and re-run the workflow; it is idempotent, and a re-run against an existing release
  uploads assets with `--clobber` without touching the notes.
- **The release exists but is missing assets.** Re-run the failed jobs. The `release` job asserts
  every asset name `cli/install.sh` fetches and downloads-and-runs the published Linux binary
  before moving `latest`, so a release that reached `latest` has been checked; one that did not is
  visible as a red run with the previous version still installable.

## Minified builds

The release build runs R8, so code reached only by name can fail at runtime while the debug build and
every test pass. When a change adds a library or calls something reflectively, over JNA or over JNI,
install `./gradlew :androidApp:assembleRelease` on a device and use the feature. Rules live in
`androidApp/proguard-rules.pro`.

Play decodes its own crash reports from the mapping inside the bundle. For a trace from anywhere
else, use the mapping of the same version:

```shell
gh release download v1.19.0 --pattern '*-mapping.txt.gz' && gunzip Loopky-1.19.0-mapping.txt.gz
"$ANDROID_HOME"/cmdline-tools/latest/bin/retrace Loopky-1.19.0-mapping.txt trace.txt
```

**Native crashes** need the symbols of the exact `libpubkycore.so` that shipped. The libraries are
committed stripped, and `shared/pubkycore-android.release` names the `pubky-core-ffi-fork` release that
holds their symbols. CI fails when the two are not from the same build, so change them together
(Architecture.md §7.4). AGP's `debugSymbolLevel` stays unset: it reads symbols out of the packaged
libraries, and `libpubkycore.so` has none.

## Store listing as code

`fastlane/metadata/android/en-US/` holds the listing text and the phone and tablet screenshots, in
the layout F-Droid and IzzyOnDroid read. The screenshots are copies of `screenshots/phone/` and
`screenshots/tablet/` — git stores identical files once — so recapturing one means copying it
again. Play takes at most 8 per device type, in this order: `01-home`, `10-create-deck`,
`04-study-front`, `05-study-answer`, `03-deck-detail`, `11-ask-ai`, `06-discover`, `12-community`.
The App Store takes 10, adding `02-decks` and `07-profile`.

Upload the App Store set at the size it was captured, 1320×2868 into the 6.9" slot. The set live
until 1.16.1 had been resized to 1284×2778 first, and its text came out soft. Export without an
alpha channel, capture with the region set to US so counts read `4,736`, and keep copyrighted
covers out of frame.

The description states facts the landing site also states (intervals, the new-card goal,
35 speech languages); change them together.

**Neither open source store can take the app as it is built today** (checked for #348):

- **F-Droid** builds from source, and rejects both prebuilt `libpubkycore.so` files in
  `shared/src/androidMain/jniLibs/` (they would have to be built from `pubky-core-ffi-fork`'s Rust
  in the recipe) and the proprietary Google Play services dependencies —
  `play-services-code-scanner` and `credentials-play-services-auth`. It would need a flavor without
  either.
- **IzzyOnDroid** accepts the prebuilt native library, but its scanner blocks the same two Play
  services libraries, and it asks for the Play dependency-info blob to be off
  (`dependenciesInfo { includeInApk = false }`).
