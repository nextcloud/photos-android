/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.PhotoExif
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.TimeZone

/** The info pane beside the photo on an expanded window (SPEC §6.1, §7.4). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w1280dp-h800dp-mdpi")
class InfoPaneScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val zone = TimeZone.getDefault()

    @Before
    fun fixedZone() = TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))

    @After
    fun restoreZone() = TimeZone.setDefault(zone)

    private val item = MediaItem(
        fileId = 1, path = "/Photos/Frog.jpg", name = "Frog.jpg", mimeType = "image/jpeg", kind = MediaKind.IMAGE,
        size = 457_744, etag = "e", modifiedTime = 0, uploadTime = null, captureTime = 1_341_065_715, width = 1600,
        height = 1067, latitude = null, longitude = null, place = "Lyon", placeCountry = "France", favorite = false,
        permissions = null, mountType = null, ownerId = null, hasPreview = true, blurHash = null, livePhotoPeer = null,
        isLivePhotoVideo = false, caption = null,
    )

    private val exif = PhotoExif(camera = "Canon EOS 5D Mark III", fNumber = 5.6, exposureTime = 0.002, iso = 800)

    private var closed = 0

    private fun show(dark: Boolean) {
        compose.setContent {
            PhotosTheme(darkTheme = dark) {
                ViewerInfoLayout(pane = { InfoPane(item, ExifState.Loaded(exif), onClose = { closed++ }) }) {
                    // Stands in for the photo on the viewer's black.
                    Box(Modifier.fillMaxSize().background(Color.Black)) {
                        Box(Modifier.fillMaxSize().padding(horizontal = 120.dp, vertical = 160.dp).background(PHOTO))
                    }
                }
            }
        }
    }

    @Test
    fun widePane() {
        show(dark = false)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun widePaneDark() {
        show(dark = true)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun closeButtonClosesThePane() {
        show(dark = false)
        compose.onNodeWithContentDescription("Close info").performClick()
        assertEquals(1, closed)
    }

    private companion object {
        val PHOTO = Color(0xFF4A7A3C)
    }
}
