/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.data.guest.GuestShow
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.feature.discover.places.PlaceCovers
import com.nextcloud.photos.feature.viewer.ViewerImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Guest Mode (SPEC §8): a memory's photos with "End Guest Mode", nothing else of the app. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class GuestModeScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val colors = listOf(Color(0xFF3E6D8E), Color(0xFFC9803B), Color(0xFF5B8C5A), Color(0xFF8E3E6D))

    private val covers = PlaceCovers { fileId, _, _, modifier ->
        Box(modifier.background(Brush.linearGradient(listOf(colors[(fileId % colors.size).toInt()], Color.White))))
    }

    private val image = ViewerImage { _, _, _, _ -> }

    private fun item(id: Long) = MediaItem(
        fileId = id, path = "/Photos/IMG_$id.jpg", name = "IMG_$id.jpg", mimeType = "image/jpeg",
        kind = MediaKind.IMAGE, size = 1, etag = "e$id", modifiedTime = 0, uploadTime = null, captureTime = 0,
        width = 4000, height = 3000, latitude = null, longitude = null, place = null, placeCountry = null,
        favorite = false, permissions = null, mountType = null, ownerId = null, hasPreview = true,
        blurHash = null, livePhotoPeer = null, isLivePhotoVideo = false, caption = null,
    )

    @Test
    fun memoryForAGuest() {
        val items = (1L..14L).map(::item)
        val show = GuestShow(
            account = "alice@cloud.example.com",
            kind = GuestShow.Kind.MEMORY,
            title = "Lisbon and Porto",
            subtitle = "1 – 9 June 2026",
            items = items.map { it.fileId },
            startedAt = 0,
        )
        compose.setContent {
            PhotosTheme { GuestModeScreen(GuestState(show, items, checked = true), covers, image, onEnd = {}) }
        }
        compose.onRoot().captureRoboImage()
    }
}
