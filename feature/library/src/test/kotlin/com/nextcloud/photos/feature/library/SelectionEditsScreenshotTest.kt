/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.data.library.SyncStatus
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.editing.BuiltInPreset
import com.nextcloud.photos.core.domain.editing.EditPreset
import com.nextcloud.photos.core.domain.timeline.Grouping
import com.nextcloud.photos.core.domain.timeline.TimelineSections
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.testing.checkAccessibility
import com.nextcloud.photos.feature.library.grid.TileImageLoader
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime

/**
 * Apply Preset ▸ on a selection and the progress while a look is written into files (SPEC §7.16, as iOS's grid menu
 * and task progress).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class SelectionEditsScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val entries = (0 until 6).map { i ->
        TimelineEntry(
            fileId = 100L - i,
            captureTime = ZonedDateTime.of(2024, 3, 12, 12, i, 0, 0, ZoneOffset.UTC).toEpochSecond(),
            kind = MediaKind.IMAGE,
            mimeType = "image/jpeg",
            etag = "e$i",
            width = 4000,
            height = 3000,
            favorite = false,
            isLivePhoto = false,
            blurHash = null,
            path = "/Photos/IMG_$i.jpg",
        )
    }
    private val items = TimelineSections.flatten(TimelineSections.group(entries, Grouping.DAY, ZoneOffset.UTC))
    private val synced = SyncStatus(lastSuccess = System.currentTimeMillis() / 1000)
    private val presets = BuiltInPreset.entries.filter { it.segmentations.isEmpty() }.map { it.preset } +
        EditPreset("A1", "Evening", BuiltInPreset.WARM.recipe, Instant.EPOCH)
    private val selected = LibraryUiState(
        items = items,
        loaded = true,
        sync = synced,
        selection = setOf(100L, 99L),
        presets = presets,
    )

    /** "Apply Preset" opens its submenu in the menu's place: built-in presets by their names, then the user's. */
    @Test
    fun presetSubmenu() {
        val applied = mutableListOf<EditPreset>()
        setContent(selected, SelectionActions(onApplyPreset = { applied += it }))
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Apply Preset").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Evening").assertExists()
        compose.onNode(isPopup()).captureRoboImage()
        compose.checkAccessibility()
        compose.onNodeWithText("Evening").performClick()
        assertEquals(listOf("A1"), applied.map { it.id })
    }

    /** No "Apply Preset" where the grid does not offer it. */
    @Test
    fun noPresetsWithoutTheAction() {
        setContent(selected, SelectionActions())
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Apply Preset").assertDoesNotExist()
    }

    /** "Applying edits to 3 of 12…" with Cancel while a look is written into files. */
    @Test
    fun progress() {
        var cancelled = 0
        setContent(
            selected.copy(selection = emptySet(), lookProgress = LookProgress(2, 12)),
            SelectionActions(onCancelLook = {
                cancelled++
            }),
        )
        compose.onNode(isDialog()).captureRoboImage()
        compose.checkAccessibility()
        compose.onNodeWithText("Applying edits to 3 of 12…").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(1, cancelled)
    }

    @Test
    @Config(qualifiers = "+night")
    fun progressDark() {
        setContent(
            selected.copy(selection = emptySet(), lookProgress = LookProgress(11, 12)),
            SelectionActions(),
            darkTheme = true,
        )
        compose.onNode(isDialog()).captureRoboImage()
        compose.checkAccessibility()
    }

    private fun setContent(state: LibraryUiState, selection: SelectionActions, darkTheme: Boolean = false) {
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
