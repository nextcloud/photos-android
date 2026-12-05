/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.AlbumCover
import com.nextcloud.photos.feature.albums.AlbumCovers
import com.nextcloud.photos.feature.albums.AlbumsUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Collections tab with albums (SPEC §6.1, AL-1): phone, dark, and a tablet with an album open (list-detail). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CollectionsAlbumsScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val covers = AlbumCovers { cover, modifier ->
        Box(modifier.background(COLORS[(cover.fileId % COLORS.size).toInt()]))
    }
    private val albums = AlbumsUiState(
        available = true,
        loaded = true,
        albums = listOf(
            Album(1, "Lisbon 2025", "Lisbon", 42, AlbumCover(11), dateStart = 1_736_900_000, dateEnd = 1_742_000_000),
            Album(
                2,
                "Family",
                itemCount = 318,
                cover = AlbumCover(12),
                dateStart = 1_600_000_000,
                dateEnd = 1_760_000_000,
            ),
            Album(
                3,
                "Garden",
                itemCount = 7,
                cover = AlbumCover(13),
                dateStart = 1_750_000_000,
                dateEnd = 1_750_500_000,
            ),
            Album(4, "New album", synced = false),
        ),
    )

    private fun capture(darkTheme: Boolean = false, selected: OpenCollection? = null) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                MainTabs {
                    CollectionsScreen(onOpen = {}, albums = albums, covers = covers, selected = selected)
                }
            }
        }
        compose.onRoot().captureRoboImage()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun phone() = capture()

    @Test
    @Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
    fun phoneDark() = capture(darkTheme = true)

    @Test
    @Config(qualifiers = "w900dp-h1280dp-xhdpi")
    fun tabletWithAlbumOpen() = capture(selected = OpenCollection.Album(1))

    private companion object {
        val COLORS = listOf(Color(0xFF4E7A9B), Color(0xFFB5835A), Color(0xFF6B8E5A), Color(0xFF8C6BA8))
    }
}
