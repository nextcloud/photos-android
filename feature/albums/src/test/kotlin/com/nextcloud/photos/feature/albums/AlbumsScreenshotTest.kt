/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The album cards (AL-1) and the add-to-album sheet (AL-4), light and dark. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class AlbumsScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun cards(state: AlbumsUiState, darkTheme: Boolean = false, selected: Long? = null) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                Surface {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(150.dp),
                        contentPadding = PaddingValues(horizontal = AlbumGridPadding),
                    ) {
                        albumsSection(state, TestCovers, AlbumCardActions(), selectedId = selected)
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    private val loaded = AlbumsUiState(available = true, albums = TestAlbums, loaded = true)

    @Test
    fun albums() = cards(loaded, selected = 1)

    /** Font scale 200 % (SPEC §6.5). */
    @Test
    @Config(fontScale = 2.0f)
    fun albumsLargeFont() = cards(loaded)

    @Test
    @Config(qualifiers = "+night")
    fun albumsDark() = cards(loaded, darkTheme = true)

    @Test
    fun noAlbums() = cards(AlbumsUiState(available = true, loaded = true))

    @Test
    fun albumsFailed() = cards(AlbumsUiState(available = true, loaded = true, failure = NetworkFailure.UNREACHABLE))

    private fun sheet(darkTheme: Boolean) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerLow) {
                    AddToAlbumContent(TestAlbums, TestCovers, onNew = {}, onChoose = {}, modifier = Modifier)
                }
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun addToAlbum() = sheet(darkTheme = false)

    @Test
    @Config(qualifiers = "+night")
    fun addToAlbumDark() = sheet(darkTheme = true)
}
