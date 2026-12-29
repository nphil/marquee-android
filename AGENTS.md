# Agent guide: Marquee for Android

A native Plex client for Android tablets and phones (Kotlin, Jetpack Compose, Material 3 Expressive, Media3), the sibling of [Marquee for iPhone](https://github.com/nphil/marquee-ios). Both share the iPhone app's Swift core. It is published as signed APKs on GitHub releases, which Obtainium tracks.

Read first: `docs/PLAN.md` (how each part works and what differs from the iPhone), `docs/PLAYBACK.md` (who owns playback), then `core/docs/DESIGN.md` (the feature specification).

## Layout

| Path | Holds |
|---|---|
| `app/` | The Android app. `src/main/java/com/nphil/marquee/`: `session/`, `core/` (Kotlin side of the bridge), `playback/`, `ui/` (screens), one folder per feature (`downloads/`, `live/`, `tvremote/`, `link/`, `bigscreen/`, `backup/`, `cast/`, `airplay/`, `discover/`, `seerr/`, `diagnostics/`, `browse/`) and `data/` (settings and secrets). `src/test/` unit tests, `src/androidTest/` emulator tests with fixtures |
| `bridge/` | Swift package: `MarqueeBridge` (MarqueeCore behind JNI, JSON in and out), `MarqueeDiagnostics` (the iPhone's log), `CMarqueeJNI`, their tests and `build-android.sh` |
| `core/` | Git submodule: `nphil/marquee-ios`, pinned to a commit on its `main`. MarqueeCore, the FakePlex fixtures, themes and shared docs |
| `ffmpeg/` | LGPL-only FFmpeg audio decoders and the MPEG-2 video renderer (`NOTICE`, `versions.properties`, `build.sh`) |
| `baselineprofile/` | Baseline profile generators, `ReleaseWalk` (walks the R8-optimised build) and `BrowseFrameBenchmark` |
| `.github/` | `workflows/android.yml` and `emulator-checks.sh` |

## A shared change

Shared behaviour (Plex, routes, tracks, markers, downloads, guide, Seerr, link, diagnostics rules) is changed in `marquee-ios` first, with its Core tests, and pushed to its `main`. Then this repo moves the pin (`git -C core fetch && git -C core checkout <sha>`, commit `core`) and adapts the bridge. `core/` is never edited for keeps inside this repo. The few rules ported to Kotlin (`TrailerAutoplay`, `ThemeMusic`, `ThemeFade`) change in Core first and are copied. A difference between the apps is recorded in `docs/PLAN.md` with its reason.

## Checking without a full build

Anything long goes to a build worker. `git submodule update --init` comes first.

- Core: `swift test --build-system native --package-path core/Packages/MarqueeCore -c release -Xswiftc -enable-testing`, optimised as the app holds it.
- Bridge and diagnostics, on the host (Swift 6.4.1 and a JDK for `jni.h`), each target in its own run: `swift test --build-system native --package-path bridge --filter MarqueeDiagnosticsTests -Xcc -I"$JAVA_HOME/include" -Xcc -I"$JAVA_HOME/include/linux"`, then `--filter MarqueeBridgeTests`.
- Kotlin: `./gradlew testDebugUnitTest`.
- A build for Android needs Swift 6.4.1 with its Android SDK and NDK r30 (versions pinned in the workflow), `ffmpeg/build.sh arm64-v8a x86_64`, and `android-37.2`. `-Pmarquee.abis=x86_64` builds for an emulator.
- Emulator tests and screenshots run in CI. A branch is checked without releasing by `gh workflow run android --ref <branch>`; pictures are in the `review-screenshots` artifact.

## Workflow and release

Every push to `main` runs `android.yml`, except one that only touches `docs/` or `*.md`: it builds FFmpeg, runs the Swift and Kotlin tests, the emulator checks (tests, `ReleaseWalk`, baseline profile, cold start), then builds, checks and publishes the signed APK as release `vX.Y.Z` and commits `version.properties` (`[skip ci]`).

- The version comes from commit subjects since the last tag: `!` or `BREAKING CHANGE` is major, any `feat:` minor, anything else patch. `versionCode` is the commit count. `version.properties` is CI's.
- The release key is in the repository secrets `ANDROID_KEYSTORE_BASE64` and `ANDROID_KEYSTORE_PASSWORD`; without it nothing is released, and losing it ends in-place updates.
- A release is not a device check. The owner's own tablet or phone is what accepts a change; untested things are listed as untested.

## Rules

- **Clean room.** The Marquee TV app's and PlxNative's code is never read or copied, git history included. Behaviour comes from `core/docs` and Plex's public API.
- **Real servers.** Nothing is deleted or written (watched state, ratings, collections, settings, recordings) on the owner's Plex server or connected services; those paths are tested against the fixtures.
- **No secrets, nothing personal.** The repository is public: no token, key, address, e-mail or personal name in code, fixtures, docs, logs or commits. Tokens stay out of logged URLs; secrets are kept in the Keystore-sealed store.
- **Commit identity** `nphil <1761280+nphil@users.noreply.github.com>`.
- **Push straight to `main`**, after the touched tests pass; docs-only commits carry `[skip ci]`. Fetch and rebase right before pushing.
- **Shared checkouts are never switched or reset.** Work in a git worktree of its own, and remove it and its build output afterwards.
- Every colour comes from the theme; integrations are off until set up; new features log through `Diag`, never a secret or a playback address.
- Docs change in the same commit as the behaviour. They say how it works now, in third person, with no work logs.
