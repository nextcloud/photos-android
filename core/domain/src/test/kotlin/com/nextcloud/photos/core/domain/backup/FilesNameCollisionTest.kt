/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Files app's own test vectors (`UploadFileCheckerTest.findAvailableRemotePath…`) and the copies it makes. */
class FilesNameCollisionTest {
    private fun available(path: String, vararg taken: String) =
        FilesNameCollision.availablePath(path) { it == path || it in taken }

    @Test
    fun addsTheSuffixBeforeTheExtension() {
        assertEquals("/dir/photo (2).jpg", available("/dir/photo.jpg"))
    }

    @Test
    fun skipsTakenCandidates() {
        assertEquals("/dir/photo (3).jpg", available("/dir/photo.jpg", "/dir/photo (2).jpg"))
    }

    @Test
    fun ignoresDotsInParentFolderNames() {
        assertEquals("/my.folder/file (2)", available("/my.folder/file"))
    }

    @Test
    fun keepsHiddenFileNamesIntact() {
        assertEquals("/dir/.hidden (2)", available("/dir/.hidden"))
    }

    @Test
    fun aFreePathStaysAndAllTakenGivesUp() {
        assertEquals("/dir/photo.jpg", FilesNameCollision.availablePath("/dir/photo.jpg") { false })
        assertNull(FilesNameCollision.availablePath("/dir/photo.jpg") { true })
        assertEquals(
            FilesNameCollision.LAST_COPY - FilesNameCollision.FIRST_COPY + 1,
            FilesNameCollision.copyPaths("/a.jpg").count(),
        )
    }

    @Test
    fun recognisesCopies() {
        assertTrue(FilesNameCollision.isCopyOf("IMG_1 (2).jpg", "IMG_1.jpg"))
        assertTrue(FilesNameCollision.isCopyOf("IMG_1 (100).jpg", "IMG_1.jpg"))
        assertTrue(FilesNameCollision.isCopyOf("file (3)", "file"))
        assertTrue(FilesNameCollision.isCopyOf("a.b (2).jpg", "a.b.jpg"))
        assertFalse(FilesNameCollision.isCopyOf("IMG_1 (1).jpg", "IMG_1.jpg"))
        assertFalse(FilesNameCollision.isCopyOf("IMG_1 (101).jpg", "IMG_1.jpg"))
        assertFalse(FilesNameCollision.isCopyOf("IMG_1 (02).jpg", "IMG_1.jpg"))
        assertFalse(FilesNameCollision.isCopyOf("IMG_1 (x).jpg", "IMG_1.jpg"))
        assertFalse(FilesNameCollision.isCopyOf("IMG_1.jpg", "IMG_1.jpg"))
        assertFalse(FilesNameCollision.isCopyOf("IMG_1 (2).png", "IMG_1.jpg"))
        assertFalse(FilesNameCollision.isCopyOf("IMG_12 (2).jpg", "IMG_1.jpg"))
    }
}
