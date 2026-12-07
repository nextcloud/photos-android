/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderTest {
    @Test
    fun pathsAreNormalized() {
        assertEquals("/", FolderPaths.normalize(""))
        assertEquals("/", FolderPaths.normalize("/"))
        assertEquals("/Photos/2025", FolderPaths.normalize("Photos/2025/"))
    }

    @Test
    fun parentAndName() {
        assertNull(FolderPaths.parent("/"))
        assertEquals("/", FolderPaths.parent("/Photos"))
        assertEquals("/Photos", FolderPaths.parent("/Photos/2025/"))
        assertEquals("2025", FolderPaths.name("/Photos/2025"))
        assertEquals("", FolderPaths.name("/"))
    }

    @Test
    fun trailForTheBreadcrumb() {
        assertEquals(listOf("/"), FolderPaths.trail("/"))
        assertEquals(listOf("/", "/Photos", "/Photos/2025"), FolderPaths.trail("/Photos/2025"))
        assertEquals(listOf("/Shared", "/Shared/Lisbon"), FolderPaths.trail("/Shared/Lisbon", root = "/Shared"))
        assertEquals(listOf("/Other"), FolderPaths.trail("/Other", root = "/Shared"))
    }

    @Test
    fun permissionsDecideUploadAndShare() {
        val own = Folder(FolderView.FOLDERS, "/Photos", "Photos", permissions = "RGDNVCK")
        assertTrue(own.canUpload)
        assertTrue(own.canShare)
        val readOnly = Folder(FolderView.SHARED, "/Lisbon", "Lisbon", mountType = "shared", permissions = "SGD")
        assertTrue(readOnly.isSharedWithUser)
        assertFalse(readOnly.canUpload)
        assertFalse(readOnly.canShare)
        val group = Folder(FolderView.SHARED, "/Team", "Team", mountType = "group", permissions = "RGDNVCK")
        assertTrue(group.isGroupFolder)
        assertTrue(group.canShare)
        assertFalse(Folder(FolderView.FOLDERS, "/", "").canShare)
        assertTrue(Folder(FolderView.FOLDERS, "/x", "x").canUpload)
    }
}
