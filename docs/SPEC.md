<!--
  - SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
  - SPDX-License-Identifier: AGPL-3.0-or-later
-->
# Nextcloud Photos for Android: specification

This is the target the app is built towards. What is built so far is in [STATUS.md](STATUS.md), and how to work in this
repository is in [AGENTS.md](../AGENTS.md).

The app has to be on par with the Nextcloud Photos app for Apple devices ([nextcloud/photos-apple](https://github.com/nextcloud/photos-apple),
"the iOS app" below). Where this document says **"as iOS §x"**, the behaviour, server requests and edge cases of
photos-apple `docs/SPEC.md` §x apply unchanged, and the Android-specific parts are listed here. When the two documents
disagree, this one wins. Feature IDs (TL-1, VW-3, …) are the same as in the iOS spec wherever a feature exists there.
New Android-only IDs have an `A` suffix (for example `BK-3A`).

Reference material:
- photos-apple `docs/SPEC.md`: the iOS spec (behaviour, decisions, server API usage)
- photos-apple `docs/reference/photos-server-api.md`, `photos-extended-api.md`, `nextcloud-ios-and-nextcloudkit.md`: wire formats
- photos-apple `docs/EDIT-FORMAT.md`: edit recipes (§7.16)
- The Nextcloud Photos server app ([nextcloud/photos](https://github.com/nextcloud/photos)) and server ([nextcloud/server](https://github.com/nextcloud/server))
- The Files app ([nextcloud/android](https://github.com/nextcloud/android)) for conventions, and for auto upload (§7.18)
- Plan and decisions: [issue #1](https://github.com/nextcloud/photos-android/issues/1)

---

## 1. Product

### 1.1 Goal

A native Android app that gives the photos on a user's Nextcloud a fast home on phones, tablets, foldables, ChromeOS,
Android TV and Wear OS. It is comparable to Google Photos, Apple Photos and the Windows Photos app, and on par with the iOS app.
It works with the Photos app that ships with Nextcloud, so nothing needs to be installed on the server.

### 1.2 Principles

1. **Fast and offline first.** The library is indexed on the device and opens and scrolls without waiting for the server,
   also with 100 000 photos and offline.
2. **Backup you can trust.** Never uploads a photo twice (also not what the Files app already uploaded), shows what is not
   backed up yet, and compares checksums before anything is removed from the phone.
3. **Private.** No analytics, ads or trackers. Smart features run on the device. No photo goes anywhere but the user's Nextcloud.
4. **Non-destructive.** Edits are recipes next to the photo (§7.16). The original is never lost.
5. **Native Android.** Material 3 Expressive, adaptive layouts, predictive back, system photo picker and share sheet, and
   Android's own privacy model (partial media access, notification permission).
6. **Shared code.** Networking goes into android-library and reusable UI into android-common (§15), so other Nextcloud
   apps benefit too.

### 1.3 Non-goals

- No AI models of our own that are downloaded at runtime, and no photo is sent to a third party for analysis.
- No editing of videos beyond trimming (as iOS).
- No server-side component. Optional server features are used when present (feature detection, §5.3).
- No Huawei/HMS flavor.

### 1.4 Release scope

Version 1.0 ships only when it has **full parity** with the iOS app, as listed in §7–§10. Development happens in the
milestones of §16, and beta builds go to testers along the way (QA builds per PR, then a `dev` flavor).

---

## 2. Decisions

| Topic | Decision | Files app, for comparison |
|---|---|---|
| Application id / name | `com.nextcloud.android.photos`, "Nextcloud Photos" | `com.nextcloud.client` |
| License | AGPL-3.0-or-later | AGPL-3.0-or-later for new code |
| Flavors | `gplay` (FCM, ML Kit), `generic` (F-Droid: UnifiedPush, no Play Services, no on-device ML), `qa` (CI test builds, `.qa` suffix), `dev` (nightly, `.dev` suffix) | gplay, generic, huawei, qa, dev |
| Min / target SDK | minSdk 26, compileSdk 37, targetSdk = latest stable | minSdk 28, targetSdk 36 |
| Server | Nextcloud 33 or later with its Photos app; newer features switched on by detection | — |
| Sign-in | Both: an existing Files account via Android-SingleSignOn, or the app's own Login Flow v2 | Login Flow v2, AccountManager |
| Form factors | Phone, tablet and foldable, ChromeOS/desktop, Android TV, Wear OS | Phone, tablet |
| Design | Material 3 Expressive, accent colours from the server theme (android-common) | Material 3, Views |
| UI toolkit | Jetpack Compose everywhere, **except the timeline/photo grid**, which is a `RecyclerView` (Views) hosted in Compose for scroll performance with 100 000 items | Views, some Compose |
| Navigation | Navigation 3, single Activity, adaptive list-detail scenes, predictive back | Activities + Fragments |
| DI | Hilt | Dagger 2 + dagger-android |
| Database | Room with FTS, **one database per account** | one Room DB for all accounts |
| Account storage | Accounts in an app-level Room DB, app passwords encrypted with an Android Keystore key; SSO accounts are referenced, not copied | AccountManager |
| Async | Kotlin coroutines and Flow, WorkManager for background work | Coroutines, WorkManager, EventBus |
| Images | Coil 3; the Nextcloud integration lives in android-common | Glide 5, Coil 2 |
| Video | Media3 (ExoPlayer, OkHttp data source) | Media3 |
| JSON | kotlinx.serialization only | Gson + kotlinx.serialization |
| Maps | MapLibre Compose with OpenFreeMap tiles; shared map setup in android-common (same as Talk) | osmdroid |
| Networking | android-library for every server call; new Photos endpoints are added there, not in the app | android-library |
| Build | Multi-module, `build-logic` convention plugins, version catalog, `includeBuild` switch for local android-library/android-common, Gradle dependency verification | same |
| Static analysis | detekt, Spotless (ktlint), Android lint with Compose lint rules | + SpotBugs |
| Tests | JUnit 4, hand-written fakes plus MockK, Turbine for Flows, Robolectric, Roborazzi screenshots, Compose UI tests, a few emulator end-to-end tests against a test server | Mockito + MockK, Espresso, Shot |
| Cross-platform data | Shared with iOS: **edit recipes and albums** (server albums, smart albums, album covers). Other settings stay per platform | — |
| Backup layout | **Same as the Files app's auto upload** (folder, subfolders, names), so the two apps and switching between them never produce duplicates | — |
| Deleting | Moves to the Nextcloud trash bin (shown as "Recently deleted") with an Undo snackbar. Deleting on the phone never deletes on the server | deletes on server |
| Delivery | One PR per feature, citing spec IDs, with tests and a STATUS.md update; android-library/android-common changes land first as PRs in those repos | — |

---

## 3. Platforms and form factors

| Form factor | Layout | Notes |
|---|---|---|
| Phone | Bottom navigation bar (Library, Collections, Search), full-screen viewer | Portrait first; landscape supported everywhere |
| Tablet, foldable (unfolded), large windows | Navigation rail or a permanent drawer (the sidebar of iOS §19.1), list-detail scenes, viewer with an info pane beside it | Multi-window, drag and drop between windows and apps |
| ChromeOS / desktop mode | As tablet, plus keyboard shortcuts (§6.6), mouse hover states, right-click context menus, resizable windows, scroll-wheel zoom | Same APK |
| Android TV | Separate `:tv` app module, Compose for TV (`androidx.tv`) | As iOS §15.3 Apple TV, see §9 |
| Wear OS | Separate `:wear` app module, Compose for Wear OS, Tiles and complications | As iOS §15.3 Apple Watch, see §10 |

Window size classes (`WindowSizeClass`, compact/medium/expanded) choose the layout. Never use the device type.

---

## 4. Architecture

### 4.1 Modules

```
app/                       phone/tablet/ChromeOS application: Activity, navigation graph, Hilt setup, flavors
tv/                        Android TV application (§9)
wear/                      Wear OS application (§10)
build-logic/               convention plugins (android-app, android-library, compose, hilt, room, detekt, spotless)
core/model                 value types: MediaItem, Album, Person, Place, Account, ServerFeatures …  (pure Kotlin, no Android)
core/domain                pure algorithms: timeline sections, stacks/bursts, memories, duplicates, best shot scoring,
                           search query parsing, smart-album rules, edit-recipe model  (pure Kotlin, unit-tested)
core/network               thin, testable wrappers over android-library (OwnCloudClient per account), feature detection
core/database              Room: AccountsDatabase (app-wide) and LibraryDatabase (one per account), DAOs, FTS, migrations
core/data                  repositories, sync engine, outbox (queued writes), account services
core/media                 Coil setup (via android-common), preview cache policy, originals, Media3 player pool
core/backup                backup engine (§7.18): MediaStore scanner, ledger, matcher, uploader, WorkManager workers
core/ml                    interface for on-device intelligence; `gplay` implementation with ML Kit, `generic` no-op
core/editing               recipe rendering (AGSL/RenderEffect + GPU, CPU fallback), presets, masks
core/designsystem          theme (server theme from android-common), Material 3 Expressive tokens, shared components
core/testing               fakes (FakeDavServer, FakeMediaStore, FakeClock), test fixtures from photos-apple
feature/library            timeline grid (RecyclerView), zoom levels, date scrubber, memories strip
feature/viewer             pager, zoom, video, Live Photos (motion photos), info pane
feature/albums             albums, shared albums, smart albums, sharing
feature/discover           memories, places/map, people, tags, folders, shared with you, archive, recently deleted
feature/search             search with chips, command palette
feature/editor             photo editor
feature/backup             backup settings and status, free up space, imports
feature/cleanup            duplicates, similar shots, large videos, screenshots, best shot
feature/organize           metadata editing: date, time zone and place of one or many photos (§7.16)
feature/settings           settings, accounts, about, diagnostics
feature/login              SSO account picker, Login Flow v2 (UI from android-common), QR code
widgets/                   Glance widgets, Quick Settings tile
shortcuts/                 launcher shortcuts, App Actions, AppSearch for the system's search (§7.23)
```

Rules: `core/model` and `core/domain` have no Android dependencies. Features depend only on `core/*`, never on each other.
They navigate through route types defined in `app`.

### 4.2 Layers and state

- **MVVM with one-way data flow.** Each screen has a `@HiltViewModel` exposing one `StateFlow<UiState>`, and takes events as
  function calls. Compose screens are stateless (`Screen(state, onEvent)`) and previewable.
- Repositories expose `Flow`s from Room. The UI never waits for the network. The network only updates Room.
- Writes (favourite, move, album changes, tags, edits) go to the **outbox** first: they are applied to Room optimistically
  and sent by a worker, with retry and backoff (as iOS §5.4.5 conflict rules).

### 4.3 Accounts and sessions

- `AccountsDatabase` (app-wide Room DB): account id, server URL, user id, display name, kind (`sso` | `own`), Keystore
  alias of the encrypted app password, server features, last sync.
- **Own logins:** the app password is encrypted with an AES-GCM key in the Android Keystore
  (`setUserAuthenticationRequired(false)`, not exportable). It is excluded from backups (`dataExtractionRules`).
- **SSO accounts:** only the account name is stored. Requests go through android-library with the SSO credentials of the
  Files app. When the Files app or its account disappears, the app shows "Account no longer available" with Remove and Log in again.
- Each account has its own `LibraryDatabase` file (`library-<accountId>.db`), preview cache folder, offline folder and
  WorkManager tags. **Removing an account** deletes all of them (as iOS `AccountPurge`): database, caches, offline files,
  Keystore key, push registration, widgets' data and scheduled work.
- **Remote wipe** (as iOS §5.1): checked at login and on 401, and confirmed to the server after the purge.

### 4.4 Concurrency and background work

- Coroutines with structured scopes. `Dispatchers.IO` for disk and network, a limited-parallelism dispatcher for image
  decoding and ML.
- WorkManager is used for: incremental sync (periodic, 15 min minimum, plus on app start and on push or notify_push), backup
  (§7.18), offline downloads, the outbox, ML indexing (charging and idle only), and cache trimming.
- Long backups run as **expedited work with a foreground service** of type `dataSync`, plus a progress notification
  (Android 14+: `FOREGROUND_SERVICE_DATA_SYNC`). "Back up now" started by the user uses a user-initiated data transfer job
  (Android 14+, `JobInfo.Builder.setUserInitiated(true)`) where possible, because the system does not stop those.

### 4.5 Logging and diagnostics

Logging in the app process with a ring buffer on disk (no personal data: no file names in release logs, server host
hashed). Settings › Advanced › "Export diagnostics" shares a zip of the log, the server features and the app and device
version (as iOS §4.5).

### 4.6 Deep links

`nc-photos://` and an app link scheme carry the same routes as iOS §4.8 (`photo/<fileId>`, `album/<name>`,
`album/shared/<name>`, `person/<id>`, `place/<id>`, `memory/<id>`, `onthisday/<date>`, `search?q=`), with an optional
account part. They are used by widgets, notifications, shortcuts, Wear OS and the TV.

---

## 5. Server integration

### 5.1 Authentication

- **SSO** (Android-SingleSignOn): when the Files app is installed, the first screen offers its accounts ("Continue as
  user@cloud.example.com"). If the SSO library is not available, this option is hidden.
- **Login Flow v2:** the operation lives in **android-library** (§15.1) and the UI (server address, QR code scan, browser
  hand-off with Custom Tabs, polling) in **android-common** (§15.2).
- QR codes and `nc://login/server:…&user:…&password:…` links ask "Log in to <host> as <user>?" before anything is sent (as iOS §5.1).
- Logging in to an `http://` server asks for confirmation (not for localhost).
- Custom certificates: android-library's certificate trust flow ("Trust this certificate?") with the fingerprint shown.
- MDM / managed configuration (`app_restrictions.xml`): `serverUrl` (fixed server), `disableBackup`,
  `disableExternalSharing`, `disableScreenshots`. These are the Android counterparts of iOS §5.1.9.

### 5.2 Feature detection

As iOS §5.3: capabilities (OCS), the Photos app version, and the optional apps Recognize, Contacts, notify_push, Tags,
Trash bin, Talk and the companion (extended) API. Detection runs at login, at app start (at most hourly) and on a
capabilities ETag change. It is stored per account (`ServerFeatures`). Every feature in §7 says what it requires, and is
hidden (not disabled) when that is missing.

### 5.3 Local index and sync

As iOS §5.4 (what is indexed, initial and incremental sync, conflict rules). Android specifics:
- Schema in Room (one DB per account): `media`, `media_fts` (FTS4, Room `@Fts4`), `album`, `album_item`, `person`,
  `face`, `place`, `tag`, `media_tag`, `memory`, `outbox`, `sync_state`, `edit_recipe`, `ml_label`, `ml_face` and
  `backup_ledger` (§7.18.3).
- The initial sync pages through a WebDAV SEARCH over the timeline folders (`photosSourceFolders`). The first screen
  appears after the first page (< 3 s). Progress is shown as "Loading your library — 12,000 of 48,213" when the total is known.
- Incremental sync: one PROPFIND per source root with ETag comparison, going deeper only where ETags changed. notify_push
  (when installed) triggers it within seconds.
- The sync engine is pure Kotlin against interfaces and is tested with `FakeDavServer` (fixtures recorded from photos-apple
  `Fixtures/` and from stock Photos 8/9).

### 5.4 Previews, originals, video, motion photos

- **Previews:** `/index.php/core/preview?fileId=&x=&y=&a=&mimeFallback=true` in the sizes 256 (grid), 1024 (viewer
  first) and 4096 (zoom), loaded through Coil 3 with the android-common Nextcloud fetcher (§15.2). The cache key is
  account + fileId + ETag + size. BlurHash (`nc:metadata-blurhash`) is shown as the placeholder.
- **Disk cache:** a size limit in Settings › Storage (default 2 GB). It is trimmed by importance (favourites, recent, albums
  made available offline last; as iOS §18.2). Recent months are prefetched as ready-made tiles (as iOS §22.4).
- **Originals:** downloaded on demand for zoom beyond 4096, export, edit and share; setting "Load originals automatically":
  Wi-Fi / always / never.
- **Video:** Media3 with the OkHttp data source and the account's credentials, HLS/streaming via WebDAV range requests.
  The server may need to convert HEVC; the player shows "Preparing video…" while the server converts, and an error with a
  reason and "Try again" on failure (as iOS §5.5.3). Only the visible page holds a player (`PlayerPool` with one active
  and one preloaded instance).
- **Live Photos and motion photos:** iOS Live Photos (a HEIC/JPEG plus a MOV linked by `nc:metadata-files-live-photo`)
  play on long press in the viewer and, if the setting is on, muted in the grid. Android motion photos (JPEG/HEIC with an
  embedded MP4, `MicroVideo`/`MotionPhoto` XMP) play the same way, from the embedded video.

---

## 6. User experience

### 6.1 Information architecture

**Phone** — a bottom bar with three destinations (as iOS §6.2):
1. **Library** — the timeline with its memories strip. Its top bar has the filter menu (All / Photos / Videos /
   Favourites), Select, and the account avatar (accounts, Settings, Upload, backup status).
2. **Collections** — Favourites, Memories, People, Places; Albums (with smart albums), Shared (shared albums, "Shared with
   you"). A "Utilities" group: Folders, Tags, Archive, Recently deleted, Clean up, Insights, Backup.
3. **Search** — unified search (§7.7).

**Medium/expanded windows** — a navigation rail (medium) or permanent navigation drawer (expanded) with the same entries
as the iOS sidebar (§19.1): Library, Favourites, Memories, People, Places, Albums (top albums listed), Shared, Utilities
(collapsible). The account row sits at the bottom. List-detail panes are used for Albums, People and Places, and the viewer
shows the info pane beside the photo.

### 6.2 Design

- **Material 3 Expressive** components, motion and shapes. Colours come from the server theme through android-common
  `ServerTheme`/`MaterialSchemes`, with dynamic colour (Material You) as a user option.
- Edge to edge everywhere. Photos run under the system bars, and the grid shows floating date pills while scrolling (as iOS §17.2).
- Shared element transitions (Compose `SharedTransitionLayout`) between grid tile, viewer and back, so "the photo lands
  back in its tile". Predictive back previews this.
- Haptics on selection, zoom level change and favourite. Reduced motion (`ANIMATOR_DURATION_SCALE == 0` or
  "Remove animations") turns transitions into fades.
- No spinners where content can be shown: skeletons, BlurHash, then preview (as iOS §15.5).

### 6.3 Empty, loading and error states

Every empty and error state has an action ("Sync now", "Try again", "Open settings"), as iOS §6.3, built on android-common
`ContentUnavailableView` (extended with an action, §15.2). An offline banner shows above the content, not in a dialog.

### 6.4 Photo grid

- A `RecyclerView` with a custom `GridLayoutManager`/span logic, hosted in Compose through `AndroidView`, with `ListAdapter`
  + `AsyncListDiffer` on a background thread and stable ids (fileId). Tiles are Views with Coil 3 `ImageView` loading.
- **Zoom levels:** pinch moves between Years → Months → Days → All photos (and 3–9 columns within All photos). The anchor
  photo under the fingers stays in place (as iOS §17.5).
- Square tiles or the aspect-ratio layout (setting). Sections are days, with month and year headers. Day names ("moments") when available.
- **Date scrubber:** a draggable thumb with year labels and a month bubble, replacing the fast scroller (as iOS §7.1 TL scrubber).
- **Selection:** long press starts it, dragging extends it (drag-to-select like Google Photos), and tapping a section header
  selects the day. Shift/Ctrl-click and Ctrl+A work on ChromeOS.
- Badges: video duration, Live/motion photo, stack count, favourite, "not backed up yet" (§7.18.7), available offline, shared.

### 6.5 Accessibility and localisation

- TalkBack labels on every tile ("Photo, 3 March 2025, Lisbon, favourite"), using the AI caption when available. Custom
  accessibility actions on tiles: favourite, select, share, delete.
- Font scale up to 200 %, minimum touch targets of 48 dp, and contrast that passes in both themes.
- All strings in `strings.xml` with plurals, translated through Transifex as in the other Nextcloud Android apps. RTL works.
- Accessibility checks run in the Compose UI tests (`enableAccessibilityChecks`) and in Roborazzi with large fonts.

### 6.6 Keyboard and mouse (ChromeOS, tablets with keyboards)

Arrow keys move through the grid and viewer, Space starts a quick preview, Enter opens, Esc closes, Ctrl+A selects all,
Delete deletes, F favourites, I shows info, E edits, Ctrl+K opens the command palette, Ctrl +/- zooms, and Ctrl+Z undoes. Right click
opens context menus, hover shows tile actions, and the scroll wheel with Ctrl zooms the grid. Drag and drop works between
windows, with Files, and with other apps (`DragAndDropTarget`, `ClipData` with content URIs, originals provided through a
`FileProvider` and downloaded lazily).

---

## 7. Features

Each feature names its milestone (§16). "Requires" names the server features from §5.2.

### 7.1 Timeline (Library) — M1

TL-1 to TL-7 as iOS §7.1: views (All / Photos / Videos / Favourites), order by capture time with the photo's own time zone,
memories strip, filters, pull to refresh with sync status, stacks (RAW+JPEG, HEIC+JPEG, camera bursts) and timeline folders.
- **TL-8A** "Not backed up yet" device photos appear in the timeline with a badge when backup is on (§7.18.7).
- **TL-9A** Moments: days that belong together get a name ("Weekend in Lisbon"), as iOS §16.1.

### 7.2 Viewer — M1

VW-1 to VW-6 as iOS §7.2, with these Android equivalents:
- Pager: `HorizontalPager` with a zoomable image (custom `Modifier` with pinch, double-tap and fling, plus a subsampled
  tile decoder for the 4096 preview and originals). Swipe down closes and returns the photo to its tile.
- Video: Media3 `PlayerSurface` with Material controls, Picture in Picture, Chromecast in `gplay` only (Cast SDK).
- Live Text and Visual Look Up (VW-4): in `gplay`, ML Kit text recognition makes text selectable and copyable, and "Search
  with Lens" hands off to Google Lens when installed. In `generic`, server OCR (TaskProcessing) is used when available.
- Slideshow (VW-5): crossfade or Ken Burns, interval setting, loop, plays videos. It also starts from albums and memories.
- **VW-7A** "Use as" (wallpaper, contact photo) through `Intent.ACTION_ATTACH_DATA`.

### 7.3 Selection actions — M1

As iOS §7.3: favourite, add to album, share (system share sheet with originals, or a share link), export / save to the
device (MediaStore insert into `Pictures/Nextcloud Photos`, keeping EXIF date and location), and delete. **Delete** moves
to the server trash with an **Undo** snackbar (§2). Undo also covers favourite, archive and remove from album (Ctrl+Z on
keyboards).

### 7.4 Info pane — M1

As iOS §7.4: file name (rename if own), date and time with time zone, camera, lens, exposure, dimensions, size, type, folder,
map (MapLibre, static snapshot), people, tags, AI caption, comments (Nextcloud comments API). It is a bottom sheet when
the window is compact and a side pane otherwise.

### 7.5 Albums — M2

AL-1 to AL-8 as iOS §7.5: list, create, rename, delete, add from the grid in selection mode, remove, cover, sort,
location, collaborative albums, public album links, and opening links to public albums. Album covers chosen in the app
use the iOS file `/.nextcloud-photos/album-covers.json` (shared format, §11).

### 7.6 Sharing — M2

SH-1 to SH-9 as iOS §7.6. Shares of photos and folders ("Share via Nextcloud", SH-7) use the **android-common Compose
share screen** (users, groups, teams, email, links; password, expiry, hide download, label, note and permissions as the
server offers them). That screen works only with the **Sharing app's API** (`/ocs/v2.php/apps/sharing/api/v1`,
Nextcloud 36+, capability `sharing.api_versions` with "v1"); unlike iOS, the files_sharing OCS API is not used, so
"Share via Nextcloud" is offered only on Nextcloud 36 and newer and hidden on older servers (decided in the SH-7 PR;
verification on Nextcloud 36 in issue #55). "Share" (the system share sheet with the originals) is a different action
and stays on every server. With the managed `disableExternalSharing`, the share screen offers no links and no email.
Partner sharing (received folder shares shown in the timeline with a badge) and activity in shared albums ("3 new photos
in Lisbon 2025") are included.

### 7.7 Search, filters and smart albums — M5

SR-1 to SR-7 as iOS §7.7 and §16.2:
- Typed queries become **chips** (place, date or date range, person, album, tag, camera, favourites, media type, file
  name), and each chip can be changed with a tap. The parser lives in `core/domain` and is unit-tested with the iOS examples.
- Search runs locally over Room FTS. With the opt-in on-device index (gplay), it also covers labels and text in photos (§7.20).
- **Command palette** (Ctrl+K, and a search-field action on phones): jump to any album, place, person, year or command.
- **Smart albums** (SR-5): rules over people, places, dates, cameras, ratings, media type and tags, with the same rule model and file
  as iOS (`/.nextcloud-photos/smart-albums.json`, merged record by record), so they appear on both platforms (§11).

### 7.8 Places and map — M4

MP-1, MP-2 as iOS §7.8 and §15.6: a MapLibre Compose map with OpenFreeMap tiles (light and dark style), clustered photo
markers with counts, a time-range slider, and a places list (cities and countries from the Photos places API or reverse
geocoding on the server). "Then and now" and the travel globe follow in M6. Clustering of 50 000 points stays under
200 ms per camera move (supercluster-style index in `core/domain`).

### 7.9 People — M4

PE-1 to PE-5 as iOS §7.9 and §22.3:
- With Recognize on the server: people and faces from the Recognize API, plus rename, merge, hide and remove a photo from a person.
- Without Recognize (gplay only): **on-device faces** with ML Kit face detection plus an on-device embedding for grouping,
  computed on cached previews while charging and idle. Users name the groups. Names stay on the device (not shared with iOS, §11).
- Birthdays from Nextcloud Contacts become memories (requires Contacts; as iOS §22.3).

### 7.10 Tags — M4

TG-1 to TG-3 as iOS §7.10: system tags (Recognize's object tags read-only, user tags editable), tag selection in the viewer and in selection mode, and a list of photos by tag.

### 7.11 Folders and "Shared with you" — M4

FS-1 to FS-3 as iOS §7.11: browse the user's folders showing only photos and videos in the photo grid, the same for photos shared with the user, "Show in folder" from the viewer, and making a folder a timeline folder.

### 7.12 Memories and On this day — M4

ME-1 to ME-4 as iOS §7.12: On this day ("N years ago"), trips, people, and recent highlights. Memories are computed in
`core/domain` with the same algorithms as iOS (port and test with its fixtures), with the server's memories used when the
extended API exists. A memory slideshow and its menu offer: save as album, share as link, and show on TV (Cast in gplay).

### 7.13 Archive and hidden photos — M4

As iOS §7.13: archive moves the file to `/.archive/<original path>` (the web app's convention). Archived photos disappear
from the timeline, memories, map, search, widgets and shortcuts. The Archive view asks for **BiometricPrompt** (device
credential allowed) every time it is opened, and locks again when the app goes to the background.

### 7.14 Recently deleted — M4

As iOS §7.14: the trash bin (requires Trash bin), filtered to media, shows days remaining, restore, delete permanently and
empty. It requires authentication to open.

### 7.15 Clean up — M5

As iOS §7.15, §19.3 and §21.4, on one Clean up screen:
- **Duplicates:** exact copies (size + capture time + dimensions), with a suggested copy to keep and the reason. Warns if
  deleted copies are in albums.
- **Similar shots and best shot** (gplay): groups photos with a similarity score from on-device embeddings, and picks the best one
  (sharp, well exposed, eyes open via ML Kit face classification), telling the user why.
- **Large videos, screenshots, screen recordings** (iOS heuristics plus Android's `Screenshots` folder and
  `RELATIVE_PATH`), sorted by size with the total that would be freed on the server.
- **Free up space on this device** (§7.18.8) is linked from here.

### 7.16 Editing — M5 (Erase and masks in M6)

As iOS §7.16, §16.3 and §21.6, **non-destructive with edit recipes in exactly the iOS format** (photos-apple
`docs/EDIT-FORMAT.md`). That is: `/.nextcloud-photos/edits/<fileId>.json`, version 2, ETag-safe writes, and the later
`updatedAt` wins. A photo edited on iOS shows edited on Android and the other way round.
- Tools: crop (free and fixed ratios, straighten, rotate, flip), auto enhance, light (exposure, brilliance, highlights,
  shadows, contrast, brightness, black point), colour (saturation, vibrance, warmth, tint), curves (RGB + channels),
  colour mixer (8 hues × hue/saturation/luminance), sharpness, noise reduction, vignette, filters/presets (the iOS preset
  names and values, so a preset looks the same on both), and masks (sky, subject, people; gplay via ML Kit subject and
  selfie segmentation).
- **Rendering:** GPU via AGSL `RuntimeShader` (Android 13+), with an OpenGL ES or CPU fallback for API 26–32. Rendering
  must match the iOS reference images within a tolerance (golden tests with the photos-apple example recipes, ΔE < 2).
- Copy and paste edits between photos, undo history while editing, "Revert to original", and "Apply edits to the file"
  (writes the rendered result as a new file version and keeps the original as a Nextcloud version).
- **Erase** (M6): tap or brush over a distraction, as iOS §21.5. Inpainting is done on the device with iOS's basic fill
  (push–pull diffusion, no model) on every build; picking an object by a tap uses ML Kit subject segmentation (gplay).
  The removals are stored in the recipe as iOS does (`retouch.strokes`, EDIT-FORMAT §4.9), never as pixels.
- Metadata editing: date and time (with time zone), location (map picker), and batch changes for several photos (as iOS §16.4.2).
- RAW (DNG): shown via the server preview; edit using the embedded or server preview, as iOS §16.3.2 allows.

### 7.17 Manual upload — M2

As iOS §7.17: the system photo picker (`PickVisualMedia`, no permission needed) and SAF documents, uploaded to the upload
folder or an album, with chunked upload for large files (android-library) and progress in a notification. **Share target:**
other apps can share images and videos to "Nextcloud Photos" (choose account, folder and album).

### 7.18 Backup (automatic upload) — M3

The core requirement is the same as iOS §7.18: **never upload a photo twice, and show what is not safe yet.** The layout on
the server is **the same as the Files app's auto upload**, so a user can use either app, or switch, without duplicates.

#### 7.18.1 Setup

A step in the first run, after login and before the notification permission ("Back up the photos of this phone?"). It asks
for media permission: `READ_MEDIA_IMAGES` + `READ_MEDIA_VIDEO` on 13+ (with partial access "Select photos" on 14+
explained), `READ_EXTERNAL_STORAGE` on ≤ 12, and `ACCESS_MEDIA_LOCATION` to keep GPS in the uploads.

#### 7.18.2 What and where (Files-compatible)

- **Device folders:** MediaStore buckets. **Camera (`DCIM/Camera`) is on by default.** Other folders (Screenshots,
  WhatsApp, Downloads, …) can be switched on per folder.
- **Remote path per folder:** the Files app's rules (`SyncFolderHelper.getAutoUploadRemotePath`, `FileStorageUtils.getInstantUploadFilePath`).
  The default remote folder is Files' default `/InstantUpload/<local folder name>` (for example `/InstantUpload/Camera`). A
  local subfolder path is kept. Subfolders by date are optional (year, year/month = default, year/month/day) using the EXIF capture
  date, falling back to the modification time. **Original file names** are kept. Files' `AutoRename` handles characters the server forbids.
  The goal is that the same photo gets the same remote path whichever app uploads it.
- If the Files app already has auto upload configured for a folder, the setup shows it and offers to **use the same
  remote folder**. It suggests turning Files' auto upload off for that folder (Photos cannot change Files' settings).
- Options: photos/videos per folder, Wi-Fi only (default on for videos), only while charging (off), upload existing photos
  or only new ones from now, and keep "edited" versions (Android has no separate resource; an edit in Google Photos is a new file).

#### 7.18.3 Ledger

As iOS §7.18.3, with `backup_ledger(mediaStoreId, generation, relativePath, displayName, size, dateTaken, contentHash
(SHA-256, computed lazily), state, remotePath, remoteFileId, remoteEtag, matchedBy, attempts, lastError)`. The states are
the same as iOS. Incremental passes use `MediaStore.getGeneration()` and `MediaStore.Images.Media.GENERATION_MODIFIED`
(API 30+), or `DATE_MODIFIED` with a `ContentObserver` on older versions, so a pass over 150 000 items doesn't reread everything.

#### 7.18.4 Duplicate protection

Before uploading, each item is matched in this order (as iOS §7.18.4, layers 1–5):
1. The own ledger.
2. **The Files app's upload records**: when SSO is used, the same account's remote auto-upload folder is checked. Files'
   database is not readable, so the server is the source of truth.
3. The same remote path exists with the same size (Files-compatible path, §7.18.2).
4. A server checksum match (`oc:checksums` SHA-256 or MD5 where available, otherwise size + capture time + name).
5. A `PUT` with `If-None-Match: *` as the last guard, so a file that appeared meanwhile is never overwritten.
Matched items are recorded with `matchedBy`. A **re-scan never re-uploads**. The acceptance test: a library half uploaded
by the Files app, then Photos backup turned on, gives **zero new uploads** for those photos.

#### 7.18.5 Running

- WorkManager unique work per account. Constraints: network type, battery not low, and optional charging.
- Large files use chunked upload (android-library, chunks stored and resumed after app restarts and a lost connection).
- When more than 20 items or 100 MB are queued, the work runs as a foreground service with a progress notification
  (cancel and pause actions). On Android 16+ it also shows a **Live Update** (progress-centric notification), the counterpart
  of the iOS Live Activity.
- **Quick Settings tile**: backup on/off and "Back up now" (the counterpart of iOS Control Center).
- Pauses on metered networks, battery saver and data saver as configured, and resumes on its own.
- Backup is per account. One account backs up while another is shown.

#### 7.18.6 Backup screen

As iOS §7.18.7: state ("Up to date", "Backing up 12 of 340", "Waiting for Wi-Fi", "Paused: battery saver"), last backup
time, counts, "Not backed up yet" (opens a grid of those photos), "Back up now", failed items with the reason and Retry,
options, and the folder list with the remote path of each.

#### 7.18.7 "Not backed up yet" in the library

When backup is on, device photos that the ledger does not know as uploaded or matched are shown in the timeline with a
badge (they are merged into the timeline from MediaStore). The account menu shows the count.

#### 7.18.8 Free up space on this device — M3

As iOS §7.18.8 and §22.1: it offers only items whose upload is confirmed. Recent photos (last 30 days, adjustable),
favourites and anything not fully backed up are kept. The user reviews every photo, and **checksums are compared with the server
right before removal**. Removal uses `MediaStore.createTrashRequest` (API 30+, the system trash, restorable for 30 days)
or `createDeleteRequest`, both with the system confirmation. Nothing is ever deleted on the server.

#### 7.18.9 Imports — M6

As iOS §15.7: Google Takeout (zip with JSON sidecars), Apple iCloud Photos export, Facebook and Instagram downloads. Dates,
albums and favourites are kept, and photos already on the Nextcloud are skipped. Files are opened with SAF.

**Import from camera or card** (as iOS §15.2, which has it on the Mac and iPad): Upload › "Import from camera or card"
opens the system's folder picker, which shows SD cards and USB drives and cameras over USB (Android's MTP/PTP documents
provider), so no USB host code of its own is needed. The shots newest first (RAW + JPEG of a shot as one), "New items
only" (a per-account ledger, then the backup's server search by time: same size and time, same name, or whole hours
apart), a destination pattern (`/Photos/{yyyy}/{yyyy-MM-dd}` by default, iOS's parts and suggestions), and the files go
through the manual upload queue (read in place, capture time as `X-OC-MTime`).

### 7.19 Offline — M2

As iOS §7.19: the whole index can be browsed offline and writes are queued. "Make available offline" works for an album,
person, place, smart album or selection, with originals or large previews (setting) and a badge. Settings › Storage
shows the cache size and limit, the offline items with their size, "Remove all offline files" and "Clear cache".

### 7.20 On-device intelligence (gplay only) — M4/M5

`core/ml` defines interfaces, implemented with ML Kit in `gplay` and as a no-op in `generic`. Nothing is downloaded at
runtime except ML Kit's own Play Services models. Each feature is opt-in in Settings › Search and intelligence, runs only
on cached previews, while charging and idle, and can be cleared.
- **Faces → People** when the server has no Recognize (§7.9).
- **Labels and text (OCR) for search**: image labelling and text recognition into `ml_label` and FTS (§7.7).
- **Best shot and similar photos** (§7.15).
- **Erase and segmentation masks** in the editor (§7.16).
Server-side features are used in both flavors when present: Recognize, AI captions (`nc:metadata-photos-caption`), and
TaskProcessing OCR (as iOS §7.20).

### 7.21 Notifications — M4

As iOS §7.21. Push through the Nextcloud push proxy: **FCM in gplay** and **UnifiedPush in generic** (with the
notifications app's UnifiedPush support where available). The RSA key pair lives in the Android Keystore. Only
Photos-relevant notifications are shown (`app == "photos"`, shared album activity, comments). Others are dropped.
Notification channels: On this day, Shared albums, Comments, Backup (progress and problems). The `POST_NOTIFICATIONS`
permission (13+) is asked for after the backup step, not at first launch.

### 7.22 Widgets and system surfaces — M4

As iOS §7.22 and §15.4, built with **Jetpack Glance**:
- Photo frame (changes during the day; resizable), On this day, Favourites / an album or person (configurable), and
  Backup status.
- Widgets read only from the account's Room DB and preview cache. They show **no photo while app lock is on** and never
  show archived photos. Tapping opens the deep link.
- **Wallpaper:** "Set as wallpaper" and an optional live/rotating wallpaper from an album (WallpaperManager, daily, M6).
- Quick Settings tile (§7.18.5).

### 7.23 Shortcuts, assistant, launcher — M5

The counterpart of iOS §7.23 (App Intents, Spotlight):
- **Static and dynamic shortcuts** (long press on the launcher icon): Search, On this day, Back up now, and the most
  recently opened albums.
- **App Actions / `shortcuts.xml` capabilities** for Google Assistant (gplay): open album, search photos, back up now.
- **AppSearch** indexing (Android 12+) of albums, named people and places for on-device system search. Never archived
  content, and nothing while app lock is on.

### 7.24 Share target, drag and drop, export — M2

As iOS §7.24: share target (§7.17), drag and drop (§6.6), and export (§7.3). "Open with" from other apps (`ACTION_VIEW` for
image/video) opens the viewer for a local file.

### 7.25 Settings — M1 (grows per milestone)

As iOS §7.25:
- **Library (synced with the web app):** timeline folders, upload folder, square tiles, grid size, album sort orders.
- **App:** stack similar photos, show RAW files, play Live and motion photos in the grid, load originals automatically,
  theme (system, light, dark; server colour or dynamic colour), app lock with timeout, Backup (§7.18), Notifications,
  Search and intelligence (§7.20), Storage (§7.19), Accounts, Advanced (logging, re-index library, server features list,
  diagnostics) and About (version, licences, source code).
- **App lock:** BiometricPrompt or device credential, with a timeout (immediately, 1, 5, 15 min). `FLAG_SECURE` hides the app in
  recents while locked, as an option.

---

## 8. Delight and power features (parity with iOS M6–M13) — M6

Each item is as the named iOS section, with Android technology:

| Feature | iOS | Android notes |
|---|---|---|
| Memory films and Year in Review, styles (Cinematic, Upbeat, B&W, Super 8, Calm), export as video | §15.1, §16.6 | Rendered with Media3 Transformer (effects, Ken Burns, cross-fades, title cards), music from bundled royalty-free tracks |
| Through the years films; sharing a film | §16.6 | SharePlay → Cast (gplay) / share the video |
| Then and now, travel globe | §15.6 | MapLibre globe projection |
| Smart offline, stickers, collages and cards, photo of the day | §15.8 | Stickers from subject segmentation (gplay) |
| Moments, scrub to peek, range select, story cards | §16.1 | |
| Batch time/place/rename, GPX geotagging, folder rules | §16.4 | Folder rules stored in an Android-only file `/.nextcloud-photos/android/folder-rules.json` (not shared, §11) |
| Insights (cameras, lenses, settings statistics), ratings and flags, compare 2/4 photos | §16.5, §15.2 | Compare and ratings on tablets and ChromeOS |
| Postcards, family library, weekly prompts | §16.7 | |
| Lock screen album | §16.7.4 | Wallpaper rotation (§7.22) |
| Colour from the photo, living album covers, **Guest mode** | §16.8 | Guest mode uses screen pinning (`startLockTask`) on one album |
| Imports | §15.7 | §7.18.9 |
| Handoff | §22.2 | Not available on Android. Replaced by deep links and "Continue on TV" (Cast) |

---

## 9. Android TV — M7

As iOS §15.3 (Apple TV), in the `:tv` module with Compose for TV:
- Rows of memories, favourites and albums. Slideshows that drift and dissolve, and a family slideshow that keeps going (a
  `DreamService` screensaver showing an album).
- **Sign-in from the phone:** the TV shows a code and QR. The phone app (signed in) confirms "Sign in Living room TV?", and
  the TV gets an app password of its own (Login Flow v2 with the phone approving). Scanning the QR with any device also works.
- Home screen channel (`androidx.tvprovider` watch-next / preview channel) with the newest memories (the Top Shelf
  counterpart).
- Read-only: no editing, no backup.

## 10. Wear OS — M7

As iOS §15.3 (Apple Watch), in the `:wear` module:
- Photo of the day and "On this day" in a Tile and a complication.
- The phone sends a small set of previews and metadata through the Wearable Data Layer API (gplay). In `generic`, the watch
  app is not offered, because the Data Layer needs Play Services.

---

## 11. Data shared with iOS

Shared (exactly the photos-apple formats, merged as iOS specifies):
- Edit recipes `/.nextcloud-photos/edits/<fileId>.json` and edit presets `/.nextcloud-photos/edit-presets.json`
- Server albums (Photos API), smart albums `/.nextcloud-photos/smart-albums.json`, album covers `/.nextcloud-photos/album-covers.json`
- Archive path `/.archive/…` (the web app's convention)

Not shared (per platform): app settings, named on-device people, folder rules, search index, ML results, backup ledger.
Unknown fields in shared JSON files are **kept** when writing (round-trip safe), so newer iOS versions don't lose data.

---

## 12. Security and privacy

- No analytics, crash reporting SDKs or trackers in any flavor. Crash reports are only the user's own diagnostics export.
- App passwords stay in the Keystore (§4.3), and nothing goes into Android backup (`dataExtractionRules` excludes all DBs,
  caches and keys; the only thing allowed is the settings file without account data).
- Network: TLS only by default, `http://` after confirmation; android-library's certificate handling.
- App lock and authentication for Archive and Recently deleted. Widgets, shortcuts and AppSearch hide content while locked.
- Media permissions: ask only when backup or "on this device" features need them, and support partial access.
- Play Store data safety form: no data collected or shared.

## 13. Performance budgets

On a mid-range phone (Pixel 7a class) with a 100 000-item library:

| Metric | Budget |
|---|---|
| Cold start → cached timeline visible | < 1.0 s (Baseline Profile and startup profile required) |
| Timeline scroll | no janky frames at 120 Hz in normal scrolling (JankStats / Macrobenchmark `FrameTimingMetric` P95 < 8 ms); BlurHash then preview during fast scrubbing |
| Tap → viewer shows 1024 preview (cached) | < 150 ms; uncached on Wi-Fi < 600 ms |
| Initial index of 100 000 items on Wi-Fi | first screen < 3 s, complete < 10 min, app usable throughout |
| Incremental sync, no changes | 1 request per source root, < 500 ms |
| Memory while scrolling | < 300 MB PSS |
| Local search/filter over 100 000 items | < 100 ms |
| Map with 50 000 geotagged photos | clustering < 200 ms per camera move |
| Backup pass with no changes over 150 000 device items | < 2 s, no full MediaStore reread |

Macrobenchmark module `:benchmark` measures startup, scroll, viewer open and search. Unit benchmarks cover DAO queries and
domain algorithms with a synthetic 100 000-item index.

## 14. Testing

- **Unit tests** for `core/domain` (ported iOS test cases and fixtures), the sync engine and outbox against `FakeDavServer`,
  the backup engine against `FakeMediaStore` and a fake server (including the Files coexistence acceptance test), recipe
  parsing and merge, and smart album rules.
- **Room tests** with in-memory DBs, plus migration tests (`MigrationTestHelper`, exported schemas).
- **Screenshot tests** with Roborazzi on Robolectric: every screen, light and dark, compact and expanded, font scale 1.0
  and 2.0. Reference images are in the repo and compared in CI.
- **Compose UI tests** for the main flows (login, browse, view, select, album, share, backup setup) with fakes.
- **Editor golden tests:** render the photos-apple example recipes and compare them with iOS reference images.
- **Integration tests** against a throw-away Nextcloud (Docker, the server and Photos versions from §2; script
  `scripts/test-server.sh`, as in photos-apple), run nightly: login, sync, albums, upload, backup with Files coexistence,
  trash and tags.
- **Manual device test plan** `docs/test-plan.md` per milestone (permissions, background limits by vendor, foldables, TV, Wear).
- CI (shared workflows from android-config, plus a repo workflow): build all flavors, unit and screenshot tests, lint,
  detekt, Spotless, REUSE, dependency verification and QA APK per PR.

## 15. Work in the shared libraries

These land as PRs in their repositories **before** the app feature that needs them. The app then uses a release or a
commit via JitPack, and `includeBuild` during development.

### 15.1 android-library (network)

- [ ] **Login Flow v2** operations (start, poll, result) extracted so that Files, Talk and others can use them
- [ ] Photos timeline SEARCH with paging, plus the Photos WebDAV props (`nc:metadata-photos-*`, size, GPS, BlurHash,
      live photo link, `oc:checksums`) in `WebdavEntry`
- [ ] Photos API: places, faces/people (Recognize), memories / On this day, `apps/photos/api/v1/config` (read and write)
- [ ] Collaborative albums: collaborators, album child mounts, public album access
- [ ] Extended API operations when the server has them (photos-apple `photos-extended-api.md`)
- [ ] Trash bin filtering by media type, and system tags assignment in bulk
- [ ] UnifiedPush registration with the notifications app

### 15.2 android-common (UI)

Usable as they are: `ServerTheme`, `MaterialSchemes`, `ContentUnavailableView`. The Compose share screen needs the
Sharing app's API (Nextcloud 36+, §7.6).
- [ ] **Share screen in Compose apps**: `ShareScreen` as a composable, the HTTP client on the app's own OkHttp client
      (certificate trust, SSO through the Files app), links off for managed devices (android-common#1146)
- [ ] **Coil 3 support**: Nextcloud fetcher for previews and avatars via android-library (per-account credentials,
      SSO and own login), a preview URL builder (size, crop, mimeFallback), cache keys per account + ETag, and a BlurHash placeholder
- [ ] Avatar loading on top of the Coil support
- [ ] Account chooser / switcher component (SSO and own accounts)
- [ ] **Login UI for Login Flow v2**: server address field, QR code scan, Custom Tabs hand-off, polling state
- [ ] `ContentUnavailableView` with an action button (empty, loading and error states)
- [ ] **Map component**: Talk's MapLibre Compose setup (OpenFreeMap, light/dark style JSON) moved here, plus marker clustering

---

## 16. Milestones

Each milestone is a set of PRs, one per feature (§2 Delivery). STATUS.md tracks each ID.

| Milestone | Content |
|---|---|
| **M0 Foundation** | Placeholder switched to the final application id, license and flavors; multi-module setup with build-logic, Hilt, Room, detekt/Spotless/lint, Roborazzi, dependency verification; accounts (SSO + Login Flow v2), Keystore, feature detection, account removal and remote wipe, settings skeleton, diagnostics. Library work: §15.1 Login Flow v2, §15.2 login UI, account chooser |
| **M1 Browse and view** | Sync engine and outbox, timeline grid with zoom levels and date scrubber, stacks, viewer (zoom, video, Live/motion photos), selection actions with undo, info pane, adaptive navigation, keyboard and mouse. Library work: §15.1 timeline SEARCH and props, §15.2 Coil 3 support |
| **M2 Albums, sharing, upload, offline** | Albums incl. collaborative and public, sharing (android-common share screen), manual upload and share target, drag and drop, offline albums and storage settings |
| **M3 Backup** | §7.18 complete incl. Files coexistence, "not backed up yet", Quick Settings tile, foreground progress, free up space on this device |
| **M4 Discover** | Memories, On this day, places and map, people (Recognize and on-device), tags, folders, shared with you, archive, recently deleted, app lock, push (FCM/UnifiedPush), widgets. Library work: §15.1 Photos API, §15.2 map component |
| **M5 Advanced** | Search with chips, command palette, smart albums, on-device labels and OCR, editor (recipes, all tools except Erase), metadata editing, clean up incl. best shot, shortcuts and AppSearch |
| **M6 Delight** | §8: films, Year in Review, Erase, imports, then and now, travel globe, insights, postcards, family library, guest mode, wallpapers |
| **M7 TV and Wear** | §9, §10 |
| **M8 Release** | Performance budgets met on devices, accessibility audit, translations, store listings (Play, F-Droid metadata in `fastlane/`), privacy policy, release workflow |

Version 1.0 = M0–M8 complete (§1.4).
