/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.backup

import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.BackupMatch
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.model.ServerMediaFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The layers of duplicate protection (SPEC §7.18.4) one by one. */
class BackupMatcherTest {
    @Suppress("LongParameterList")
    private fun item(
        rowId: Long = 1,
        name: String = "IMG_20240501_123045.jpg",
        size: Long = SIZE,
        dateTaken: Long? = TAKEN * MILLIS,
        dateModified: Long = MODIFIED,
        video: Boolean = false,
        state: BackupState = BackupState.PENDING,
        hash: String? = null,
    ) = BackupLedgerItem(
        mediaStoreId = rowId,
        volume = "external_primary",
        relativePath = "DCIM/Camera/",
        displayName = name,
        mimeType = if (video) "video/mp4" else "image/jpeg",
        video = video,
        size = size,
        dateTaken = dateTaken,
        dateModified = dateModified,
        dateAdded = dateModified,
        generationAdded = null,
        generationModified = null,
        folder = "DCIM/Camera/",
        contentHash = hash,
        state = state,
        remotePath = "/InstantUpload/Camera/$name",
        firstSeen = 0,
        updatedAt = 0,
        rowId = rowId,
    )

    private fun file(
        name: String = "IMG_20240501_123045.jpg",
        size: Long = SIZE,
        lastModified: Long? = MODIFIED,
        original: Long? = null,
        folder: String = "/InstantUpload/Camera",
        id: Long = 10,
        mime: String = "image/jpeg",
    ) = ServerMediaFile(id, "$folder/$name", mime, size, "etag$id", lastModified, original)

    @Test
    fun layer1MatchesAnotherRowOnTheServerWithTheSameBytes() {
        val copy = item(rowId = 2, state = BackupState.UPLOADED, dateModified = MODIFIED + 99)
        assertEquals(copy, BackupMatcher.ownUpload(item(), listOf(copy)))

        val hashed = item(rowId = 3, state = BackupState.MATCHED, name = "other.jpg", hash = "AA")
        assertEquals(hashed, BackupMatcher.ownUpload(item(hash = "aa"), listOf(hashed)))
        assertNull("other bytes", BackupMatcher.ownUpload(item(hash = "bb"), listOf(hashed)))
        assertNull("other size", BackupMatcher.ownUpload(item(), listOf(copy.copy(size = SIZE + 1))))
        assertNull("not on the server", BackupMatcher.ownUpload(item(), listOf(copy.copy(state = BackupState.QUEUED))))
        assertNull("itself", BackupMatcher.ownUpload(item(rowId = 2), listOf(copy)))
        assertNull(
            "another photo with the same name",
            BackupMatcher.ownUpload(item(), listOf(copy.copy(dateTaken = null, dateModified = 1))),
        )
    }

    @Test
    fun knownPathMatchesTheNameWithTheSameSizeOrAFilesCopy() {
        val path = "/InstantUpload/Camera/IMG_20240501_123045.jpg"
        val same = file()
        assertEquals(same, BackupMatcher.inFolder(item(), path, listOf(file(name = "x.jpg"), same)))
        assertNull("other bytes there", BackupMatcher.inFolder(item(), path, listOf(file(size = SIZE + 1))))

        val renamed = file(name = "IMG_20240501_123045 (2).jpg", id = 11)
        val taken = file(size = SIZE + 1)
        assertEquals(renamed, BackupMatcher.inFolder(item(), path, listOf(taken, renamed)))
        assertNull(
            "a copy with another modification time is another photo",
            BackupMatcher.inFolder(item(), path, listOf(taken, renamed.copy(lastModified = MODIFIED + 60))),
        )
    }

    @Test
    fun layer4ExactTimeAndSizeIsAMatchWhereverTheFileIs() {
        val moved = file(name = "renamed.jpg", folder = "/Holiday")
        assertEquals(
            listOf(MatchProposal(moved, BackupMatch.SERVER_TIME_SIZE)),
            BackupMatcher.byTime(item(), listOf(moved)),
        )
        val byCapture = file(name = "x.jpg", lastModified = 1, original = TAKEN)
        assertEquals(BackupMatch.SERVER_TIME_SIZE, BackupMatcher.byTime(item(), listOf(byCapture)).single().by)
        val withinTolerance = file(lastModified = MODIFIED + 1)
        assertEquals(1, BackupMatcher.byTime(item(), listOf(withinTolerance)).size)
    }

