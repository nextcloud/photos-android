/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.slideshow

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.data.memories.SlideshowMusic
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.memories.MemorySlideshow
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.MemoryKind
import com.nextcloud.photos.core.testing.checkAccessibility
import com.nextcloud.photos.feature.viewer.ViewerImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

/** The memory slideshow (ME-4): its title card, a photo with the controls, stepping and the music's speaker. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class MemorySlideshowScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val colors = listOf(Color(0xFF3E6D8E), Color(0xFFC9803B), Color(0xFF5B8C5A))

    /** Photos as gradients, so the frame shows where the picture is. */
    private val image = ViewerImage { item, _, _, modifier ->
        val color = colors[(item.fileId % colors.size).toInt()]
        Box(modifier.background(Brush.verticalGradient(listOf(color, color.copy(alpha = 0.4f)))))
    }

    private fun item(id: Long, kind: MediaKind = MediaKind.IMAGE) = MediaItem(
        fileId = id, path = "/Photos/IMG_$id.jpg", name = "IMG_$id.jpg", mimeType = "image/jpeg", kind = kind,
        size = 1, etag = "e$id", modifiedTime = 0, uploadTime = null, captureTime = 0, width = 4000, height = 3000,
        latitude = null, longitude = null, place = null, placeCountry = null, favorite = false, permissions = null,
        mountType = null, ownerId = null, hasPreview = true, blurHash = null, livePhotoPeer = null,
        isLivePhotoVideo = false, caption = null,
    )

    private val memory = Memory(
        id = "trip-1",
        kind = MemoryKind.Trip(listOf("Lisbon", "Porto")),
        firstDay = LocalDate.of(2025, 6, 1),
        lastDay = LocalDate.of(2025, 6, 4),
        cover = 2,
        items = listOf(1, 2, 3),
    )

    private val state = SlideshowUiState(
        memory = memory,
        items = memory.items.map { item(it) },
        music = SlideshowMusic("Summer", File("music")),
        loaded = true,
    )

    private fun show(darkTheme: Boolean, slide: Int, controls: Boolean, closed: () -> Unit = {}) {
        // Frozen time: no cross-fade, no slow zoom, no automatic step.
        compose.mainClock.autoAdvance = false
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                MemorySlideshow(state, image, onClose = closed, initialSlide = slide, initialControls = controls)
            }
        }
        compose.mainClock.advanceTimeByFrame()
    }

    @Test
    fun titleCard() {
        show(darkTheme = false, slide = 0, controls = false)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    @Config(qualifiers = "+night")
    fun titleCardDark() {
        show(darkTheme = true, slide = 0, controls = false)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun photoWithControls() {
        show(darkTheme = false, slide = 2, controls = true)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    @Config(qualifiers = "+night")
    fun photoWithControlsDark() {
        show(darkTheme = true, slide = 2, controls = true)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun stepsPausesTurnsTheMusicOffAndCloses() {
        var closed = 0
        show(darkTheme = false, slide = 3, controls = true) { closed++ }
        compose.onNodeWithContentDescription("Next").performClick()
        // After the last photo: the title card again.
        compose.onNodeWithContentDescription("Pause").performClick()
        compose.mainClock.advanceTimeBy(MemorySlideshow.INTERVAL_MS * 2)
        compose.onNodeWithContentDescription("Play").assertExists()
        compose.onNodeWithContentDescription("Lisbon & Porto, Jun 1 – Jun 4, 2025").assertExists()
        compose.onNodeWithContentDescription("Turn music off").performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithContentDescription("Turn music on").assertExists()
        compose.onNodeWithContentDescription("Close slideshow").performClick()
        assertEquals(1, closed)
    }

    @Test
    fun playsByItselfAndStartsOver() {
        show(darkTheme = false, slide = 0, controls = false)
        compose.mainClock.advanceTimeBy(MemorySlideshow.INTERVAL_MS + FRAME_SLACK)
        compose.onNodeWithContentDescription("Photo 1 of 3").assertExists()
    }

    private companion object {
        const val FRAME_SLACK = 100L
    }
}
