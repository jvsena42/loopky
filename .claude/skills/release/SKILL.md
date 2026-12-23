---
name: release
description: Bump the four version numbers on a release branch, merge, and tag — the tag workflow builds, signs and publishes everything
disable-model-invocation: true
argument-hint: "[version] (e.g. v0.2.0; suggested from the commits when omitted)"
---

Release process for Loopky. Version: $ARGUMENTS

**A tag is the release.** `.github/workflows/release.yml` builds, signs, verifies and publishes
every artifact a version consists of — the signed APK, the two `loopky` binaries, the `.deb`, the
installer, the update manifest, the container image and the Homebrew formula — and moves `latest`
only after it has downloaded the published binary and run it. `docs/releasing.md` is the reference
for what comes out and how the repository is configured; this file is the runbook.

Your job is four numbers, a merge, a tag, and reading what came out. Nothing here builds an
artifact by hand, and nothing here creates or edits the release before the workflow has made it.

`main` is protected — nothing is committed or pushed to it directly. The version bump goes on a
release branch and reaches `main` through a pull request; the tag is then created on the resulting
merge commit.

## Steps

1. **Settle the version, and ask which version Play is serving.** Both answers are the user's, so
   ask them together, in one question round, before any slow check runs.

   - **Version given**: it must start with `v` followed by semver (e.g. `v0.2.0`). Abort if
     malformed. Abort if the tag already exists (`git tag -l`).
   - **Version omitted**: suggest one rather than aborting. The last release is
     `git tag --sort=-v:refname | head -1`; read what has landed since with
     `git log <last-tag>..origin/main --no-merges --format=%s` and bump by the strongest commit:
     a `!:` subject or a `BREAKING CHANGE` footer → major; any `feat` → minor; otherwise (only
     `fix`/`perf`/chores) → patch. Offer that as the recommended option, the other two bumps as
     alternatives, and state the reason in one line ("3 feat, 5 fix since v1.5.0 → v1.6.0"). If
     nothing at all landed since the last tag, say so and stop — there is nothing to release.
   - **The version live on Google Play** (production track), e.g. `v1.4.0`. Not every tag reaches
     Play, so the Play "What's new" text has to cover everything since *that* version, not since
     the previous tag — someone updating from Play skipped whatever was never uploaded. Offer the
     previous tag as the likely answer, but ask; there is no way to read it from here. It must
     name an existing tag (normalise a missing `v`); ask again if it does not.

   Derive the numeric version by stripping the `v`.

