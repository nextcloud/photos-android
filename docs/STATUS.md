<!--
  - SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
  - SPDX-License-Identifier: AGPL-3.0-or-later
-->
# Implementation status

State of the app against [SPEC.md](SPEC.md). Update this file in the same PR as the feature: change the marker, link the PR
and note anything that differs from the spec.

Legend: ✅ implemented and verified against a real server · 🟡 implemented, not verified end to end · ⬜ not implemented yet.

## M0 Foundation

- ✅ Placeholder app (Compose, `generic`/`gplay`/`qa`) on `main`; shared workflows from android-config (#2)
- ✅ Application id `com.nextcloud.android.photos`, AGPL-3.0-or-later, `dev` flavor (#3)
- ✅ Multi-module structure with `build-logic` convention plugins, version catalog, `includeBuild` switch for local android-library/android-common (§4.1)
- ✅ Hilt, Room (`AccountsDatabase`, exported schema), DataStore, kotlinx.serialization
- ✅ detekt, Spotless (ktlint), Android lint with Compose rules; real `scripts/analysis/analysis-wrapper.sh`
- ✅ Roborazzi screenshot tests, Compose UI test setup, `core/testing` module; the analysis job runs them via `scripts/analysis/analysis-wrapper.sh`
- ✅ Theme: Material 3 Expressive (material3 1.5.0), server colour via android-common `MaterialSchemes`, dynamic colour option (`core/designsystem`)
- ✅ Gradle dependency verification (`gradle/verification-metadata.xml`)
- 🟡 android-library: Login Flow v2 operations (§15.1) — [android-library#2227](https://github.com/nextcloud/android-library/pull/2227), used via JitPack commit
- 🟡 android-common: Login Flow v2 UI, account chooser (§15.2) — [android-common#1143](https://github.com/nextcloud/android-common/pull/1143), used via JitPack commit
- 🟡 Sign-in: Login Flow v2, QR code (CameraX + zxing) / `nc://login` with confirmation, `http://` confirmation, Nextcloud 33+ check (§5.1) — verified against Docker Nextcloud 33 (`scripts/test-server.sh`, `ServerIntegrationTest`); browser hand-off not yet tested on a device
- 🟡 Sign-in: SSO with a Files app account (Android-SingleSignOn): `SsoInterceptor` sends android-library's OkHttp requests through the Files app, so all code paths are the same for both account kinds; offered only when Files is installed, refused with "Update the Files app" when it cannot forward SEARCH ([android#18196](https://github.com/nextcloud/android/pull/18196)). Unit-tested; not yet tried with a real Files app
- ✅ Untrusted certificates: "Trust this certificate?" with subject, issuer, validity and SHA-256 fingerprint; stored in android-library's known-servers store (as the Files app) and the request retried; for sign-in, Login Flow v2 and feature detection. Verified against a self-signed HTTPS proxy (`scripts/test-server.sh`, `CertificateTrustIntegrationTest`)
- ✅ Keystore-encrypted app passwords (AES-GCM), several accounts, account switcher (android-common chooser), backup exclusion (§4.3, §12)
- ✅ Feature detection (§5.2): capabilities, Photos config (config API → initial-state scrape → defaults), probes (Photos DAV, places, Recognize, system tags, timeline days, unified search, task types); at login, at app start (hourly), server theme colour applied; verified against Docker Nextcloud 33. Probes use a small `DavMethod` on android-library's client until the Photos operations land in android-library (§15.1)
- ✅ Account removal and remote wipe (§4.3): 401 → wipe check → purge (`AccountCleanup` hooks incl. per-account folders, Keystore key, DB row) and wipe confirmation, otherwise "Log in again / Remove" banner. The wipe itself is unit-tested only (the test server cannot request a wipe without the web UI)
- 🟡 MDM managed configuration (§5.1): `serverUrl` (login pre-filled and started, other servers refused), `disableScreenshots` (FLAG_SECURE), live updates; `disableBackup` and `disableExternalSharing` are read and will be applied by backup (M3) and sharing (M2). Not yet tried with a real MDM (Test DPC)
- ✅ Settings skeleton (accounts, theme, colours, server information, diagnostics, about), open source licences (AboutLibraries), app log ring buffer without personal data and "Export diagnostics" zip via the share sheet; only the settings file goes into Android backup (§4.5, §7.25, §12)

## M1 Browse and view

- 🟡 android-library: timeline SEARCH with keyset paging and Photos props, folder ETag ([#2228](https://github.com/nextcloud/android-library/pull/2228)); favourite, delete, move, restore on `NextcloudClient` ([#2229](https://github.com/nextcloud/android-library/pull/2229)) (§15.1)
- 🟡 android-common: Coil 3 support, avatars, BlurHash ([#1144](https://github.com/nextcloud/android-common/pull/1144)) (§15.2)
- ✅ LibraryDatabase per account, FTS, sync engine (initial resumable, favourites check, delta, reconciliation with mass-delete guard), periodic sync worker, outbox with backoff (§5.3, §4.2); verified against Docker Nextcloud 33
- ✅ TL-1 views and filters · ✅ TL-2 order (days by the date where the photo was taken when the camera wrote its offset, else the device's zone; by instant within a day; offsets read from the server's EXIF after each sync in batches by file id and kept per file version; Nextcloud 33's wall-clock-as-UTC times corrected; videos and HEIC without EXIF use the device's zone) · ✅ TL-5 pull to refresh and sync status · ✅ TL-6 stacks (same shot: RAW+JPEG, edits, copies; camera bursts; setting "Stack similar photos") · ✅ TL-7 timeline folders (Settings › Library, written to the Photos config like the web app, re-index; changes made on the server are read before each sync, at most hourly unless pulled to refresh, and items of removed folders are dropped; the config call moves to android-library with §15.1)
- 🟡 Grid: RecyclerView in Compose, pinch 3–9 columns with day/month headers (also with the fingers close together), date scrubber, drag-to-select, badges (video with duration, Live/motion photo, favourite), previews with BlurHash, scroll position kept when returning from the viewer (§6.4). Video durations: Nextcloud 33 has none (and companion `nc:metadata-photos-duration`, iOS SERVER-COMPANION §S8, is on no server), so the duration is read from the MP4/QuickTime movie header (`moov`/`mvhd`, `VideoDuration` in core/domain) with HTTP range requests (`HttpByteSource` in core/network, 64 KiB blocks; one or two requests per video, also with the header at the end) for the video tiles on screen, batched, at most three at a time, stored per ETag in the new `media_probe` table (Room 1 → 2 auto-migration) and shown as a capsule "0:42" (glyph alone below 64 dp tiles); TalkBack says "Video, 42 seconds, …"; formats without a readable header (WebM, MKV) get the duration from the player once played (as iOS §5.5.3). Unit tests with fixture files, a Robolectric test of the store, server test against Docker Nextcloud 33 (ranges answered with 206), emulator test; open: the server prop once a server has it (with android-library), the range reader moves to android-library (§15)
- 🟡 Zoom levels Years › Months › Days › All Photos (§6.4, as iOS §15.5): `LibrarySummary` and `KeyPhoto` in core/domain (favourite first; no preview, videos, PNGs, panorama shapes and missing BlurHash lose; no aesthetics score yet), one `LibraryZoomLadder` (years, months, days, then 9…3 columns); pinch on the cards follows the fingers (rubber band at the ends) and keeps the card under them, pinch out of 9 columns goes to the day of the photo under the fingers, pinch in on days returns to the previous column count (the default when it was 9); taps (year → months, month → days, day photo → grid at the photo, day date → grid at the day); floating segmented picker hidden while selecting (segments as wide as their words; at 360 dp, long words or large fonts it wraps labels at a space, and scrolls sideways when even single words do not fit; screenshots in de, fr, ru, pt-BR and at font scale 1.3/2.0); light haptic tick. **Morph** between the levels (as iOS §17.5, `LibraryZoomMorph` in core/domain): the photos on screen on both levels travel from their place on the old level to their place on the new one (matched by file id: year key → month → day mosaic → grid tile and back; at most 24, the closest to the fingers; the card the zoom starts from always travels, cross-fading its picture when the new card shows another photo), corners morph (14/10/0 dp), captions and "+N" fade in when their photo lands, grid tiles are painted over until their photo lands; the rest cross-fades in 0.38 s with a 0.94/1.06 scale around the fingers, photos travel in 0.44 s; only photos on screen are looked at (cards report their layout, the grid its attached tiles); a pinch's photos start where the fingers left them; picker and keys without a hero; animations off (animator duration scale 0): plain cross-fade. **Pinch momentum** as iOS `projectedScale`: the pinch's speed over the last 100 ms is carried on for 0.12 s (at most a factor of 1.42), on the cards and in the grid (one more column step, or on to the days); Roborazzi frames of the morph at 0/50/100 % on the test clock. The collections Favourites, Photos and Videos have the same levels; one level is remembered on the device for all of them (settings DataStore), as iOS `libraryZoomLevel`. Back steps out of the cards (Days → Months → Years, with the morph); from Years and All Photos it leaves the screen (in a collection: back to the list). Ctrl +/− and Ctrl with the scroll wheel move along the same ladder (§6.6; the top of the screen is kept, not the photo under the pointer). Open: a level that follows the fingers with the next level already showing underneath (⬜ on iOS too), the morph and cards are not yet tried on a device
- ✅ VW-1 pager, zoom, swipe down to close · 🟡 VW-2 progressive previews (1024/4096), video (Media3), Live Photos and Android motion photos: holding the photo or the Live button plays the motion (a tap on the button plays it once); iOS Live Photos play their paired MOV (`nc:metadata-files-live-photo`), motion photos (Motion Photo 1.0 `Container:Directory` and the older `GCamera:MicroVideoOffset`, `MotionPhotos` in core/domain) play the MP4 embedded at the end of the JPEG through a clipping Media3 data source, so only the video's bytes are fetched (range requests). A photo's header is read when it is shown in the viewer (any JPEG) or, for names like `PXL_…MP.jpg`/`MVIMG_…`, when its tile is on screen, then it has the Live badge in the grid. Open: HEIC motion photos (Pixel/Samsung HEIF), Samsung's pre-2021 `MotionPhoto_Data` trailer without XMP, starting at `MotionPhotoPresentationTimestampUs`, "Play Live Photos in the grid" setting, HDR display of originals. Originals: zooming beyond the 4096 preview (more screen pixels than the preview has) draws the visible part of the original over the preview, decoded with `BitmapRegionDecoder` in 512 px tiles at the power-of-two subsampling the zoom needs (EXIF orientation applied; finer tiles over coarser ones, tiles off screen dropped). "Load originals automatically" (Settings › Library: on Wi-Fi / always / never) is **off (never) by default**: the viewer then stays with the 1024/4096 previews and offers "Show original" (as iOS §5.5.2), which downloads it with progress on any network; "On Wi-Fi" loads by itself only on unmetered networks without Data Saver. Originals come from the cache of `Originals` (core/data, the same as share/save). JPEG, PNG and WebP always, HEIC/HEIF from Android 9, AVIF from Android 12; RAW, TIFF, GIF and files the decoder cannot open keep the preview and are not downloaded for zooming. Unit tests for the tile, sample size, orientation and format math and the setting; not yet tried on a device · 🟡 VW-3 favourite, share, save to device, info, delete (add to album, edit and the rest of the menu with their milestones) · ✅ VW-6 stack strip in the viewer
- 🟡 Selection actions: favourite, delete to trash with Undo, share (system share sheet with originals), save to device (MediaStore, Pictures/Nextcloud Photos) (add to album in M2) (§7.3); the selection and the delete notice now reach the screen state (they were dropped since the grid landed)
- 🟡 Info pane: date (in the photo's time zone when the camera wrote one, also on Nextcloud 33), camera, lens, exposure (focal length, aperture, shutter, ISO), flash, name, folder, dimensions, size, type, place, location, caption; EXIF read from the server per photo and cached by ETag (map, people, tags, comments open) (§7.4)
- 🟡 Adaptive navigation: Library / Collections / Search as bottom bar, rail or drawer by window size (NavigationSuiteScaffold), predictive back (Navigation 3) (§6.1). List-detail panes (Material 3 `ListDetailSceneStrategy` for Navigation 3, back closes the detail): the Collections tab has its own back stack (a collection opens under the bar or rail, as in iOS tabs), on expanded windows the list stays left with the open collection highlighted and its grid on the right ("Choose a collection" until one is open); Settings is list › detail the same way (accounts, timeline folders, server, about, licences; "Choose a setting"); compact and medium windows show one pane (Material's default directive). Each tab keeps its state while another shows. Tile ↔ viewer transition (§6.2): the viewer is a full-screen overlay scene over the screen it was opened from, which stays laid out underneath (hidden from TalkBack), so the grid keeps its scroll position by construction; the photo grows from its square crop in the tile to the whole photo while the black fades in, and closes into the tile of the photo shown then (the grid scrolls it on screen if the viewer paged away), with the tile hidden while the photo flies. Back, predictive back (the photo follows the gesture, a cancelled gesture returns), the close button, Escape and swipe down all use it. A custom overlay instead of `SharedTransitionLayout` because the grid tiles are RecyclerView views; videos, photos whose tile is not on screen (another zoom level) and reduced motion (animator duration scale 0) cross-fade. Unit tests for the geometry and the open/close sequence, Robolectric tests for pane layout at compact/medium/expanded, the overlay scene and back, the grid's tile lookup; screenshots of list-detail (light/dark, placeholder) and frozen transition frames (in the tile, halfway, open); emulator test: closing by back and by swipe down keeps the grid position. Viewer info pane (§6.1, §7.4): on expanded windows (≥ 840 dp) the info pane is a 360 dp side panel beside the photo (the pager narrows, with its own close button; I toggles it), a bottom sheet otherwise; screenshots light/dark at 1280 dp. Open: list-detail for Albums, People and Places with their milestones, the grid is still drawn under the opaque viewer, the transition not yet tried on a device
- 🟡 Search tab on the local index (name, folder, place, country, caption); chips, smart albums and command palette in M5 (§7.7)
- 🟡 Collections tab: Favourites, Photos, Videos; albums, people, places, shared and utilities with their milestones
- 🟡 Keyboard, mouse and drag and drop (§6.6): `HardwareKeys` (core/ui) hands keys and Ctrl+scroll to the screen on top before the views, without a focused view (as iOS §17.1.5 `hardwareKeys`), and fills the system's shortcut list (Meta+/, `onProvideKeyboardShortcuts`) from the same key tables. Library: arrows move a keyboard cursor (a ring; headers skipped, columns kept, left/right swapped in RTL), Shift+arrows select, Home/End, Enter opens (selects while selecting), Space opens as the quick look, Escape ends the selection, Ctrl+A, Delete/Backspace (asks for stacks), F favourite, Ctrl+Z undoes a delete, Ctrl +/−/= and Ctrl+wheel zoom; F and Delete act on the cursor's photo without a selection. Viewer: left/right, Escape (and Space) close, F, Delete, I info, Ctrl+Z. Mouse: tiles lift under the pointer and show their check, which selects; Ctrl-click and Shift-click selection; right click opens a context menu (open, select, favourite, share, save, delete; on the selection when the photo is in it). Drag out: a mouse drag takes the photo or the selection to other apps as `ClipData` with content URIs of `OriginalsProvider` (core/data), which downloads the original when the receiving app opens it. Robolectric tests for keys, grid mouse handling and the URIs; emulator test for Ctrl+A, Escape, arrows and Enter. Open: drop into the app (upload, with §7.17/§7.24 in M2), drag out of the viewer, E (editor, M5) and Ctrl+K (command palette, M5), Ctrl+wheel anchored on the photo under the pointer; hover, right click and drag not yet tried on a device or ChromeOS
- 🟡 Empty, loading and error states (§6.3): `StateMessage` (icon, title, message, one action) and `StateBanner` in core/designsystem, failure texts in core/ui for every `NetworkFailure` (server unreachable, untrusted certificate with "Try again" to review it, rejected login with "Log in again", maintenance, unsupported server, Files app too old); `NetworkMonitor` on `ConnectivityManager` (fake in core/testing). Library and collections: skeleton grid with the count while the first sync runs, empty states per view (no photos yet / no favourites / no videos; "Sync now", or "Show all items" for a filter), "You're offline" with "Open settings" before the first sync, full-screen error with retry when nothing is cached, otherwise an offline or error banner above the grid and the zoom cards; syncs again when the network returns. Search: no-results state with "Clear", offline banner. Collections tab: offline banner. Viewer: offline banner under the top bar, "Can't play this video" with "Try again". Settings › Timeline folders: folder listing error with "Try again". Emulator test for Search without results. Open: `ContentUnavailableView` with an action in android-common (§15.2; the component lives here until then), missing server features (iOS §6.3) with M4 features, the offline and error states not yet tried on a device
- ⬜ Baseline profile, Macrobenchmark module (§13)

## M2 Albums, sharing, upload, offline

- ⬜ AL-1…AL-8 albums incl. collaborative, public links, album covers (shared file)
- ⬜ SH-1…SH-9 sharing with the android-common share screen, partner sharing, shared album activity
- ⬜ Manual upload: photo picker, SAF, chunked upload, share target (§7.17)
- ⬜ Drag and drop into the app (upload; dragging out is in M1, §6.6), export to device, "Open with" (§7.24)
- ⬜ Offline: make available offline, Settings › Storage (§7.19)

## M3 Backup

- ⬜ Setup step and media permissions incl. partial access (§7.18.1)
- ⬜ Files-compatible remote paths and per-folder settings; detection of existing Files auto upload folders (§7.18.2)
- ⬜ Ledger with MediaStore generations (§7.18.3)
- ⬜ Duplicate protection layers 1–5 and the Files coexistence acceptance test (§7.18.4)
- ⬜ WorkManager runs, chunked resume, foreground progress, Live Update, Quick Settings tile (§7.18.5)
- ⬜ Backup screen (§7.18.6)
- ⬜ "Not backed up yet" in the library (§7.18.7, TL-8A)
- ⬜ Free up space on this device (§7.18.8)

## M4 Discover

- ⬜ android-library: Photos API (places, faces, memories, config) (§15.1)
- ⬜ android-common: map component (§15.2)
- ⬜ ME-1…ME-4 memories, On this day, memory slideshow
- ⬜ MP-1, MP-2 map with clustering and time range, places list
- ⬜ PE-1…PE-5 people from Recognize; on-device faces (gplay); birthdays from Contacts
- ⬜ TG-1…TG-3 tags
- ⬜ FS-1…FS-3 folders, shared with you
- ⬜ Archive (§7.13) · Recently deleted (§7.14) · App lock (§7.25)
- ⬜ Push: FCM (gplay), UnifiedPush (generic), notification channels (§7.21)
- ⬜ Glance widgets (§7.22)

## M5 Advanced

- ⬜ SR-1…SR-7 search with chips, command palette, smart albums (shared file)
- ⬜ On-device labels and OCR (gplay) (§7.20)
- ⬜ Editor: recipes (shared format), tools, presets, masks, AGSL rendering and golden tests, Apply edits to the file (§7.16)
- ⬜ Metadata editing, batch changes
- ⬜ Clean up: duplicates, similar shots and best shot, large videos, screenshots (§7.15)
- ⬜ Shortcuts, App Actions, AppSearch (§7.23)

## M6 Delight

- ⬜ Memory films, Year in Review, film styles, export (§8)
- ⬜ Erase (§7.16) · Imports (§7.18.9) · Then and now, travel globe · Insights, ratings, compare
- ⬜ Postcards, family library, weekly prompts, guest mode, wallpapers, stickers, collages, photo of the day

## M7 TV and Wear

- ⬜ Android TV app, sign-in from the phone, screensaver, home channel (§9)
- ⬜ Wear OS tile and complication (§10)

## M8 Release

- ⬜ Performance budgets on devices (§13)
- ⬜ Accessibility audit, translations (§6.5)
- ⬜ Store listings, F-Droid metadata, privacy policy, release workflow
