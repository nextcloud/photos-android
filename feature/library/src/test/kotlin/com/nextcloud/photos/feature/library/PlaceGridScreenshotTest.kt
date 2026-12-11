/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.data.library.SyncStatus
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.timeline.Grouping
import com.nextcloud.photos.core.domain.timeline.TimelineSections
import com.nextcloud.photos.core.model.MapSelection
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

/** A place's photos (MP-2) as the library's grid: the place's name in the bar, no filters. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class PlaceGridScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val entries = (0 until 9).map { i ->
        TimelineEntry(
            fileId = 400L - i,
            captureTime = ZonedDateTime.of(2024, 5, 3 - i / 4, 12, 0, 0, 0, ZoneOffset.UTC).toEpochSecond(),
            kind = MediaKind.IMAGE,
            mimeType = "image/jpeg",
            etag = "e$i",
            width = 4000,
            height = 3000,
            favorite = i == 2,
            isLivePhoto = false,
            blurHash = null,
        )
    }
    private val loaded = LibraryUiState(
        items = TimelineSections.flatten(TimelineSections.group(entries, Grouping.DAY, ZoneOffset.UTC)),
        loaded = true,
        sync = SyncStatus(lastSuccess = 1),
        mapSelection = MapSelection.OfPlace("Lisbon"),
    )

    private fun capture(state: LibraryUiState, darkTheme: Boolean = false) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                LibraryScreen(
                    state = state,
                    images = TileImageLoader.None,
                    onFilter = {},
                    onColumns = {},
                    onRefresh = {},
                    onOpenPhoto = {},
                    onBack = {},
                    folderSlots = FolderSlots(title = "Lisbon", empty = { Text("No photos here") }),
                )
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun placeGrid() = capture(loaded)

    @Test
    @Config(qualifiers = "+night")
    fun placeGridDark() = capture(loaded, darkTheme = true)

    @Test
    fun placeWithoutPhotosShowsTheEmptyState() {
        capture(loaded.copy(items = emptyList()))
        compose.onNodeWithText("No photos here").assertExists()
    }
}
