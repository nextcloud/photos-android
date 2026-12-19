<!--
  - SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
  - SPDX-License-Identifier: AGPL-3.0-or-later
-->
# AGENTS.md

Guidance for AI agents (Claude, Codex, Gemini, …) and human contributors working in this repository.

## Project

Nextcloud Photos for Android: a native app for the photos on a Nextcloud server, on par with the iOS app
([nextcloud/photos-apple](https://github.com/nextcloud/photos-apple)).

- **What to build:** [docs/SPEC.md](docs/SPEC.md). It often says "as iOS §x"; then read that section of photos-apple
  `docs/SPEC.md` (and its `docs/reference/*.md`) and implement the same behaviour.
- **What is built:** [docs/STATUS.md](docs/STATUS.md).
- **Plan and decisions:** [issue #1](https://github.com/nextcloud/photos-android/issues/1) and SPEC §2. Do not re-decide
  them in a PR. Propose a spec change first.

## How to work

- **One PR per feature.** Name the spec IDs in the title or description (for example "TL-6 stacks"). Each PR includes
  tests and updates `docs/STATUS.md`.
- **Network code belongs in [android-library](https://github.com/nextcloud/android-library), reusable UI in
  [android-common](https://github.com/nextcloud/android-common)** (SPEC §15). Open the PR there first, then use it here
  (JitPack commit or release; locally with the `includeBuild` switch in `settings.gradle.kts`).
- Compare with the Files app ([nextcloud/android](https://github.com/nextcloud/android)) for conventions and for anything
  that must behave the same (auto upload paths, SSO, push).
- **Data shared with iOS** (edit recipes, smart albums, album covers, SPEC §11) must use exactly the photos-apple formats,
  and keep unknown JSON fields when writing.
- Sign off commits (`git commit -s`, DCO).

## Build and test

```sh
./gradlew assembleGenericDebug                    # F-Droid flavor
./gradlew assembleGplayDebug                      # Google Play flavor
./gradlew verifyRoborazziGenericDebug verifyRoborazziDebug testDebugUnitTest :core:model:test   # unit, Robolectric and screenshot tests
./gradlew recordRoborazziGenericDebug recordRoborazziDebug                     # re-record reference screenshots after a UI change
./gradlew spotlessApply detekt lintGenericDebug    # formatting and static analysis
scripts/analysis/analysis-wrapper.sh               # everything the CI analysis job runs (checks + tests)
```

The flavors are `generic` (F-Droid, no Play Services), `gplay`, `qa` (CI test builds) and `dev` (nightly). Code that
needs Play Services (FCM, ML Kit, Cast, Wear Data Layer) lives only in `src/gplay`, behind interfaces with a
`src/generic` implementation.

Modules use the convention plugins in `build-logic/` (`photos.android.application`, `photos.android.library`,
`photos.android.compose`, `photos.android.feature`, `photos.hilt`, `photos.room`, `photos.jvm.library`,
`photos.screenshots`); a library module's namespace comes from its path (`:core:network` →
`com.nextcloud.photos.core.network`). All versions are in `gradle/libs.versions.toml`.

To build against local checkouts of android-library or android-common, add to `local.properties`:

```properties
photos.localAndroidLibrary=../android-library
photos.localAndroidCommon=../android-common
```

**Real-server tests:** `scripts/test-server.sh` starts a throw-away Nextcloud 33 in Docker (admin / admin), then
`./gradlew :core:network:testDebugUnitTest -Pphotos.testServer=http://127.0.0.1:8089 -Pphotos.testServerTls=https://127.0.0.1:8443`
runs `ServerIntegrationTest` and `CertificateTrustIntegrationTest` (skipped without the properties). The server
keeps what tests and manual checks change; if server tests fail on one that has run for a while (EXIF, capture
offsets, albums, places), run `scripts/test-server.sh reset` (a clean server) before looking for a regression.

**People (Recognize) tests:** `RECOGNIZE=1 scripts/test-server.sh` also installs the Recognize app and writes faces of two
people into its tables (`scripts/recognize-faces.sh`, run it again to start over); `PeopleServerIntegrationTest` in
core/network and the emulator's `PeopleTest` skip themselves on servers without Recognize, so CI's server skips them.

**Nextcloud 36 tests (pending):** "Share via Nextcloud" (SH-7) needs the Sharing app's API, which Nextcloud 36 brings
(capability `sharing.api_versions` with "v1"). Its tests (`SharingApiServerIntegrationTest` in feature/sharing,
`ShareViaNextcloudTest` on the emulator) skip themselves on servers without it, so they do nothing against the default
Nextcloud 33. Run them against a Nextcloud 36 server: `scripts/test-server.sh stop`, then
`NEXTCLOUD_IMAGE=<a Nextcloud 36 image, for example nextcloud:36-apache> scripts/test-server.sh` (it enables the
`sharing` app) and `./gradlew :feature:sharing:testDebugUnitTest -Pphotos.testServer=http://127.0.0.1:8089`
(see issue #55).

**Large library:** `scripts/dev-server.sh` starts a Nextcloud that keeps its data in a Docker volume (port 8090, admin /
admin), and `scripts/seed-photos.sh [count] [seed] [spread|day]` adds generated photos to it (default 20 000 over ten
years; `day` puts them all on one day). `scripts/dev-server.sh login` prints an `nc://login` link for the emulator.
With `SEED_SERVER`, `SEED_USER` and `SEED_PASSWORD` the script uploads to any other server over WebDAV instead.

**Emulator tests:** `app/src/androidTest` holds end-to-end tests that run on an Android emulator against the same
Docker server, in `.github/workflows/emulator.yml` (GitHub-hosted runner with KVM; the emulator reaches the host at
`10.0.2.2`). Local development machines without KVM rely on that workflow. Locally with a device or emulator:
`TLS_HOST=10.0.2.2 scripts/test-server.sh` and
`./gradlew connectedQaDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.testServer=http://10.0.2.2:8089 -Pandroid.testInstrumentationRunnerArguments.testServerTls=https://10.0.2.2:8443`.

**Dependency verification** is on (`gradle/verification-metadata.xml`). After adding or updating a dependency, run
`./gradlew --write-verification-metadata sha256,pgp --export-keys <the build and test tasks>` and commit the changed
metadata and keyring.

CI uses the shared workflows from [android-config](https://github.com/nextcloud/android-config) (do not edit the synced
files in `.github/workflows/` here; change them in android-config). Every PR gets a QA APK.

## Code conventions

- Kotlin only. Compose for UI, except the photo grid, which is a `RecyclerView` (SPEC §2, §6.4).
- Hilt for DI, Room for storage (one library DB per account), coroutines and Flow, WorkManager, kotlinx.serialization,
  Coil 3, Media3, Navigation 3.
- MVVM with one-way data flow: one `StateFlow<UiState>` per screen, and stateless composables with previews.
- `core/model` and `core/domain` are pure Kotlin with no Android dependencies. Features don't depend on each other.
- Tests: hand-written fakes first, MockK only where a fake is impractical, Turbine for Flows, Roborazzi for screenshots.
  Every screenshot test also runs the accessibility checks (`compose.checkAccessibility()` from core/testing, Google's
  Accessibility Test Framework through Roborazzi; `checkTvAccessibility()` on TV): labels, 48 dp touch targets,
  contrast. Suppress a finding only with a comment why; key screens have a 200 % font scale test.
- No magic numbers. Use named constants. detekt and Spotless must pass.
- Strings only in `app/src/main/res/values/strings.xml` (or the module's `values/strings.xml`), counts as `<plurals>`.
  Never edit `values-*` translations; the Nextcloud translation bot pulls them from Transifex along `.tx/config`. A new
  module with strings needs a resource there; `scripts/l10n/check-strings.sh` (workflow "Translations") checks it.
- No analytics, trackers or crash SDKs.

## License headers

Every new file starts with an SPDX header. The year is the year the file is created.

```kotlin
/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: <year> Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
```

```xml
<!--
  ~ Nextcloud Photos - Android Client
  ~
  ~ SPDX-FileCopyrightText: <year> Nextcloud GmbH and Nextcloud contributors
  ~ SPDX-License-Identifier: AGPL-3.0-or-later
  -->
```

Files that cannot carry a header are listed in `REUSE.toml`.
