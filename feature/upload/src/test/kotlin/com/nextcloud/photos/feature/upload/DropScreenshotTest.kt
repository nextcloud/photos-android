/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.upload

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The drop highlight over a grid of photos (SPEC §6.6, §7.24). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w600dp-h500dp-xhdpi")
class DropScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun uploadHighlight() = capture(DropHint.UPLOAD, darkTheme = false)

    @Test
    @Config(qualifiers = "+night")
    fun uploadHighlightDark() = capture(DropHint.UPLOAD, darkTheme = true)

    @Test
    fun albumHighlight() = capture(DropHint.ALBUM, darkTheme = false)

    @Test
    @Config(qualifiers = "+night")
    fun albumHighlightDark() = capture(DropHint.ALBUM, darkTheme = true)

    /** AL-4: an album card in the Collections list under a drag. */
    @Test
    fun albumCardHighlight() = captureCards(darkTheme = false)

    @Test
    @Config(qualifiers = "+night")
    fun albumCardHighlightDark() = captureCards(darkTheme = true)

    private fun captureCards(darkTheme: Boolean) {
        composeRule.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                Surface {
                    Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        repeat(CARDS) { index ->
                            Box(Modifier.size(CARD)) {
                                Box(Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)).background(TILE))
                                if (index == 1) CardDropHighlight(Modifier.matchParentSize())
                            }
                        }
                    }
                }
            }
        }
        composeRule.onRoot().captureRoboImage()
        composeRule.checkAccessibility()
    }

    private fun capture(hint: DropHint, darkTheme: Boolean) {
        composeRule.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                Surface {
                    Box(Modifier.fillMaxSize()) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(COLUMNS),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            items(TILES) { index ->
                                Box(
                                    Modifier.aspectRatio(1f).background(
                                        if (index % 2 == 0) MaterialTheme.colorScheme.surfaceVariant else TILE,
                                    ),
                                )
                            }
                        }
                        DropHighlight(hint, Modifier.fillMaxSize())
                    }
                }
            }
        }
        composeRule.onRoot().captureRoboImage()
        composeRule.checkAccessibility()
    }

    private companion object {
        const val COLUMNS = 5
        const val TILES = 20
        const val CARDS = 3
        val CARD = 160.dp
        val TILE = Color(0xFF8AA4B8)
    }
}
