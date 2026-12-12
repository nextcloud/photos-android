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
import com.nextcloud.photos.core.model.AlbumCollaborator
import com.nextcloud.photos.core.model.AlbumCover
import com.nextcloud.photos.core.model.AlbumFilters
import com.nextcloud.photos.core.model.AlbumOwner
import com.nextcloud.photos.core.model.AlbumPhotosSortOrder
import com.nextcloud.photos.core.model.AlbumSortOrder
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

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

    private val sharedWith = listOf(
        AlbumCollaborator("anna", "Anna Lima", AlbumCollaborator.Type.USER),
        AlbumCollaborator("family", "Family", AlbumCollaborator.Type.GROUP),
        AlbumCollaborator("Token0123456789abcdefABCDEF01234", "Public link", AlbumCollaborator.Type.LINK),
    )

    /** Shared with the user by Bob (SH-3): the title without the owner, Bob's avatar and name. */
    private val porto = Album(
        id = 3,
        name = "Porto weekend",
        itemCount = 18,
        cover = AlbumCover(12),
        dateStart = 1_746_000_000,
        dateEnd = 1_746_200_000,
        owner = AlbumOwner("bob", "Bob Example"),
    )

    private fun showHeader(album: Album, darkTheme: Boolean = false) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                Surface {
                    AlbumHeader(album, TestCovers)
                }
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    private val filters = AlbumFilters(
        dateRanges = listOf(AlbumFilters.DateRange(LocalDate.of(2025, 1, 10), LocalDate.of(2025, 1, 20))),
        places = listOf("Lisbon", "Sintra"),
        names = listOf("tram"),
    )

    /** An album with smart filters (AL-6): they show under the place. */
    @Test
    fun headerWithSmartFilters() = showHeader(lisbon.copy(filters = filters))

    /** The smart filters sheet (AL-6): dates, places and words, how many photos they pulled in. */
    @Test
    fun smartFiltersSheet() {
        compose.setContent {
            PhotosTheme {
                Surface {
                    AlbumFiltersContent(
                        AlbumFiltersUiState(albumId = 1, filters = filters, filtered = 12, names = true),
                        onChange = {},
                        onSave = {},
                        onDismiss = {},
                    )
                }
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    /** Saving failed (offline), dark; without name filters (Nextcloud 33, 34). */
    @Test
    @Config(qualifiers = "+night")
    fun smartFiltersSheetFailedDark() {
        compose.setContent {
            PhotosTheme(darkTheme = true) {
                Surface {
                    AlbumFiltersContent(
                        AlbumFiltersUiState(albumId = 1, filters = filters.copy(names = emptyList()), failed = true),
                        onChange = {},
                        onSave = {},
                        onDismiss = {},
                    )
                }
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun header() = showHeader(lisbon.copy(collaborators = sharedWith))

    @Test
    @Config(qualifiers = "+night")
    fun headerDark() = showHeader(lisbon.copy(collaborators = sharedWith), darkTheme = true)

    @Test
    fun sharedWithMeHeader() = showHeader(porto)

    @Test
    @Config(qualifiers = "+night")
    fun sharedWithMeHeaderDark() = showHeader(porto, darkTheme = true)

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
        compose.checkAccessibility()
    }

    @Test
    fun sortMenu() = showMenu(darkTheme = false)

    @Test
    @Config(qualifiers = "+night")
    fun sortMenuDark() = showMenu(darkTheme = true)
}
