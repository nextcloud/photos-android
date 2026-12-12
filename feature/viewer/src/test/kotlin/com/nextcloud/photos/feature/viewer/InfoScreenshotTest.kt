/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.FaceBox
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.PhotoExif
import com.nextcloud.photos.core.model.PhotoFace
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

    private val faces = listOf(
        PhotoFace(1, "Anna", FaceBox(0.1, 0.2, 0.15, 0.2)),
        PhotoFace(7, null, FaceBox(0.4, 0.3, 0.1, 0.15)),
        PhotoFace(2, "Bob with a long name", FaceBox(0.7, 0.2, 0.1, 0.15)),
    )

    /** Stand-in faces: a coloured disc per face. */
    private val faceImages = FaceImage { _, box, modifier ->
        Box(modifier.background(if (box.x < 0.5) Color(0xFFC9803B) else Color(0xFF3E6D8E)))
    }

    private fun capturePeople(darkTheme: Boolean) {
        compose.setContent {
            CompositionLocalProvider(LocalFaceImage provides faceImages) {
                PhotosTheme(darkTheme = darkTheme) {
                    Surface { InfoContent(item, ExifState.Failed, tags = InfoTags(tags), faces = faces) }
                }
            }
        }
        compose.onNodeWithContentDescription("Unnamed person").assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    /** The people Recognize found in the photo, above its tags (as iOS). */
    @Test
    @Config(qualifiers = "w411dp-h1100dp-xxhdpi")
    fun withPeople() = capturePeople(darkTheme = false)

    @Test
    @Config(qualifiers = "w411dp-h1100dp-night-xxhdpi")
    fun withPeopleDark() = capturePeople(darkTheme = true)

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
