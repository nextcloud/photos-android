/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.stickers

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "Make sticker pack" for a person (SPEC §8, as iOS `StickerPackSheet`). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class StickerPackScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val colors = listOf(Color.rgb(240, 140, 40), Color.rgb(60, 140, 90), Color.rgb(200, 60, 90))

    /** A disc as a sticker would be: transparent around it, with the outline style. */
    private fun sticker(color: Int): Bitmap {
        val size = 200
        val cut = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawCircle(100f, 100f, 90f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
        }
        return StickerMaker.styled(cut, StickerStyle.OUTLINE)
    }

    private fun show(state: StickerPackUiState) {
        compose.setContent { PhotosTheme { StickerPackScreen(state, onClose = {}) } }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun making() = show(StickerPackUiState("Anna", colors.take(2).map(::sticker), total = 6))

    @Test
    fun made() = show(StickerPackUiState("Anna", colors.map(::sticker), 3, StickerPackOutcome.MADE))

    @Test
    fun noGoodPhoto() = show(StickerPackUiState("Anna", outcome = StickerPackOutcome.NONE))
}
