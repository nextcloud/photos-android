/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.libraryimport

import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.ServerMediaFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Whether an export's photo is on the server already (as iOS `ImportMatcherTests`). */
class ImportMatcherTest {
    @Suppress("LongParameterList")
    private fun item(
        name: String,
        size: Long,
        at: Long,
        source: ImportSourceKind,
        time: TimeSource = TimeSource.CAPTURE,
        width: Int? = null,
        height: Int? = null,
    ) = ImportItem(
        ExportFile(name, size),
        name,
        size,
        MediaKind.IMAGE,
        source,
        ImportMetadata(takenAt = at, timeSource = time, originalWidth = width, originalHeight = height),
    )

    private fun candidate(name: String, size: Long, at: Long, width: Int? = null, height: Int? = null, id: Long = 1) =
        ServerMediaFile(
            fileId = id,
            path = "/Photos/$name",
            mimeType = "image/jpeg",
            size = size,
            lastModified = at,
            originalDateTime = at,
            width = width,
            height = height,
        )

    private fun match(item: ImportItem, candidates: List<ServerMediaFile>) =
        ImportMatcher.match(item, candidates, listOf(item))?.second

    @Test
    fun applesMinutesFindTheServersSeconds() {
        val apple =
            item("IMG_0001.HEIC", 1000, 1_732_005_060, ImportSourceKind.ICLOUD_PHOTOS, TimeSource.CAPTURE_MINUTE)
        assertEquals(
            "same name, same minute",
            ImportMatcher.Rule.SAME_MINUTE,
            match(apple, listOf(candidate("IMG_0001.HEIC", 999, 1_732_005_102))),
        )
        assertEquals(
            "same size",
            ImportMatcher.Rule.SAME_MINUTE,
            match(apple, listOf(candidate("24-11-19 08-31-42.heic", 1000, 1_732_005_102))),
        )
        assertNull(match(apple, listOf(candidate("IMG_0002.HEIC", 5, 1_732_005_102))))
        assertEquals(
            "read without offset",
            ImportMatcher.Rule.SAME_MINUTE,
            match(apple, listOf(candidate("IMG_0001.HEIC", 5, 1_732_005_102 + 3600))),
        )
        assertNull(match(apple, listOf(candidate("IMG_0001.HEIC", 5, 1_732_005_102 + 120))))
    }

    @Test
    fun theSameNameAndSizeIsTheSameFile() {
        val google = item("IMG_0001.jpg", 1000, 1_600_000_000, ImportSourceKind.GOOGLE_PHOTOS)
        assertEquals(
            ImportMatcher.Rule.NAME_AND_SIZE,
            match(google, listOf(candidate("IMG_0001 (2).jpg", 1000, 1_600_000_005))),
        )
        assertEquals(
            ImportMatcher.Rule.BACKUP_RULES,
            match(google, listOf(candidate("IMG_0001.jpg", 1000, 1_600_000_000))),
        )
        assertEquals(
            "EXIF read without its offset, the name agrees",
            ImportMatcher.Rule.BACKUP_RULES,
            match(google, listOf(candidate("IMG_0001.jpg", 5, 1_600_000_000 + 7200))),
        )
    }

    @Test
    fun reducedCopiesAreFoundByTheirCaptureSecondAlone() {
        val facebook =
            item("412_10160_n.jpg", 90_000, 1_693_560_000, ImportSourceKind.FACEBOOK, width = 4032, height = 3024)
        val original = candidate("IMG_4711.HEIC", 2_400_000, 1_693_560_000, width = 3024, height = 4032)
        assertEquals(ImportMatcher.Rule.REDUCED_COPY, match(facebook, listOf(original)))
        assertNull(
            "a burst",
            match(facebook, listOf(original, candidate("IMG_4712.HEIC", 2_500_000, 1_693_560_000, id = 2))),
        )
        assertNull(match(facebook, listOf(candidate("IMG_4711.HEIC", 1, 1_693_560_000, width = 1920, height = 1080))))
        val posted = facebook.copy(metadata = facebook.metadata.copy(timeSource = TimeSource.POSTED))
        assertNull("a posting time says nothing about the photo", match(posted, listOf(original)))
        val google = item("IMG_9.jpg", 90_000, 1_693_560_000, ImportSourceKind.GOOGLE_PHOTOS)
        assertNull("only for services that keep reduced copies", match(google, listOf(original)))
    }

    @Test
    fun windowsCoverADayOfCaptureTimes() {
        val items = (0 until 5).map {
            item("IMG_$it.jpg", 10, 1_600_000_000L + it * 30_000, ImportSourceKind.GOOGLE_PHOTOS)
        }
        val posted = item("x.jpg", 1, 1_600_000_000, ImportSourceKind.FACEBOOK, TimeSource.POSTED)
        val windows = ImportMatcher.windows(items + posted)
        assertEquals(listOf(3, 2, 1), windows.map { it.size })
        assertEquals(1_599_999_998L..1_600_060_002L, ImportMatcher.searchSpan(windows.first()))
        assertNull(ImportMatcher.searchSpan(windows.last()))
    }
}
