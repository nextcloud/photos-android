/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.LibraryZoomLevel
import com.nextcloud.photos.core.model.TimelineFilter
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Years, Months and Days (SPEC §6.4). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class LibraryZoomScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun years() = capture(LibraryZoomLevel.YEARS)

    @Test
    fun months() = capture(LibraryZoomLevel.MONTHS)

    @Test
    fun days() = capture(LibraryZoomLevel.DAYS)

    @Test
    @Config(qualifiers = "+night")
    fun daysDark() = capture(LibraryZoomLevel.DAYS, darkTheme = true)

    /** A collection (Favourites) has the same levels as the Library. */
    @Test
    fun favouritesMonths() = capture(LibraryZoomLevel.MONTHS, collection = TimelineFilter.FAVORITES)

    /** The cards keep showing what is saved on the device, under the offline banner (SPEC §6.3). */
    @Test
    fun yearsOffline() = capture(LibraryZoomLevel.YEARS, online = false)

    private fun capture(
        zoom: LibraryZoomLevel,
        darkTheme: Boolean = false,
        collection: TimelineFilter? = null,
        online: Boolean = true,
    ) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                LibraryScreen(
                    state = ZoomTestData.state(zoom, collection, online),
                    images = ZoomTestData.colors,
                    onFilter = {},
                    onColumns = {},
                    onRefresh = {},
                    onOpenPhoto = {},
                    fixedFilter = collection,
                    onBack = collection?.let { {} },
                )
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }
}
