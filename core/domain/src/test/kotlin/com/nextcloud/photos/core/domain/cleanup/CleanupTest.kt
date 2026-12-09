/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.cleanup

import com.nextcloud.photos.core.domain.cleanup.Cleanup.Category
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@Suppress("LongParameterList")
internal fun file(
    id: Long,
    name: String,
    mime: String = "image/png",
    size: Long = 1000,
    width: Int? = null,
    height: Int? = null,
    latitude: Double? = null,
    longitude: Double? = null,
    permissions: String? = "RGDNVW",
    livePhotoVideo: Boolean = false,
    folder: String = "/Pictures",
    captureTime: Long = 0,
    uploadTime: Long? = null,
    favorite: Boolean = false,
    mountType: String? = "",
) = MediaItem(
    fileId = id,
    path = "$folder/$name",
    name = name,
    mimeType = mime,
    kind = if (mime.lowercase().startsWith("video/")) MediaKind.VIDEO else MediaKind.IMAGE,
    size = size,
    etag = "e$id",
    modifiedTime = 0,
    uploadTime = uploadTime,
    captureTime = captureTime,
    width = width,
    height = height,
    latitude = latitude,
    longitude = longitude,
    place = null,
    placeCountry = null,
    favorite = favorite,
    permissions = permissions,
    mountType = mountType,
    ownerId = null,
    hasPreview = true,
    blurHash = null,
    livePhotoPeer = null,
    isLivePhotoVideo = livePhotoVideo,
    caption = null,
)

/** The cases of iOS `CleanupTests`, so both apps offer the same files. */
class CleanupTest {
    /** The bug iOS had: every PNG was offered for deletion as a "screenshot". */
    @Test
    fun aPngAloneIsNotAScreenshot() {
        assertFalse(Cleanup.isScreenshot(file(1, "logo.png")))
        assertFalse(Cleanup.isScreenshot(file(2, "scan-contract.png", width = 2480, height = 3508)))
        assertFalse(Cleanup.isScreenshot(file(3, "drawing.PNG", width = 1024, height = 1024)))
        assertFalse(Cleanup.isScreenshot(file(4, "IMG_0001.PNG"))) // no dimensions known: not enough evidence
        val pngs = listOf(file(1, "logo.png"), file(2, "diagram.png", width = 800, height = 600))
        assertTrue(Cleanup.candidates(pngs).isEmpty())
    }

    @Test
    fun screenshotNames() {
        listOf(
            "Screenshot 2026-11-23 at 10.00.00.png", "Screen Shot 2019-03-01 at 09.12.44.png",
            "Screenshot_20240101-120000.jpg", "screen-shot.webp", "Bildschirmfoto 2026-01-02 um 08.00.00.png",
            "Capture d’écran 2025-05-05.png", "Capture d'écran.png", "Capture d’écran 2025.png",
            "Captura de pantalla 2024-02-02.png", "Schermafbeelding 2023-03-03.png",
        ).forEach { name ->
            val mime = if (name.endsWith("jpg")) "image/jpeg" else "image/png"
            assertTrue(name, Cleanup.isScreenshot(file(1, name, mime = mime)))
        }
    }

    @Test
    fun namesThatAreNotScreenshots() {
        listOf("screenplay shots.png", "sunscreen.png", "Screens of the shop.png", "IMG_1234.PNG", "holiday.jpg")
            .forEach { assertFalse(it, Cleanup.isScreenshot(file(1, it))) }
    }

    /** Android keeps screenshots in a `Screenshots` folder (`DCIM/Screenshots`), uploaded with that name. */
    @Test
    fun androidScreenshotFolder() {
        assertTrue(Cleanup.isScreenshot(file(1, "IMG_20240101.jpg", "image/jpeg", folder = "/Camera/Screenshots")))
        assertTrue(Cleanup.isScreenshot(file(2, "a.png", folder = "/InstantUpload/screenshots")))
        assertFalse(Cleanup.isScreenshot(file(3, "a.jpg", "image/jpeg", folder = "/Screenshots/2024")))
        assertTrue(Cleanup.isScreenRecording(file(4, "VID_1.mp4", "video/mp4", folder = "/DCIM/Screen recordings")))
        assertFalse(Cleanup.isScreenshot(file(5, "a.mp4", "video/mp4", folder = "/DCIM/Screenshots")))
    }

