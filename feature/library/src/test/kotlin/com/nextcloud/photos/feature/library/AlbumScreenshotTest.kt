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

/** An album open as a grid (AL-2): name and place in the bar, its photos, remove from album while selecting (AL-5). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class AlbumScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val entries = (0 until 14).map { i ->
        TimelineEntry(
            fileId = 200L - i,
            captureTime = ZonedDateTime.of(2025, 3, 14 - i / 5, 12, 0, 0, 0, ZoneOffset.UTC).toEpochSecond(),
            kind = if (i == 4) MediaKind.VIDEO else MediaKind.IMAGE,
            mimeType = "image/jpeg",
            etag = "e$i",
            width = 4000,
            height = 3000,
            favorite = i == 2,
            isLivePhoto = false,
            blurHash = null,
            durationMs = if (i == 4) 42_000L else null,
        )
    }
    private val items = TimelineSections.flatten(TimelineSections.group(entries, Grouping.DAY, ZoneOffset.UTC))
    private val album = Album(1, "Lisbon 2025", location = "Lisbon", itemCount = entries.size)
    private val loaded = LibraryUiState(items = items, loaded = true, sync = SyncStatus(lastSuccess = 1), album = album)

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
                    // The album menu (rename, delete) comes from feature/albums.
                    actions = {
                        IconButton(onClick = {}) { Icon(Icons.Default.MoreVert, contentDescription = "More options") }
                    },
                    selection = SelectionActions(onAddToAlbum = {}, onRemoveFromAlbum = {}),
                )
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun albumGrid() = capture(loaded)

    @Test
    @Config(qualifiers = "+night")
    fun albumGridDark() = capture(loaded, darkTheme = true)

    @Test
    fun albumSelection() = capture(loaded.copy(selection = setOf(200L, 199L)))

    @Test
    fun albumEmpty() = capture(LibraryUiState(loaded = true, sync = SyncStatus(lastSuccess = 1), album = album))

    /** An empty album offers "Add photos" (AL-4). */
    @Test
    fun albumEmptyWithAddPhotos() {
        compose.setContent {
            PhotosTheme {
                LibraryScreen(
                    state = LibraryUiState(loaded = true, sync = SyncStatus(lastSuccess = 1), album = album),
                    images = TileImageLoader.None,
                    onFilter = {},
                    onColumns = {},
                    onRefresh = {},
                    onOpenPhoto = {},
                    onBack = {},
                    onAddPhotos = {},
                )
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    /** The Library's selection with "Add to album" (AL-4); Save moves to the overflow. */
    @Test
    fun librarySelectionWithAddToAlbum() {
        compose.setContent {
            PhotosTheme {
                LibraryScreen(
                    state = loaded.copy(album = null, selection = setOf(200L)),
                    images = TileImageLoader.None,
                    onFilter = {},
                    onColumns = {},
                    onRefresh = {},
                    onOpenPhoto = {},
                    selection = SelectionActions(onAddToAlbum = {}),
                )
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }
}
