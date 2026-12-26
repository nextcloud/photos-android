/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.stacks

import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TimelineEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StacksTest {
    private fun entry(id: Long, path: String, mime: String = "image/jpeg", kind: MediaKind = MediaKind.IMAGE) =
        TimelineEntry(id, 1000 - id, kind, mime, "e", null, null, false, false, null, path = path)

    @Test
    fun shotNames() {
        assertEquals("img_1234", Stacks.shotName("IMG_1234.HEIC"))
        assertEquals("img_1234", Stacks.shotName("IMG_E1234.JPG"))
        assertEquals("holiday", Stacks.shotName("Holiday (edited).jpg"))
        assertEquals("holiday", Stacks.shotName("holiday-edited.png"))
        assertEquals("holiday", Stacks.shotName("holiday_bearbeitet~2.jpg"))
        assertEquals("dsc_0001", Stacks.shotName("DSC_0001.NEF"))
        // Decomposed accents (as macOS names files) are composed first.
        assertEquals("vacances", Stacks.shotName("Vacances-modifie\u0301.jpg"))
        assertEquals("été", Stacks.shotName("E\u0301te\u0301 (edited)~3.jpg"))
        assertEquals("img_7 copy", Stacks.shotName("IMG_7 copy.jpg"))
    }

    @Test
    fun burstKeys() {
        assertEquals("img_20240101_120000", Stacks.burstKey("IMG_20240101_120000_BURST001_COVER.jpg"))
        assertEquals("img_20240101_120000", Stacks.burstKey("IMG_20240101_120000_BURST002.jpg"))
        assertNull(Stacks.burstKey("IMG_20240101_120000.jpg"))
    }

    @Test
    fun rawAndJpegStackWithTheRawLeading() {
        val stacked = Stacks.build(
            listOf(entry(1, "/Photos/DSC_0001.JPG"), entry(2, "/Photos/DSC_0001.NEF", "image/x-nikon-nef")),
        )
        assertEquals(1, stacked.size)
        assertEquals(2L, stacked[0].fileId)
        assertEquals(listOf(1L), stacked[0].stackMembers)
    }

    @Test
    fun originalLeadsItsEditsAndOtherFoldersStaySeparate() {
        val stacked = Stacks.build(
            listOf(
                entry(1, "/Photos/IMG_E0005.JPG"),
                entry(2, "/Photos/IMG_0005.HEIC", "image/heic"),
                entry(3, "/Photos/Other/IMG_0005.HEIC", "image/heic"),
                entry(4, "/Photos/IMG_0006.HEIC", "image/heic"),
            ),
        )
        assertEquals(listOf(2L, 3L, 4L), stacked.map { it.fileId })
        assertEquals(listOf(1L), stacked[0].stackMembers)
        assertEquals(listOf(2L, 1L), stacked[0].allFileIds)
    }

    @Test
    fun cameraBurstWithCoverLeading() {
        val stacked = Stacks.build(
            listOf(
                entry(1, "/DCIM/IMG_20240101_120000_BURST003.jpg"),
                entry(2, "/DCIM/IMG_20240101_120000_BURST002.jpg"),
                entry(3, "/DCIM/IMG_20240101_120000_BURST001_COVER.jpg"),
                entry(4, "/DCIM/IMG_20240101_120005.jpg"),
            ),
        )
        assertEquals(listOf(3L, 4L), stacked.map { it.fileId })
        assertEquals(listOf(1L, 2L), stacked[0].stackMembers)
    }
}
