/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.data.library.SyncStatus
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.designsystem.StateAction
import com.nextcloud.photos.core.domain.timeline.Grouping
import com.nextcloud.photos.core.domain.timeline.TimelineSections
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.testing.checkAccessibility
import com.nextcloud.photos.core.ui.LockedMessage
import com.nextcloud.photos.feature.library.grid.TileImageLoader
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneOffset
import java.time.ZonedDateTime

/** The archive (SPEC §7.13): the library's grid titled Archive, its empty state, Unarchive, and the lock. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class ArchiveScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val entries = (0 until 9).map { i ->
        TimelineEntry(
            fileId = 100L - i,
            captureTime = ZonedDateTime.of(2024, 3, 12 - i / 4, 12, 0, 0, 0, ZoneOffset.UTC).toEpochSecond(),
            kind = if (i == 4) MediaKind.VIDEO else MediaKind.IMAGE,
            mimeType = "image/jpeg",
            etag = "e$i",
            width = 4000,
            height = 3000,
            favorite = false,
            isLivePhoto = false,
            blurHash = null,
            path = "/.archive/Photos/IMG_$i.jpg",
        )
    }
    private val items = TimelineSections.flatten(TimelineSections.group(entries, Grouping.DAY, ZoneOffset.UTC))
    private val synced = SyncStatus(lastSuccess = System.currentTimeMillis() / 1000)

    @Test
    fun archive() = capture(LibraryUiState(items = items, loaded = true, sync = synced, archive = true))

    @Test
    @Config(qualifiers = "+night")
    fun archiveDark() =
        capture(LibraryUiState(items = items, loaded = true, sync = synced, archive = true), darkTheme = true)

    @Test
    fun emptyArchive() = capture(LibraryUiState(loaded = true, sync = synced, archive = true))

    @Test
    @Config(qualifiers = "+night")
    fun emptyArchiveDark() = capture(LibraryUiState(loaded = true, sync = synced, archive = true), darkTheme = true)

    /** The selection's menu offers Unarchive in the archive. */
    @Test
    fun unarchiveInTheSelectionMenu() {
        val state = LibraryUiState(items = items, loaded = true, sync = synced, archive = true, selection = setOf(100L))
        var archived = 0
        setContent(state, selection = SelectionActions(onArchive = { archived++ }))
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Archive").assertDoesNotExist()
        compose.onNodeWithText("Unarchive").performClick()
        assertEquals(1, archived)
    }

    /** And Archive in the library. */
    @Test
    fun archiveInTheSelectionMenu() {
        val state = LibraryUiState(items = items, loaded = true, sync = synced, selection = setOf(100L, 99L))
        setContent(state, selection = SelectionActions(onArchive = {}))
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Archive").assertExists()
    }

    @Test
    fun locked() {
        compose.setContent {
            PhotosTheme { Surface { LockedMessage("Archive is locked", action = StateAction("Unlock") {}) } }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    private fun capture(state: LibraryUiState, darkTheme: Boolean = false) {
        setContent(state, darkTheme)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    private fun setContent(
        state: LibraryUiState,
        darkTheme: Boolean = false,
        selection: SelectionActions = SelectionActions(),
    ) {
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
                    selection = selection,
                )
            }
        }
    }
}
