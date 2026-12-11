/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.compare

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.compare.CompareZoom
import com.nextcloud.photos.core.domain.compare.Fraction
import com.nextcloud.photos.core.model.CullingFlag
import com.nextcloud.photos.core.model.CullingMark
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.testing.checkAccessibility
import com.nextcloud.photos.core.ui.CullingUiState
import com.nextcloud.photos.feature.viewer.ViewerImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Compare (SPEC §7.8): 2-up side by side or stacked, 4-up, zoomed together, with marks and the focus. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class CompareScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val colors = listOf(Color(0xFF3E6D8E), Color(0xFFC9803B), Color(0xFF5B8C5A), Color(0xFF8E3E6D))

    /** Photos as gradients fitted into their pane, so the zoom and the frame show. */
    private val image = ViewerImage { item, _, _, modifier ->
        val color = colors[(item.fileId % colors.size).toInt()]
        val ratio = (item.width ?: 1).toFloat() / (item.height ?: 1)
        Box(modifier) {
            Box(
                Modifier.fillMaxSize().wrapContentSize(Alignment.Center).aspectRatio(ratio)
                    .background(Brush.linearGradient(listOf(color, Color.White, color))),
            )
        }
    }

    private fun item(id: Long, width: Int = 4000, height: Int = 3000) = MediaItem(
        fileId = id, path = "/Photos/IMG_$id.jpg", name = "IMG_$id.jpg", mimeType = "image/jpeg",
        kind = MediaKind.IMAGE, size = 1, etag = "e$id", modifiedTime = 0, uploadTime = null, captureTime = 0,
        width = width, height = height, latitude = null, longitude = null, place = null, placeCountry = null,
        favorite = false, permissions = "RGDNVW", mountType = null, ownerId = null, hasPreview = true,
        blurHash = null, livePhotoPeer = null, isLivePhotoVideo = false, caption = null,
    )

    private val culling = CompareCulling(
        state = CullingUiState(
            available = true,
            marks = mapOf(1L to CullingMark(4, CullingFlag.PICK), 2L to CullingMark(flag = CullingFlag.REJECT)),
        ),
        onApply = { _, _ -> },
    )

    private fun capture(items: List<MediaItem>, zoom: CompareZoom = CompareZoom()) {
        compose.setContent {
            PhotosTheme(darkTheme = true) {
                CompareScreen(items, image, culling, onClose = {}, initialZoom = zoom)
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    /** A tall window: one above the other. */
    @Test
    fun twoStacked() = capture(listOf(item(1), item(2, width = 3000, height = 4000)))

    @Test
    @Config(qualifiers = "w891dp-h411dp-xxhdpi")
    fun twoSideBySide() = capture(listOf(item(1), item(2)))

    @Test
    fun fourUp() = capture((1L..4L).map { item(it) })

    /** Zoomed in: every photo shows the same spot. */
    @Test
    fun threeZoomedTogether() = capture((1L..3L).map { item(it) }, CompareZoom(zoom = 3.0, center = Fraction(0.3, 0.6)))
}
