/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.PhotoExif
import com.nextcloud.photos.core.model.Tag
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.TimeZone

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class InfoScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val zone = TimeZone.getDefault()

    /** Without the camera's offset the date is shown in the device's zone; the same on every machine. */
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

    private val exif = PhotoExif(
        camera = "Canon EOS 5D Mark III",
        lens = "EF70-200mm f/2.8L IS II USM",
        focalLength = 280.0,
        fNumber = 5.6,
        exposureTime = 0.002,
        iso = 8000,
        flashFired = false,
        offset = "+02:00",
    )

    @Test
    fun withCameraDetails() {
        compose.setContent { PhotosTheme { Surface { InfoContent(item, ExifState.Loaded(exif)) } } }
        compose.onNodeWithText("280 mm · ƒ/5.6 · 1/500 s · ISO 8000").assertExists()
        compose.onNodeWithText("2012", substring = true).assertExists()
        compose.onNodeWithText("(UTC+02:00)", substring = true).assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    private val tags = listOf(Tag(1, "Beach"), Tag(2, "Dog", userAssignable = false), Tag(3, "Lyon 2012"))

    private fun captureTags(tags: InfoTags, darkTheme: Boolean = false) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) { Surface { InfoContent(item, ExifState.Failed, tags = tags) } }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    // Tall enough for the tags under the file's rows.
    @Test
    @Config(qualifiers = "w411dp-h1100dp-xxhdpi")
    fun withTags() = captureTags(InfoTags(tags, onEdit = {}))

    @Test
    @Config(qualifiers = "w411dp-h1100dp-night-xxhdpi")
    fun withTagsDark() = captureTags(InfoTags(tags, onEdit = {}), darkTheme = true)

    @Test
    @Config(qualifiers = "w411dp-h1100dp-xxhdpi")
    fun withoutTagsEditable() {
        captureTags(InfoTags(emptyList(), onEdit = {}))
        compose.onNodeWithText("Add tags").assertExists()
    }

    @Test
    fun loading() {
        // The indeterminate progress bar animates; a stopped clock keeps the screenshot stable.
        compose.mainClock.autoAdvance = false
        compose.setContent { PhotosTheme { Surface { InfoContent(item, ExifState.Loading) } } }
        compose.mainClock.advanceTimeBy(FRAME_MS)
        compose.onNodeWithText("Camera").assertDoesNotExist()
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    private companion object {
        const val FRAME_MS = 16L
    }
}
