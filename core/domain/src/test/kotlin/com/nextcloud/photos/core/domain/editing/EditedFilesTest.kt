/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules of "Apply edits to the file" and "Save as Copy" (docs/EDIT-FORMAT.md §6, iOS `FileVersions`). */
class EditedFilesTest {
    @Test
    fun theOriginalsNameIsTheIosOne() {
        assertEquals("Original (Nextcloud Photos)", EditedFiles.ORIGINAL_LABEL)
        assertTrue(EditedFiles.isOriginal("Original (Nextcloud Photos)"))
        assertTrue(EditedFiles.isOriginal("Original (Nextcloud Photos): Holiday"))
        assertFalse(EditedFiles.isOriginal("Holiday"))
        assertFalse(EditedFiles.isOriginal(null))
        // A name the user gave the current version stays inside ours.
        assertEquals("Original (Nextcloud Photos): Holiday", EditedFiles.originalLabel("Holiday"))
        assertEquals("Original (Nextcloud Photos)", EditedFiles.originalLabel(null))
    }

    @Test
    fun onlyJpegsAreWrittenBack() {
        assertTrue(EditedFiles.canRewrite("IMG_1.JPG"))
        assertTrue(EditedFiles.canRewrite("a.jpeg"))
        assertFalse(EditedFiles.canRewrite("IMG_1.HEIC"))
        assertFalse(EditedFiles.canRewrite("raw.dng"))
        assertFalse(EditedFiles.canRewrite("noextension"))
    }

    @Test
    fun copiesAreNamedAsOnIos() {
        assertEquals("IMG_1 (edited).jpg", EditedFiles.copyName("IMG_1.HEIC"))
        assertEquals("IMG_1 (edited 2).jpg", EditedFiles.copyName("IMG_1.JPG", 2))
        assertEquals("photo (edited).jpg", EditedFiles.copyName("photo"))
    }

    @Test
    fun writePermission() {
        assertTrue(EditedFiles.canWrite("RGDNVW"))
        assertTrue(EditedFiles.canWrite(null))
        assertFalse(EditedFiles.canWrite("RGS"))
    }

    /** A copy goes next to the photo, else (shared with the user) into the user's own upload folder. */
    @Test
    fun copyFolders() {
        assertEquals(listOf("/Photos/2026", "/Photos"), EditedFiles.copyFolders("/Photos/2026/a.jpg", true, "/Photos/"))
        assertEquals(listOf("/Photos"), EditedFiles.copyFolders("/Photos/a.jpg", true, "/Photos"))
        assertEquals(
            listOf("/Uploads"),
            EditedFiles.copyFolders("dav:/photos/me/sharedalbums/Trip (bob)/1-a.jpg", false, "/Uploads"),
        )
    }
}
