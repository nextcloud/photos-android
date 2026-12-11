/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.TimelineFilter
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Collections as list-detail next to the navigation drawer on an expanded window (SPEC §6.1). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w1280dp-h800dp-xhdpi")
class CollectionsPaneScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @OptIn(ExperimentalMaterial3Api::class)
    private fun capture(initial: TimelineFilter?, darkTheme: Boolean = false) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                MainTabs {
                    CollectionsPane(
                        list = { selected, onOpen -> CollectionsScreen(onOpen = onOpen, selected = selected) },
                        detail = { _, _, _ ->
                            // Stands in for the collection's grid (a RecyclerView, tested in feature/library).
                            Scaffold(topBar = { TopAppBar(title = { Text("Favourites") }) }) { padding ->
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(COLUMNS),
                                    modifier = Modifier.padding(padding),
                                    horizontalArrangement = Arrangement.spacedBy(1.dp),
                                    verticalArrangement = Arrangement.spacedBy(1.dp),
                                ) {
                                    items(TILES) {
                                        Box(
                                            Modifier.aspectRatio(1f)
                                                .background(MaterialTheme.colorScheme.surfaceVariant),
                                        )
                                    }
                                }
                            }
                        },
                        initial = initial?.let { OpenCollection.Filter(it) },
                    )
                }
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun expandedListDetail() = capture(TimelineFilter.FAVORITES)

    @Test
    @Config(qualifiers = "+night")
    fun expandedListDetailDark() = capture(TimelineFilter.FAVORITES, darkTheme = true)

    @Test
    fun expandedPlaceholder() = capture(initial = null)

    private companion object {
        const val COLUMNS = 5
        const val TILES = 30
    }
}
