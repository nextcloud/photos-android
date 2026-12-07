/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchivePathsTest {
    @Test
    fun archivingMirrorsTheTreeBelowTheArchiveFolder() {
        assertEquals("/.archive/Photos/2026/a b.jpg", ArchivePaths.archived("/Photos/2026/a b.jpg"))
        assertEquals("/.archive/a.jpg", ArchivePaths.archived("/a.jpg"))
        // Archived already: stays.
        assertEquals("/.archive/Photos/a.jpg", ArchivePaths.archived("/.archive/Photos/a.jpg"))
    }

    @Test
    fun unarchivingStripsThePrefix() {
        assertEquals("/Photos/2026/a.jpg", ArchivePaths.original("/.archive/Photos/2026/a.jpg"))
        assertEquals("/Photos/a.jpg", ArchivePaths.original("/Photos/a.jpg"))
    }

    @Test
    fun onlyPathsBelowTheArchiveFolderAreArchived() {
        assertTrue(ArchivePaths.isArchived("/.archive/a.jpg"))
        assertFalse(ArchivePaths.isArchived("/.archived/a.jpg"))
        assertFalse(ArchivePaths.isArchived("/Photos/.archive/a.jpg"))
        assertFalse(ArchivePaths.isArchived("/.archive"))
    }

    @Test
    fun onlyOwnFilesThatCanBeDeletedCanBeArchived() {
        val own = item(permissions = "RGDNVW", mountType = null, ownerId = "alice")
        assertTrue(ArchivePaths.canMove(own, "alice"))
        assertFalse(ArchivePaths.canMove(own.copy(permissions = "RGNVW"), "alice"))
        assertFalse(ArchivePaths.canMove(own.copy(mountType = "shared"), "alice"))
        assertFalse(ArchivePaths.canMove(own.copy(ownerId = "bob"), "alice"))
        assertFalse(ArchivePaths.canMove(own.copy(path = MediaPaths.sharedAlbumChild("bob", "A", "1-a.jpg")), "alice"))
        // Unknown permissions and owner: the server decides.
        assertTrue(ArchivePaths.canMove(own.copy(permissions = null, ownerId = null), "alice"))
    }

    @Test
    fun aTrashedItemKnowsItsKindAndFolder() {
        val video = TrashedItem("a.mov.d1", 1, "a.mov", "Photos/2026/a.mov", 1, "video/quicktime", 1)
        assertEquals(MediaKind.VIDEO, video.kind)
        assertEquals("Photos/2026", video.originalFolder)
        assertEquals("", video.copy(originalLocation = "a.mov").originalFolder)
    }

    private fun item(permissions: String?, mountType: String?, ownerId: String?) = MediaItem(
        fileId = 1, path = "/Photos/a.jpg", name = "a.jpg", mimeType = "image/jpeg", kind = MediaKind.IMAGE,
        size = 1, etag = "e", modifiedTime = 0, uploadTime = null, captureTime = 0, width = null, height = null,
        latitude = null, longitude = null, place = null, placeCountry = null, favorite = false,
        permissions = permissions, mountType = mountType, ownerId = ownerId, hasPreview = true, blurHash = null,
        livePhotoPeer = null, isLivePhotoVideo = false, caption = null,
    )
}
