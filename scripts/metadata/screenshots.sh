#!/bin/sh
# SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
# SPDX-License-Identifier: AGPL-3.0-or-later
#
# Copies Roborazzi reference images (the screenshot tests' goldens, src/test/screenshots) into the store screenshots of
# fastlane/metadata/android/en-US/images (F-Droid and Google Play). Re-run after recording the goldens anew.
# The goldens show coloured placeholders instead of photos; replace them with screenshots of a real library before a
# store release if wanted (same file names).
#
#   scripts/metadata/screenshots.sh
set -eu

cd "$(dirname "$0")/../.."
images=fastlane/metadata/android/en-US/images

copy() { # <target directory> <number> <golden>
  mkdir -p "$images/$1"
  cp "$3" "$images/$1/$2.png"
}

rm -rf "$images/phoneScreenshots" "$images/tvScreenshots" "$images/wearScreenshots"

shots=feature/library/src/test/screenshots/com.nextcloud.photos.feature.library
copy phoneScreenshots 1 "$shots.LibraryScreenshotTest.grid.png"
copy phoneScreenshots 2 "$shots.LibraryZoomScreenshotTest.months.png"
copy phoneScreenshots 3 feature/discover/src/test/screenshots/com.nextcloud.photos.feature.discover.memories.MemoriesScreenshotTest.memoriesScreen.png
copy phoneScreenshots 4 feature/albums/src/test/screenshots/com.nextcloud.photos.feature.albums.AlbumsScreenshotTest.albums.png
copy phoneScreenshots 5 feature/viewer/src/test/screenshots/com.nextcloud.photos.feature.viewer.InfoScreenshotTest.withCameraDetails.png
copy phoneScreenshots 6 feature/backup/src/test/screenshots/com.nextcloud.photos.feature.backup.BackupOverviewScreenshotTest.upToDate.png
copy tvScreenshots 1 tv/src/test/screenshots/com.nextcloud.photos.tv.TvScreenshotTest.homeShelves.png
copy wearScreenshots 1 wear/src/test/screenshots/com.nextcloud.photos.wear.WatchAppScreenshotTest.onThisDay.png

echo "Updated $images"
