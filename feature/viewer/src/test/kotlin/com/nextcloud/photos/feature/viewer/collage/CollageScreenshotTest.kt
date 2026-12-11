/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.collage

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.extras.CollageStyle
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The collage editor (SPEC §8): a selection as a mosaic, a memory's card, prints on Night, a story with a pick. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class CollageScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val colors = listOf(0xFF3E6D8E, 0xFFC9803B, 0xFF5B8C5A, 0xFF8E3E6D, 0xFF6D8E3E, 0xFF3B80C9).map {
        it.toInt()
    }

    private fun item(id: Long, width: Int, height: Int) = MediaItem(
        fileId = id, path = "/Photos/IMG_$id.jpg", name = "IMG_$id.jpg", mimeType = "image/jpeg",
        kind = MediaKind.IMAGE, size = 1, etag = "e$id", modifiedTime = 0, uploadTime = null, captureTime = 0,
        width = width, height = height, latitude = null, longitude = null, place = null, placeCountry = null,
        favorite = false, permissions = "RGDNVW", mountType = null, ownerId = null, hasPreview = true,
        blurHash = null, livePhotoPeer = null, isLivePhotoVideo = false, caption = null,
    )

    /** A gradient picture of [item]'s shape. */
    private fun picture(item: MediaItem): CollagePicture {
        val width = item.width!! / 10
        val height = item.height!! / 10
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val color = colors[(item.fileId % colors.size).toInt()]
        Canvas(bitmap).drawRect(
            0f,
            0f,
            width.toFloat(),
            height.toFloat(),
            Paint().apply {
                shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), color, -1, Shader.TileMode.MIRROR)
            },
        )
        return CollagePicture(bitmap, null)
    }

    private val items = listOf(
        item(1, 4000, 3000),
        item(2, 3000, 4000),
        item(3, 4000, 4000),
        item(4, 4000, 2250),
        item(5, 3000, 4000),
        item(6, 4000, 3000),
    )

    private fun capture(state: CollageUiState) {
        val withPictures = state.copy(loading = false, pictures = state.items.associate { it.fileId to picture(it) })
        compose.setContent {
            PhotosTheme {
                CollageScreen(withPictures, CollageActions())
            }
        }
        compose.onRoot().captureRoboImage()
    }

    @Test
    fun selectionAsMosaic() = capture(CollageUiState(items = items))

    @Test
    fun memoryCard() = capture(
        CollageUiState(
            items = items,
            style = CollageStyle.MAGAZINE,
            format = CollageFormat.PORTRAIT,
            title = "Summer in Lisbon",
            subtitle = "4 – 12 July 2025",
        ),
    )

    @Test
    fun printsOnNight() = capture(
        CollageUiState(items = items.take(4), style = CollageStyle.POLAROID, theme = CollageTheme.NIGHT, seed = 7u),
    )

    @Test
    fun storyGridOnPaperWithAPick() = capture(
        CollageUiState(
            items = items,
            style = CollageStyle.GRID,
            theme = CollageTheme.PAPER,
            format = CollageFormat.STORY,
            title = "Our garden",
            swapping = 3,
        ),
    )
}
