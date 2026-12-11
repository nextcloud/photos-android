/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.testing.checkAccessibility
import com.nextcloud.photos.core.ui.PhotoMorph
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A frame of the tile ↔ viewer transition (SPEC §6.2), frozen at a fraction: the 4:3 photo on its way from its square
 * tile (cropped) to the viewer (whole), over the grid with the background fading in.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class ViewerTransitionScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun capture(fraction: Float) {
        compose.setContent {
            PhotosTheme {
                val density = LocalDensity.current
                val tilePx = with(density) { TILE.toPx() }
                val tile = Rect(Offset(tilePx, tilePx * 2), Size(tilePx, tilePx))
                val transition = remember {
                    ViewerTransition({ null }, reducedMotion = false, initialProgress = fraction, tile = tile)
                }
                // The grid below, with the photo's tile left empty (it is hidden while the photo flies).
                Box(Modifier.fillMaxSize().background(Color.White)) {
                    repeat(GRID) { row ->
                        repeat(GRID) { column ->
                            if (row != 2 || column != 1) {
                                Box(
                                    Modifier.offset(TILE * column, TILE * row).size(TILE - 1.dp)
                                        .background(Color.LightGray),
                                )
                            }
                        }
                    }
                }
                Box(
                    Modifier.fillMaxSize()
                        .drawBehind { drawRect(Color.Black.copy(alpha = transition.backgroundAlpha(1f))) }
                        .viewerTransition(transition, photoSize = { PHOTO }, dragY = { 0f }),
                ) {
                    // Stands in for the photo, drawn fitted as the viewer draws it.
                    Canvas(Modifier.fillMaxSize()) {
                        val fitted = PhotoMorph.fit(PHOTO.width, PHOTO.height, Rect(Offset.Zero, size))
                        drawRect(
                            Brush.linearGradient(listOf(BLUE, YELLOW), fitted.topLeft, fitted.bottomRight),
                            topLeft = fitted.topLeft,
                            size = fitted.size,
                        )
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun inTheTile() = capture(0f)

    @Test
    fun halfway() = capture(HALF)

    @Test
    fun open() = capture(1f)

    private companion object {
        val TILE = 100.dp
        const val GRID = 5
        const val HALF = 0.5f
        val PHOTO = IntSize(4000, 3000)
        val BLUE = Color(0xFF0082C9)
        val YELLOW = Color(0xFFF4B400)
    }
}
