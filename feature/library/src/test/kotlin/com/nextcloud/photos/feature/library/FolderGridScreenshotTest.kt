/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DriveFolderUpload
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.data.library.SyncStatus
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.timeline.Grouping
import com.nextcloud.photos.core.domain.timeline.TimelineSections
import com.nextcloud.photos.core.model.Folder
import com.nextcloud.photos.core.model.FolderView
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.Tag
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

/**
 * A folder open as a grid (FS-1, FS-2): its name and who shared it in the bar, the header the app puts above the
 * photos (breadcrumb and subfolders, here a stand-in), and what shows when it has no photos.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class FolderGridScreenshotTest {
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
    private val source = FolderSource(FolderView.SHARED, "/Lisbon 2025")
    private val folder = Folder(FolderView.SHARED, source.path, "Lisbon 2025", mountType = "shared", ownerName = "Bob")
    private val loaded = LibraryUiState(
        items = items,
        loaded = true,
        sync = SyncStatus(lastSuccess = 1),
        folderSource = source,
        folder = folder,
    )

    private fun capture(state: LibraryUiState, darkTheme: Boolean = false, highlight: Long? = null) {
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
                    folderSlots = FolderSlots(
                        title = "Lisbon 2025",
                        actions = {
                            IconButton(onClick = {
                            }) { Icon(Icons.Outlined.DriveFolderUpload, contentDescription = null) }
                        },
                        header = {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(120.dp)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            ) { Text("Subfolders") }
                        },
                        empty = { Text("No photos in this folder") },
                        highlight = highlight,
                    ),
                )
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun sharedFolderGrid() = capture(loaded)

    @Test
    @Config(qualifiers = "+night")
    fun sharedFolderGridDark() = capture(loaded, darkTheme = true)

    /** "Show in folder" (FS-3): the photo the viewer showed is scrolled to and marked. */
    @Test
    fun folderShownForAPhoto() = capture(loaded, highlight = 293)

    @Test
    @Config(qualifiers = "+night")
    fun folderShownForAPhotoDark() = capture(loaded, darkTheme = true, highlight = 293)

    @Test
    fun folderWithoutPhotos() = capture(loaded.copy(items = emptyList()))

    /** A tag's photos (TG-3): its name and how many photos it has in the bar. */
    private val tagged = LibraryUiState(
        items = items,
        loaded = true,
        sync = SyncStatus(lastSuccess = 1),
        tagId = 4,
        tag = Tag(4, "Beach", count = 10),
    )

    @Test
    fun tagGrid() = capture(tagged)

    @Test
    @Config(qualifiers = "+night")
    fun tagGridDark() = capture(tagged, darkTheme = true)

    @Test
    fun tagWithoutPhotos() = capture(tagged.copy(items = emptyList()))
}
