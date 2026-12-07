<!--
  - SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
  - SPDX-License-Identifier: AGPL-3.0-or-later
-->
# Files coexistence test (SPEC §7.18.4)

The acceptance test of duplicate protection: **a library half uploaded by the Files app, then Photos backup turned on,
gives zero new uploads for those photos.** Neither app ever creates an "IMG_1 (2).jpg" copy of a photo the other one
uploaded.

## What runs automatically

`FilesCoexistenceServerIntegrationTest` (core/backup) runs it against Docker Nextcloud 33:

```sh
scripts/test-server.sh
./gradlew :core:backup:testDebugUnitTest -Pphotos.testServer=http://127.0.0.1:8089
```

It plays the Files app by what its auto upload leaves on the server (original file names below
`/InstantUpload/<device folder>`, optionally in year/month folders, `X-OC-MTime` = the file's modification time, no
checksum, " (2)" when another file had the name, and a file the user moved elsewhere afterwards), puts the same photos
into an in-memory MediaStore, turns Photos backup on and runs the ledger pass and duplicate protection:

- every photo the "Files app" uploaded is `MATCHED` (`FILES_APP`, or `SERVER_TIME_SIZE` for the moved one), only the
  others are `QUEUED`;
- a forced re-scan changes nothing;
- the destination check (layer 5) gives the free name, or the Files app's " (2)" name when another file has it;
- a server checksum (`OC-Checksum` of another client) confirms a match (`SERVER_HASH`) or refuses one with other bytes.

`BackupReconcilerTest` covers the same layers without a server, with more cases (layer 1, shifted EXIF times, batches,
an unreachable server, MDM).

## What needs the real Files app on a device

Two things cannot be simulated on the server: the Files app's own auto upload (its paths, times and conflict handling
as it really runs), and the Files app's reaction to files Photos uploaded. Backup is not on for users yet
(`BackupEngine.AVAILABLE = false`); a QA build (debuggable) runs it with Settings › Backup › "Run backup (testing)".
`BackupRunServerIntegrationTest` checks that Photos' uploads carry the times Files' conflict check compares.

Setup: a phone with the Files app (current release) and a Photos QA build with "Run backup (testing)" on, one account
on a test server, 20 new photos in `DCIM/Camera`.

1. **Files first, then Photos.** In Files, turn auto upload on for Camera (default settings: `/InstantUpload/Camera`, no
   subfolders, "Ask" on conflicts). Take 10 photos and wait until Files uploaded them. Turn Files' auto upload off.
   Take 10 more photos. Turn Photos backup on with "Use the same folder" for Camera.
   Expected: the ledger has 10 `MATCHED` (`FILES_APP`) and 10 `QUEUED` (the backup screen shows it once it is in); after the upload
   `/InstantUpload/Camera` has exactly 20 photos, no "(2)" names, and the server's file ids of the first 10 are unchanged.
2. **Same with "Use subfolders" (year/month) in Files.** Photos finds them in the date folders.
3. **Photos first, then Files.** With Photos backup on, take 5 photos and let Photos upload them. Turn Files' auto
   upload on for Camera, same folder, with "Upload existing files". Expected: Files reports nothing to upload and
   makes no "(2)" copies. Files' "Ask" policy compares size, modification time and creation time
   (`RemoteFile.isSame`), so the Photos uploader sends `X-OC-MTime` and `X-OC-CTime` as the Files app does;
   with Files' "Rename" policy it would upload a copy, which is why the setup recommends turning Files' auto upload off.
4. **Both on at the same time.** Both apps on for Camera, same folder. Take 10 photos. Expected: 10 files on the server;
   whichever app comes second finds the file (Photos: layer 5 or `If-None-Match` → `DESTINATION`).
5. **A different folder.** Files to `/InstantUpload/Camera`, Photos to `/Photos/Camera`. Expected: Photos uploads only
   what Files did not (layer 2), nothing twice.
6. **Moved on the server.** After step 1, move five photos in the web interface to another folder, clear the Photos
   app's data and set backup up again. Expected: they are found by time and size (layer 4), not uploaded again.

Record for each step: the Photos ledger counts (Settings › Backup), the server listing (`PROPFIND`), and any file with
" (2)" in its name.