    @Test
    fun phoneScreenSizedPngIsAScreenshotInEitherOrientation() {
        assertTrue(Cleanup.isScreenshot(file(1, "IMG_0042.PNG", width = 1170, height = 2532)))
        assertTrue(Cleanup.isScreenshot(file(2, "IMG_0043.PNG", width = 2532, height = 1170)))
        assertTrue(Cleanup.isScreenshot(file(3, "IMG_0044.png", mime = "IMAGE/PNG", width = 1080, height = 2400)))
        // One pixel off, or a camera-like size: not a screenshot.
        assertFalse(Cleanup.isScreenshot(file(4, "IMG_0045.PNG", width = 1170, height = 2531)))
        assertFalse(Cleanup.isScreenshot(file(5, "IMG_0046.PNG", width = 4032, height = 3024)))
    }

    @Test
    fun screenSizedPictureIsNotAScreenshotWhenItIsNotAPngOrHasALocation() {
        assertFalse(Cleanup.isScreenshot(file(1, "IMG_0042.JPG", mime = "image/jpeg", width = 1170, height = 2532)))
        assertFalse(Cleanup.isScreenshot(file(2, "IMG_0042.HEIC", mime = "image/heic", width = 1080, height = 1920)))
        assertFalse(
            Cleanup.isScreenshot(
                file(3, "IMG_0042.PNG", width = 1170, height = 2532, latitude = 48.1, longitude = 11.5),
            ),
        )
    }

    @Test
    fun videosAreNeverScreenshotsAndImagesNeverRecordings() {
        assertFalse(Cleanup.isScreenshot(file(1, "Screenshot.mp4", mime = "video/mp4")))
        assertFalse(Cleanup.isScreenRecording(file(2, "Screen Recording.png")))
        assertFalse(Cleanup.isLargeVideo(file(3, "huge.png", size = 500L * 1024 * 1024)))
    }

    @Test
    fun screenRecordingNames() {
        listOf(
            "Screen Recording 2026-11-23 at 10.00.00.mov",
            "ScreenRecording_11-23-2026.mp4",
            "Screen_Recording_20240101.mp4",
            "screencast-2024.webm",
            "Bildschirmaufnahme 2026-01-02.mov",
            "Enregistrement de l’écran 2025.mov",
            "Grabación de pantalla 2024.mov",
            "Schermopname 2023.mov",
        ).forEach { assertTrue(it, Cleanup.isScreenRecording(file(1, it, mime = "video/mp4"))) }
    }

    @Test
    fun largeVideoThresholdIsExclusive() {
        assertFalse(Cleanup.isLargeVideo(file(1, "a.mp4", mime = "video/mp4", size = Cleanup.LARGE_VIDEO_SIZE)))
        assertTrue(Cleanup.isLargeVideo(file(2, "b.mp4", mime = "video/mp4", size = Cleanup.LARGE_VIDEO_SIZE + 1)))
    }

    @Test
    fun candidatesAreInOneCategoryAtMostSortedBySizeAndDeletable() {
        val big = Cleanup.LARGE_VIDEO_SIZE + 10
        val items = listOf(
            file(1, "Screenshot small.png", size = 10), file(2, "Screenshot big.png", size = 30),
            // large, but listed once as a recording
            file(3, "Screen Recording.mov", mime = "video/quicktime", size = big),
            file(4, "film.mp4", mime = "video/mp4", size = big), file(5, "clip.mp4", mime = "video/mp4", size = 5),
            file(6, "Screenshot shared.png", size = 99, permissions = "RG"), // no delete permission
            file(7, "photo.png", size = 999),
            file(8, "live.mov", mime = "video/quicktime", size = big, livePhotoVideo = true),
            // another user's photo in a shared album (SH-3)
            file(9, "Screenshot theirs.png", folder = "dav:/photos/alice/sharedalbums/Trip"),
        )
        val result = Cleanup.candidates(items)
        assertEquals(
            listOf(Category.SCREENSHOTS, Category.SCREEN_RECORDINGS, Category.LARGE_VIDEOS),
            result.map { it.category },
        )
        assertEquals(listOf(2L, 1L), result[0].items.map { it.fileId })
        assertEquals(40L, result[0].totalBytes)
        assertEquals(listOf(3L), result[1].items.map { it.fileId })
        assertEquals(listOf(4L), result[2].items.map { it.fileId })
    }
}
