/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.data.library.SyncStatus
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.timeline.Grouping
import com.nextcloud.photos.core.domain.timeline.TimelineSections
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.testing.checkAccessibility
import com.nextcloud.photos.feature.library.grid.TileImageLoader
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneOffset
import java.time.ZonedDateTime

/** "Add photos" inside an album (AL-4): the library's grid, always selecting, with the count and Add at the bottom. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class AlbumPickerScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val entries = (0 until 18).map { i ->
        TimelineEntry(
            fileId = 300L - i,
            captureTime = ZonedDateTime.of(2025, 6, 20 - i / 6, 12, 0, 0, 0, ZoneOffset.UTC).toEpochSecond(),
            kind = if (i == 3) MediaKind.VIDEO else MediaKind.IMAGE,
            mimeType = "image/jpeg",
            etag = "e$i",
            width = 4000,
            height = 3000,
            favorite = i == 1,
            isLivePhoto = false,
            blurHash = null,
            durationMs = if (i == 3) 12_000L else null,
        )
    }
    private val items = TimelineSections.flatten(TimelineSections.group(entries, Grouping.DAY, ZoneOffset.UTC))
    private val picking = LibraryUiState(
        items = items,
        loaded = true,
        sync = SyncStatus(lastSuccess = 1),
        album = Album(1, "Lisbon 2025", location = "Lisbon", itemCount = 12),
        picking = true,
    )

    private fun capture(state: LibraryUiState, darkTheme: Boolean = false) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                AlbumPickerScreen(
                    state = state,
                    images = TileImageLoader.None,
                    onColumns = {},
                    onZoom = {},
                    actions = PickerActions(),
                )
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun picker() = capture(picking)

    @Test
    @Config(qualifiers = "+night")
    fun pickerDark() = capture(picking, darkTheme = true)

    @Test
    fun pickerWithSelection() = capture(picking.copy(selection = setOf(300L, 299L, 296L)))

    @Test
    @Config(qualifiers = "+night")
    fun pickerWithSelectionDark() = capture(picking.copy(selection = setOf(300L, 299L, 296L)), darkTheme = true)

    /** Files shared with the user are left out, and a line says why. */
    @Test
    fun pickerWithSharedLeftOut() = capture(picking.copy(sharedLeftOut = 4))

    @Test
    fun pickerNothingToAdd() = capture(picking.copy(items = emptyList()))
}
