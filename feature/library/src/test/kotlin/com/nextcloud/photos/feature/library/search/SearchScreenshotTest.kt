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
import com.nextcloud.photos.feature.library.grid.TileImageLoader
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Search tab's intro, no-results state and offline banner (SPEC §6.3). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class SearchScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun capture(state: SearchUiState, darkTheme: Boolean = false) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                Surface { SearchScreen(state, TileImageLoader.None, onQuery = {}, onOpenPhoto = {}) }
            }
        }
        compose.onRoot().captureRoboImage()
    }

    @Test
    fun intro() = capture(SearchUiState())

    @Test
    fun noResults() = capture(SearchUiState(query = "madrid", searched = true))

    @Test
    @Config(qualifiers = "+night")
    fun noResultsDark() = capture(SearchUiState(query = "madrid", searched = true), darkTheme = true)

    @Test
    fun noResultsOffline() = capture(SearchUiState(query = "madrid", searched = true, online = false))
}
