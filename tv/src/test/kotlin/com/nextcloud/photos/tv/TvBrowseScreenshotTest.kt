/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.MemoryKind
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.testing.checkTvAccessibility
import com.nextcloud.photos.tv.browse.TvCollection
import com.nextcloud.photos.tv.browse.TvGridScreen
import com.nextcloud.photos.tv.browse.TvViewer
import com.nextcloud.photos.tv.home.TvTarget
import com.nextcloud.photos.tv.images.LocalTvImages
import com.nextcloud.photos.tv.images.TvImages
import com.nextcloud.photos.tv.ui.TvTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.ZoneOffset

/** A memory's grid and the viewer with its info (SPEC §9, iOS TV-3, TV-4). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-w960dp-h540dp-land-television-xhdpi")
@OptIn(ExperimentalTestApi::class)
class TvBrowseScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val colors = listOf(
        Color(0xFF1E88E5) to Color(0xFFFFC107),
        Color(0xFF43A047) to Color(0xFF00ACC1),
        Color(0xFFE53935) to Color(0xFF8E24AA),
        Color(0xFFFB8C00) to Color(0xFF3949AB),
    )

    private val images = TvImages { fileId, _, _, _, _, modifier ->
        val (start, end) = colors[(fileId % colors.size).toInt()]
        Box(modifier.background(Brush.linearGradient(listOf(start, end))))
    }

    private val day = LocalDate.of(2023, 12, 10)

    private fun entry(id: Long, video: Boolean = false) = TimelineEntry(
        fileId = id,
        captureTime = day.atTime(9, id.toInt()).toEpochSecond(ZoneOffset.UTC),
        kind = if (video) MediaKind.VIDEO else MediaKind.IMAGE,
        mimeType = if (video) "video/mp4" else "image/jpeg",
        etag = "e$id",
        width = 4000,
        height = 3000,
        favorite = id == 2L,
        isLivePhoto = false,
        blurHash = null,
        path = "Photos/IMG_$id.jpg",
        durationMs = if (video) 12_000 else null,
        captureOffset = 0,
    )

    private val photos = (1L..9L).map { entry(it, video = it == 4L) }

    private val memory = TvCollection(
        target = TvTarget.Memory("y3"),
        memory = Memory("y3", MemoryKind.YearsAgo(3), day, day, 1, photos.map { it.fileId }),
        photos = photos,
        loaded = true,
    )

    private fun show(content: @Composable () -> Unit) {
        compose.setContent { TvTheme { CompositionLocalProvider(LocalTvImages provides images) { content() } } }
    }

    @Test
    fun memoryGrid() {
        show { TvGridScreen(memory, onOpen = {}) }
        compose.onNodeWithText("3 years ago").assertExists()
        compose.onNodeWithText("Dec 10, 2023").assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkTvAccessibility()
    }

    @Test
    fun viewerStepsAndShowsInfo() {
        val details = MediaItem(
            fileId = 3, path = "Photos/IMG_3.jpg", name = "IMG_3.jpg", mimeType = "image/jpeg",
            kind = MediaKind.IMAGE, size = 1, etag = "e3", modifiedTime = 0, uploadTime = null, captureTime = 0,
            width = null, height = null, latitude = null, longitude = null, place = "Lisbon", placeCountry = null,
            favorite = false, permissions = null, mountType = null, ownerId = null, hasPreview = true,
            blurHash = null, livePhotoPeer = null, isLivePhotoVideo = false, caption = "Sunset at the river",
        )
        var played: Long? = null
        show { TvViewer(photos, startFileId = 2, details = { details }, onPlayVideo = { played = it.fileId }) }
        compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        compose.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        compose.onNodeWithText("3 of 9").assertExists()
        compose.onNodeWithText("Lisbon").assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkTvAccessibility()
        // The next one is a video: the centre button plays it.
        compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        assertEquals(4L, played)
    }
}
