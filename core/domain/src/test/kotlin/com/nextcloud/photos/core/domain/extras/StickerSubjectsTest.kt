/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.extras

import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which subjects make a sticker and a person's pack (SPEC §8, as photos-apple `StickerSubjectsTests`). */
class StickerSubjectsTest {
    private fun rect(x: Double, y: Double, width: Double, height: Double) = CollageRect(x, y, width, height)

    @Test
    fun withoutAFaceEverySubjectButSpecksIsLifted() {
        val subjects = listOf(
            StickerSubject(1, rect(0.1, 0.1, 0.4, 0.8), 0.2),
            StickerSubject(2, rect(0.6, 0.5, 0.3, 0.4), 0.08),
            StickerSubject(3, rect(0.9, 0.9, 0.02, 0.02), 0.0004),
        )
        assertEquals(listOf(1, 2), StickerSubjects.choose(subjects))
        assertEquals(listOf(3), StickerSubjects.choose(listOf(subjects[2])))
        assertEquals(emptyList<Int>(), StickerSubjects.choose(emptyList()))
    }

    @Test
    fun withAFaceOnlyThatPersonIsLifted() {
        val subjects = listOf(
            StickerSubject(1, rect(0.0, 0.1, 0.4, 0.9), 0.2),
            StickerSubject(2, rect(0.5, 0.1, 0.4, 0.9), 0.25),
        )
        assertEquals(listOf(1), StickerSubjects.choose(subjects, rect(0.1, 0.15, 0.1, 0.1)))
        assertEquals(listOf(2), StickerSubjects.choose(subjects, rect(0.6, 0.15, 0.1, 0.1)))
        // The face's centre is outside every subject but it overlaps one.
        assertEquals(listOf(1), StickerSubjects.choose(subjects, rect(0.35, 0.05, 0.1, 0.1)))
        // Nobody there.
        assertEquals(emptyList<Int>(), StickerSubjects.choose(subjects, rect(0.42, 0.0, 0.05, 0.05)))
    }

    @Test
    fun packPhotosNeedALargeEnoughFaceAndSpreadOverTime() {
        val items = (1L..30L).map { id ->
            MediaItem(
                fileId = id, path = "/p$id.jpg", name = "p$id.jpg", mimeType = "image/jpeg", kind = MediaKind.IMAGE,
                size = 1, etag = "e", modifiedTime = 0, uploadTime = null, captureTime = 1_577_836_800L + id * 86_400,
                width = 4000, height = 3000, latitude = null, longitude = null, place = null, placeCountry = null,
                favorite = id == 5L, permissions = null, mountType = null, ownerId = null, hasPreview = true,
                blurHash = null, livePhotoPeer = null, isLivePhotoVideo = false, caption = null,
            )
        }
        val faces = (1L..30L).associateWith { id -> rect(0.3, 0.2, if (id % 3 == 0L) 0.02 else 0.1 + id / 1000.0, 0.1) }
        val pack = StickerSubjects.packPhotos(items, faces, count = 8)
        assertEquals(8, pack.size)
        assertTrue(5L in pack)
        assertFalse(pack.any { it % 3 == 0L })
        // Larger faces first.
        val widths = pack.map { faces.getValue(it).width }
        assertEquals(widths.sortedDescending(), widths)
    }
}
