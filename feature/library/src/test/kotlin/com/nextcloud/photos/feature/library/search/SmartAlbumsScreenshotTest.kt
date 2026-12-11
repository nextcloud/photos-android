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
import com.nextcloud.photos.core.domain.search.SmartRules
import com.nextcloud.photos.core.model.SearchFilter
import com.nextcloud.photos.core.model.SmartAlbum
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneId

/** Collections › Smart albums (SR-5). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class SmartAlbumsScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val zone = ZoneId.systemDefault()
    private val albums = listOf(
        SmartAlbum.create(
            "Anna at the beach",
            SmartRules.fromSearch(listOf(SearchFilter.Person(1, "Anna"), SearchFilter.Tag(2, "Beach")), zone),
            1.0,
            id = "a",
        ),
        SmartAlbum.create(
            "Portugal 2023",
            SmartRules.fromSearch(
                listOf(
                    SearchFilter.Place("Lisbon"),
                    SearchFilter.Place("Porto"),
                    SearchDates.year(2023),
                    SearchFilter.Videos,
                ),
                zone,
            ),
            1.0,
            id = "b",
        ),
    )

    private fun capture(state: SmartAlbumsUiState, darkTheme: Boolean = false) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                Surface { SmartAlbumsScreen(state, SmartAlbumsActions(), selectedId = "B") }
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun list() = capture(SmartAlbumsUiState(albums, loaded = true))

    @Test
    @Config(qualifiers = "+night")
    fun listDark() = capture(SmartAlbumsUiState(albums, loaded = true), darkTheme = true)

    @Test
    fun empty() = capture(SmartAlbumsUiState(loaded = true))
}