2. **Pre-flight checks**:
   - Working tree clean (`git status`), on `main`, in sync with `origin/main` (`git fetch origin`).
   - `./gradlew detektAll` — abort if it reports issues.
   - `./gradlew :shared:allTests` and `./gradlew :cli-core:test :cli:test` — abort if any fails.
   - Confirm the release secrets exist, because a tag pushed without them fails *after* it is
     public: `gh secret list` must show `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and
     `KEY_PASSWORD`. If any is missing, stop and point the user at `docs/releasing.md` — the
     workflow signs the APK, so the keys have to be in the repository, not on the laptop.

3. **Create the release branch**: `git switch -c chore/version-<numeric_version>` off `main`.

4. **Bump the version numbers (one commit)**:
   - `androidApp/build.gradle.kts` — `versionName` to the numeric version, `versionCode` + 1.
   - `iosApp/Configuration/Config.xcconfig` — `MARKETING_VERSION` to the numeric version and
     `CURRENT_PROJECT_VERSION` to the **same number as the new Android `versionCode`**, keeping the
     two build numbers in lockstep. This xcconfig is the base configuration for the project's build
     configs; `Info.plist` carries no version keys.
   - `gradle.properties` — `loopkyCliVersion` to the numeric version. This is the **single source**
     for `loopky --version` (compiled in by `:cli-core:generateCliVersion`), the `.deb`'s `Version:`,
     and the container image tag.
   - `plugins/loopky/.claude-plugin/plugin.json` and `plugins/loopky/.codex-plugin/plugin.json` — the
     agent plugin's `version`, to the same numeric version; the `version` in `.claude-plugin/marketplace.json`; and
     `source.ref` in it and in `.agents/plugins/marketplace.json` to the new tag
     (`v<x.y.z>`), which is the copy of the skill users install. `/plugin update` compares the
     version, so a stale one
     leaves every installed copy of the skill where it was; `AgentPluginTest` fails until it matches.

   `release.yml`'s first job compares all of them against the tag and refuses to build anything when
   they disagree, because the alternative is worse: a `v0.8.0` release whose binary answers
   `loopky 0.1.0`, and `install.sh` ends by printing `--version`, so the wrong number is the first
   thing a new user sees. It reports **every** mismatch rather than the first — the tag is already
   public by the time the job runs, and being told about one number, re-tagging, and being told
   about the next is the same public mistake made twice.

   `Config.xcconfig` is tracked in git and its `TEAM_ID` is intentionally empty — a real one lives
   in the gitignored `Local.xcconfig` beside it, and must never be committed. Verify by inspecting **added lines only**:
   `git diff | grep -E "^\+[^+]"` must show exactly the five version lines and nothing else. Do not
   grep the whole diff: `TEAM_ID=` sits a few lines above the version block, so it always appears
   as an unchanged context line and a naive grep aborts the release on every run.

   Commit: `chore: bump version to <numeric_version>`.

5. **Open the pull request**:
   - `git push -u origin chore/version-<numeric_version>`.
   - `gh pr create` targeting `main`, title `chore: bump version to <numeric_version>`, with a body
     covering Summary, Changes and Test plan. There is no PR template in this repo.
   - Print the PR URL.

6. **Wait for the PR to merge**: `main` *requires* two CI contexts — `Kotlin lint (detekt)` and
   `Unit tests + Android build` — and requires the branch to be up to date with `main`, but
   requires no approving review. Two more jobs run without being required, `CLI on Linux x86_64`
   and `CLI as a native binary`; the second builds the artifact the release is about to publish, so
   **do not merge past a failure in it** even though GitHub will let you. Watch with
   `gh pr checks --watch`, then merge, or `gh pr merge --auto` if the user asks. Do not proceed
   until `gh pr view --json state` reports `MERGED`. Then `git switch main && git pull origin main`.

7. **Preview the release notes** — the same script the workflow runs, so what you show the user is
   what the tag will publish:

   ```shell
   .github/scripts/changelog.sh <version>
   ```

   The tag does not exist yet, so the script reads `HEAD` and says so on stderr, while still naming
   `<version>` in the compare link. Do not "fix" that warning by tagging first — the confirmation
   in step 8 is what the preview exists to inform.

   It groups `feat:`/`fix:`/`perf:` subjects by scope and drops chore/ci/docs/test/refactor,
   including this release's own version bump. Read it. If a subject is mislabelled or a group of
   commits deserves one sentence rather than six, note that now — step 9 is where you rewrite it,
   after the release exists, so there is one writer and no race.

8. **Confirm, then tag**. Show the user the previewed notes and state plainly what pushing the tag
   does: it builds and **publishes a public GitHub release**, and it **pushes a container image to
   `ghcr.io`**. Say both out loud. A registry push cannot be taken back the way an unpublished
   artifact can. Get explicit approval before continuing.

   - `git tag -a <version> -m "Release <version>"`.
   - Confirm it landed on the merge commit: `git rev-list -n1 <version>` equals `main`'s tip.
   - `git push origin <version>` (tags push fine; only branch pushes to `main` are blocked).

9. **Watch the workflow, then do the things it cannot**:

   Everything this step produces for the user goes in one folder, `~/Desktop/Loopky-<numeric_version>/`
   (`mkdir -p` it first): the `.aab`, the Play "What's new" file and the `.ipa`.

   **On macOS, start the iOS build first.** `release.yml` does not build iOS. If `uname -s` prints
   `Darwin`, run the `ios-ipa` skill now, with that folder as its output directory, so the `.ipa` builds
   while the workflow runs. That skill sets `disable-model-invocation`, so the Skill tool cannot
   call it: read `.claude/skills/ios-ipa/SKILL.md` and follow its steps. Its `build-ipa.sh` runs in
   the background; do not wait on it before watching the workflow. Its preconditions (a `TEAM_ID`
   in `Local.xcconfig`, a clean `iosApp/`, a build number App Store Connect has not seen) stop the
   iOS build only; report the failure in step 10 and carry on with the release. On any other OS,
   skip it and say in step 10 that the `.ipa` still has to be built on a Mac with `/ios-ipa`.

   ```shell
   gh run watch "$(gh run list --workflow=release.yml --limit 1 --json databaseId -q '.[0].databaseId')"
   ```

   It takes roughly fifteen minutes. When it is green the release is complete and verified — the
   workflow asserts every asset name the installer fetches, downloads the published Linux binary
   over its public URL and runs `--version` on it, and only then moves `latest` from `mark-latest`. Do not
   re-check those by hand; read the run summary, which prints the release URL, the image tag and
   the remaining manual steps.

   - **Download the `play-bundle` artifact** from the run and hand the user the path to
     `Loopky-<numeric_version>.aab`. It is deliberately not a release asset — an AAB cannot be
     installed — and it is what gets uploaded to the Play Console by hand.

     ```shell
     gh run download <run-id> --name play-bundle --dir ~/Desktop/Loopky-<numeric_version>
     ```

     `Loopky-<numeric_version>-native-debug-symbols.zip` is in there too. Tell the user to upload it
     after the bundle: App bundle explorer → the version → Downloads → native debug symbols.

   - **Rewrite the notes if step 7 said they needed it**:
     `gh release edit <version> --notes-file <file>`. A workflow re-run leaves edited notes alone.

   - **Write the Play Store "What's new" text in every store language.** Read the range from the
     Play version step 1 recorded: `.github/scripts/changelog.sh <version> <play-version>`. It is
     a source, not the text — rewrite it for someone who only has the Android app:
     - Keep only what an Android user can notice. Drop CLI, agent-plugin, iOS-only, release and
       tooling entries, and fold related commits into one line. Plain words, no scopes, no issue
       numbers, no commit-speak; a short bulleted list (`• `) or two or three sentences.
     - **500 characters per language, hard** — Play rejects the whole release form over it. Count
       each translation, not only the English; German and French run longest.
     - One block per directory in `fastlane/metadata/android/` (today `en-US`, `pt-BR`, `de-DE`,
       `es-ES`, `fr-FR`, `it-IT`, `vi`, `ja-JP`, `ko-KR`, `zh-CN`, `zh-TW`), which are the Play
       listing's locales. `zh-CN` is Simplified and `zh-TW` Traditional — two translations, not
       one converted. Use the same names for features the app's own strings use
       (`androidApp/src/main/res/values-*/strings.xml`), so the note and the screen agree. Never
       translate "Loopky".
     - Emit it in the Play Console's paste format, which fills every language at once:

       ```
       <en-US>
       • …
       </en-US>
       <pt-BR>
       • …
       </pt-BR>
       ```

     Write it to `~/Desktop/Loopky-<numeric_version>/play-release-notes.txt` and also print it,
     so it can be pasted into the release form beside the `.aab`. If the range holds nothing an
     Android user would notice, say so and offer the generic "Bug fixes and improvements" in each
     language rather than inventing a feature.

   If the run is red, `docs/releasing.md` has the recovery per failure. The short version: nothing
   is published until every build job is green, so a failed run leaves the previous release
   installable and `latest` where it was.

10. **Summarize**: delete the merged release branch (`git branch -d chore/version-<numeric_version>`)
    and print the release URL, the new Android `versionCode`/`versionName`, the iOS
    `MARKETING_VERSION`/`CURRENT_PROJECT_VERSION`, `loopkyCliVersion`, the path to the `.aab`
    waiting for the Play Console and to its translated "What's new" file (and the Play version the
    notes were written from), the path to the `.ipa` waiting for Transporter with the signing
    identity `build-ipa.sh` printed (or why it was not built), and the install one-liner from
    `cli/README.md`.

    Say out loud whether the `plugin` branch moved: the *Plugin branch* job copies
    `plugins/loopky/` there and checks it against the tag. It is what Anthropic's plugin directory
    downloads, so a skipped or red job leaves the directory serving the previous skill.

    Say out loud whether the Homebrew tap was updated. The workflow pushes it when
    `HOMEBREW_TAP_TOKEN` is set and warns in the run summary when it is not — "Homebrew not
    updated, no tap token" is a fine outcome to report and a bad one to leave implied, because
    `loopky update` refuses on a Homebrew install with exit 11 and tells the user to run
    `brew upgrade` (Architecture.md §13.12). Stale, that instruction leads nowhere.

## Important

- Abort immediately if any step fails.
- Never commit or push directly to `main` — it is protected. The version bump always goes through
  the release branch and its PR.
- Ask for confirmation before pushing the tag (step 8), and say explicitly that it publishes a
  public release **and** a container image to `ghcr.io`. That one is not retractable.
- Run `git commit`, `git push` and `gh pr create` as **separate** commands, never chained into one.
  Chained, a declined or interrupted call can leave the commit and push already done while the PR
  is missing, and the run then looks inconsistent. If a step seems to have half-run, re-check the
  real state (`git log`, `git ls-remote --heads origin <branch>`, `gh pr list`) before redoing
  anything — `git rev-parse @{u}` can fail on a branch that *was* pushed, when its remote-tracking
  ref is simply not fetched yet.
- **Do not build, sign, verify or upload any artifact by hand, and do not create the release.** The
  workflow owns all of it, and a second writer is what the old runbook spent a page working around.
  If something is missing from the release, the fix is to re-run the workflow, not to `gh release
  upload` past it.
- **The four numbers are one release.** The workflow refuses the build when the tag and the source
  disagree, which is the good failure; the bad one is skipping a bump, having the workflow stop, and
  hand-fixing the release page so the binary and the tag say different things.
- Never print, log, or commit any value from `local.properties` — it holds the signing credentials
  and the Unsplash key, and it is gitignored for that reason. Refer to the constants by name only,
  and never commit a real `TEAM_ID`. The workflow reads its copies from repository secrets; those
  are set once, by hand, per `docs/releasing.md`.
