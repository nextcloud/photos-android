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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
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
    }

    private companion object {
        const val COLUMNS = 5
        const val TILES = 20
        val TILE = Color(0xFF8AA4B8)
    }
}
