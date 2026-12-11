/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.tags

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.Tag
import com.nextcloud.photos.core.model.TagCover
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.checkAccessibility
import com.nextcloud.photos.feature.discover.folders.FolderImages
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Tags view (TG-1) and the tag picker (TG-2). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class TagsScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val images = FolderImages { preview, modifier ->
        Box(modifier.background(COLORS[(preview.fileId % COLORS.size).toInt()]))
    }

    private val tags = listOf(
        Tag(1, "Beach", count = 42, cover = TagCover(1, "e1")),
        Tag(2, "Dog", userAssignable = false, count = 7, cover = TagCover(2, "e2")),
        Tag(3, "Family", color = "#0082c9", count = 128, cover = TagCover(3, "e3")),
        Tag(4, "Mountains and lakes in the summer", count = 1, cover = TagCover(4, "")),
        Tag(5, "Receipts", count = 3),
    )

    private fun list(state: TagsUiState, darkTheme: Boolean = false) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                Surface { TagsScreen(state, images, onOpen = {}, onBack = {}) }
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun tags() = list(TagsUiState(tags = tags, loaded = true))

    @Test
    @Config(qualifiers = "+night")
    fun tagsDark() = list(TagsUiState(tags = tags, loaded = true), darkTheme = true)

    @Test
    fun noTags() = list(TagsUiState(loaded = true))

    @Test
    fun firstLoad() = list(TagsUiState(loaded = true, refreshing = true))

    @Test
    fun tagsOffline() = list(TagsUiState(tags = tags.take(2), loaded = true, online = false))

    @Test
    fun tagsFailed() = list(TagsUiState(tags = tags.take(2), loaded = true, failure = NetworkFailure.UNREACHABLE))

    private val picker = TagPickerUiState(
        loaded = true,
        tags = listOf(
            Tag(1, "Beach"),
            Tag(3, "Family", color = "#0082c9"),
            Tag(6, "Holiday"),
            Tag(7, "Team", canAssign = false),
        ),
        counts = mapOf(1L to 3, 3L to 1),
        editable = 3,
    )

    private fun picker(state: TagPickerUiState, darkTheme: Boolean = false) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                Surface { TagPicker(state, TagPickerActions()) }
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun tagPicker() = picker(picker)

    @Test
    @Config(qualifiers = "+night")
    fun tagPickerDark() = picker(picker, darkTheme = true)

    @Test
    fun tagPickerNewTag() = picker(picker.copy(query = "Hol"))

    @Test
    fun tagPickerCreate() = picker(picker.copy(query = "Sunset", readOnly = 2))

    @Test
    fun tagPickerOfflineReadOnly() = picker(picker.copy(offline = true, editable = 0, counts = mapOf(1L to 1)))

    @Test
    fun tagPickerLoading() = picker(TagPickerUiState())

    private companion object {
        val COLORS = listOf(Color(0xFF4E7A9B), Color(0xFFB5835A), Color(0xFF6B8E5A), Color(0xFF8C6BA8))
    }
}
