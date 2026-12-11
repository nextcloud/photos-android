/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.search

import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.search.SearchDates
import com.nextcloud.photos.core.model.SearchFilter
import com.nextcloud.photos.core.testing.checkAccessibility
import com.nextcloud.photos.feature.library.grid.TileImageLoader
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Month

/** The Search tab's intro, suggestions, chips, no-results state and offline banner (SPEC §6.3, §7.7). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class SearchScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun capture(state: SearchUiState, darkTheme: Boolean = false) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                Surface { SearchScreen(state, TileImageLoader.None, SearchActions(), onOpenPhoto = {}) }
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun intro() = capture(SearchUiState())

    private val madrid = listOf(SearchFilter.Text("madrid"), SearchDates.year(2023), SearchFilter.Videos)

    @Test
    fun noResults() = capture(SearchUiState(filters = madrid, searched = true))

    /** Font scale 200 % (SPEC §6.5): the chips scroll sideways next to the count. */
    @Test
    @Config(fontScale = 2.0f)
    fun noResultsLargeFont() = capture(SearchUiState(filters = madrid, searched = true))

    @Test
    @Config(qualifiers = "+night")
    fun noResultsDark() = capture(SearchUiState(filters = madrid, searched = true), darkTheme = true)

    @Test
    fun noResultsOffline() = capture(SearchUiState(filters = madrid, searched = true, online = false))

    @Test
    fun suggestions() = capture(
        SearchUiState(
            query = "anna",
            suggestions = listOf(
                SearchFilter.Place("Annaberg"),
                SearchFilter.Person(1, "Anna"),
                SearchFilter.Person(2, "Johanna"),
                SearchFilter.Tag(3, "Anniversary"),
                SearchFilter.Album(4, "Anna's birthday"),
                SearchFilter.Text("anna"),
            ),
        ),
    )

    @Test
    @Config(qualifiers = "+night")
    fun suggestionsDark() = capture(
        SearchUiState(
            query = "june",
            suggestions = listOf(
                SearchDates.month(2025, Month.JUNE),
                SearchDates.month(2024, Month.JUNE),
                SearchFilter.Text("june"),
            ),
            filters = listOf(SearchFilter.Favorites),
        ),
        darkTheme = true,
    )

    @Test
    fun recentSearches() = capture(
        SearchUiState(
            recents = listOf(
                listOf(SearchFilter.Place("Lisbon"), SearchDates.year(2019)),
                listOf(SearchFilter.Person(1, "Anna"), SearchFilter.Videos),
                listOf(SearchFilter.Text("birthday cake")),
            ),
        ),
    )

    @Test
    fun understoodSentence() = capture(
        SearchUiState(
            query = "videos of anna in paris 2023",
            understood = listOf(
                SearchFilter.Videos,
                SearchFilter.Person(1, "Anna"),
                SearchFilter.Place("Paris"),
                SearchDates.year(2023),
            ),
            suggestions = listOf(SearchFilter.Text("videos of anna in paris 2023")),
        ),
    )

    /** Camera and lens chips (iOS SPEC §22.3): cameras and a lens by their names, and a camera chip in use. */
    @Test
    fun cameraSuggestions() = capture(
        SearchUiState(
            query = "fuji",
            suggestions = listOf(
                SearchFilter.Camera("Fujifilm X100V"),
                SearchFilter.Camera("Fujifilm X-T5"),
                SearchFilter.Lens("Fujinon XF23mmF2 R WR"),
                SearchFilter.Text("fuji"),
            ),
            filters = listOf(SearchFilter.Camera("Canon EOS R5")),
        ),
    )
}
