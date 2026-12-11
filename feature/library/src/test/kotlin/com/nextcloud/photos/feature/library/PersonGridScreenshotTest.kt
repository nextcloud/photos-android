/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.data.library.SyncStatus
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.timeline.Grouping
import com.nextcloud.photos.core.domain.timeline.TimelineSections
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

/** A person's photos (PE-3): the name and how many photos in the bar, the person's menu, and no photos. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class PersonGridScreenshotTest {
    @get:Rule
    val compose = createComposeRule()
    private val entries = (0 until 10).map { i ->
        TimelineEntry(
            fileId = 300L - i,
            captureTime = ZonedDateTime.of(2025, 6, 20 - i / 4, 12, 0, 0, 0, ZoneOffset.UTC).toEpochSecond(),
            kind = MediaKind.IMAGE,
            mimeType = "image/jpeg",
            etag = "e$i",
            width = 4000,
            height = 3000,
            favorite = false,
            isLivePhoto = false,
            blurHash = null,
        )
    }
    private val items = TimelineSections.flatten(TimelineSections.group(entries, Grouping.DAY, ZoneOffset.UTC))
    private val loaded = LibraryUiState(
        items = items,
        loaded = true,
        sync = SyncStatus(lastSuccess = 1),
        personId = 1,
    )

    private fun capture(state: LibraryUiState, title: String = "Anna", darkTheme: Boolean = false) {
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
                    actions = {
                        IconButton(onClick = {}) { Icon(Icons.Filled.MoreVert, contentDescription = "More options") }
                    },
                    folderSlots = FolderSlots(
                        title = title,
                        empty = { Text("No photos of this person") },
                    ),
                )
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun personGrid() = capture(loaded)

    @Test
    @Config(qualifiers = "+night")
    fun personGridDark() = capture(loaded, darkTheme = true)

    @Test
    fun unnamedPersonOffline() = capture(loaded.copy(online = false), title = "Unnamed person")

    @Test
    fun personWithoutPhotos() = capture(loaded.copy(items = emptyList()))
}
