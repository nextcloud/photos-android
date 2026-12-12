/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.AlbumActivity
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Activity in shared albums (SH-9): the row in Collections and its list. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class AlbumActivityScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val activity = listOf(
        AlbumActivity(1, 10, "Lisbon 2025", "Bob Example", 12, newAlbum = false, detectedAt = 2),
        AlbumActivity(2, 11, "Porto weekend", "Anna Lima", 18, newAlbum = true, detectedAt = 1),
        AlbumActivity(3, 12, "Family", null, 1, newAlbum = false, detectedAt = 0),
    )

    @Test
    fun rowAndList() {
        val opened = mutableListOf<Long>()
        compose.setContent {
            PhotosTheme {
                Surface {
                    Column {
                        AlbumActivityRow(activity, onOpenAlbum = {}, onMarkAllSeen = {})
                        AlbumActivityList(activity, onOpen = { opened += it }, onMarkAllSeen = {})
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
        compose.onNodeWithText("Porto weekend").performClick()
        assertEquals(listOf(11L), opened)
    }

    @Test
    @Config(qualifiers = "+night")
    fun rowDark() {
        compose.setContent {
            PhotosTheme(darkTheme = true) { Surface { AlbumActivityRow(activity, {}, {}) } }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }
}
