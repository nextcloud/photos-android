/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.AlbumCover
import com.nextcloud.photos.core.model.AlbumPhotosSortOrder
import com.nextcloud.photos.core.model.AlbumSortOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** An album's header (AL-2), the album list's sort menu (AL-1) and the photo order (AL-2), light and dark. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class AlbumHeaderScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val lisbon = Album(
        id = 1,
        name = "Lisbon 2025",
        location = "Lisbon, Portugal",
        itemCount = 42,
        cover = AlbumCover(11),
        dateStart = 1_736_900_000,
        dateEnd = 1_742_000_000,
        description = "A week of trams, tiles and pastéis de nata with the whole family. We walked from Alfama " +
            "down to the river every evening and took the train to Sintra on the last day.",
        coverChosen = true,
    )

    private fun showHeader(album: Album, darkTheme: Boolean = false, sharedWith: List<String> = emptyList()) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                Surface {
                    AlbumHeader(album, TestCovers, sharedWith = sharedWith, publicLink = sharedWith.isNotEmpty())
                }
            }
        }
        compose.onRoot().captureRoboImage()
    }

    @Test
    fun header() = showHeader(lisbon, sharedWith = listOf("Anna", "Family"))

    @Test
    @Config(qualifiers = "+night")
    fun headerDark() = showHeader(lisbon, darkTheme = true, sharedWith = listOf("Anna", "Family"))

    /** A stock server: no description; a new album has neither photos nor dates. */
    @Test
    fun headerPlain() = showHeader(Album(2, "New album", itemCount = 0))

    private fun showMenu(darkTheme: Boolean) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shadowElevation = 3.dp,
                    modifier = Modifier.padding(16.dp),
                ) {
                    Column(Modifier.width(IntrinsicSize.Max).padding(vertical = 8.dp)) {
                        AlbumSortItems(AlbumSortOrder.RECENT, AlbumSortOrder.entries) {}
                        AlbumPhotoOrderItems(AlbumPhotosSortOrder.OLDEST) {}
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage()
    }

    @Test
    fun sortMenu() = showMenu(darkTheme = false)

    @Test
    @Config(qualifiers = "+night")
    fun sortMenuDark() = showMenu(darkTheme = true)
}