    @Test
    fun layer4NeedsTheSameSizeKindAndRawness() {
        assertTrue(BackupMatcher.byTime(item(), listOf(file(size = SIZE + 1))).isEmpty())
        assertTrue(BackupMatcher.byTime(item(), listOf(file(mime = "video/mp4"))).isEmpty())
        assertTrue(BackupMatcher.byTime(item(), listOf(file(name = "IMG_20240501_123045.dng"))).isEmpty())
        assertTrue(BackupMatcher.byTime(item(), listOf(file(lastModified = MODIFIED + 2))).isEmpty())
    }

    @Test
    fun layer4ShiftedExifTimeNeedsTheName() {
        // The server read the EXIF local time (UTC+2) as UTC.
        val shifted = file(lastModified = 1, original = TAKEN + 2 * HOUR)
        assertEquals(BackupMatch.SERVER_TIME_NAME, BackupMatcher.byTime(item(), listOf(shifted)).single().by)
        assertTrue(BackupMatcher.byTime(item(), listOf(shifted.copy(path = "/a/IMG_9999.jpg"))).isEmpty())
        assertTrue(
            "more than 14 hours",
            BackupMatcher.byTime(item(), listOf(shifted.copy(originalDateTime = TAKEN + 15 * HOUR))).isEmpty(),
        )
        assertTrue(
            "not whole hours",
            BackupMatcher.byTime(item(), listOf(shifted.copy(originalDateTime = TAKEN + 2 * HOUR + 30))).isEmpty(),
        )
    }

    @Test
    fun exactMatchesComeFirst() {
        val shifted = file(id = 1, lastModified = 1, original = TAKEN + HOUR)
        val exact = file(id = 2, name = "y.jpg")
        assertEquals(
            listOf(BackupMatch.SERVER_TIME_SIZE, BackupMatch.SERVER_TIME_NAME),
            BackupMatcher.byTime(item(), listOf(shifted, exact)).map { it.by },
        )
    }

    @Test
    fun namesAgreeAsIos() {
        assertTrue(BackupMatcher.namesAgree("IMG_1234.JPG", "img_1234.jpg"))
        assertTrue(BackupMatcher.namesAgree("IMG_1234.jpg", "IMG_1234 (2).jpg"))
        assertTrue(BackupMatcher.namesAgree("PXL_20240501_123045123.jpg", "24-05-01 PXL 20240501 123045123.jpg"))
        assertFalse(BackupMatcher.namesAgree("IMG_123.jpg", "IMG_1234.jpg"))
        assertFalse(BackupMatcher.namesAgree("photo.jpg", "image.jpg"))
    }

    @Test
    fun searchSpanCoversBothTimesAndTheShift() {
        val span = BackupMatcher.searchSpan(item(dateTaken = (MODIFIED - 100) * MILLIS))
        assertTrue(MODIFIED - 100 - 14 * HOUR in span)
        assertTrue(MODIFIED + 14 * HOUR in span)
        assertFalse(MODIFIED + 15 * HOUR in span)
    }

    @Test
    fun layer5UsesTheFilesNamesWhenTheDestinationIsTaken() {
        val path = "/InstantUpload/Camera/IMG_20240501_123045.jpg"
        assertEquals(UploadDestination.Free(path), UploadDestination.of(item(), path, emptyList()))
        assertEquals(UploadDestination.Exists(file()), UploadDestination.of(item(), path, listOf(file())))
        val other = file(size = 1)
        val otherCopy = file(name = "IMG_20240501_123045 (2).jpg", size = 2)
        assertEquals(
            UploadDestination.Free("/InstantUpload/Camera/IMG_20240501_123045 (3).jpg"),
            UploadDestination.of(item(), path, listOf(other, otherCopy)),
        )
        val all = (
            listOf(other) +
                FilesNameCollision.copyPaths(path).map { file(name = it.substringAfterLast('/'), size = 1) }
            )
        assertEquals(UploadDestination.NoFreeName, UploadDestination.of(item(), path, all))
    }

    private companion object {
        const val SIZE = 123_456L
        const val MODIFIED = 1_714_566_645L
        const val TAKEN = 1_714_566_600L
        const val MILLIS = 1000L
        const val HOUR = 3600L
    }
}
