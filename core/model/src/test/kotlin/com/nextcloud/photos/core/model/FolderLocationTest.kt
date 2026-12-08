/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** "Show in folder" (FS-3): which folder, in which view, a photo opens. */
class FolderLocationTest {
    @Test
    fun ownPhotoOpensItsFolderInFolders() {
        assertEquals(
            FolderLocation(FolderView.FOLDERS, "/Photos/2025"),
            FolderLocation.of(item("/Photos/2025/IMG_1.jpg")),
        )
    }

    @Test
    fun photoAtTheRootOpensTheRoot() {
        assertEquals(FolderLocation(FolderView.FOLDERS, "/"), FolderLocation.of(item("/IMG_1.jpg")))
    }

    @Test
    fun receivedShareAndGroupFolderOpenInSharedWithYou() {
        assertEquals(
            FolderLocation(FolderView.SHARED, "/Shared/Lisbon"),
            FolderLocation.of(item("/Shared/Lisbon/IMG_1.jpg", mountType = "shared")),
        )
        assertEquals(
            FolderLocation(FolderView.SHARED, "/Family"),
            FolderLocation.of(item("/Family/IMG_1.jpg", mountType = "group")),
        )
    }

    @Test
    fun otherMountsAreTheUsersFolders() {
        assertEquals(
            FolderLocation(FolderView.FOLDERS, "/Disk"),
            FolderLocation.of(item("/Disk/IMG_1.jpg", mountType = "external")),
        )
    }

    @Test
    fun noFolderForOthersPhotosInSharedAlbumsOrArchivedPhotos() {
        assertNull(FolderLocation.of(item(MediaPaths.sharedAlbumChild("bob", "Trip", "a.jpg"))))
        assertNull(FolderLocation.of(item(ArchivePaths.archived("/Photos/a.jpg"))))
        assertNull(FolderLocation.of(item("/")))
    }

    private fun item(path: String, mountType: String? = null) = MediaItem(
        fileId = 1,
        path = path,
        name = path.substringAfterLast('/'),
        mimeType = "image/jpeg",
        kind = MediaKind.IMAGE,
        size = 1,
        etag = "e",
        modifiedTime = 0,
        uploadTime = null,
        captureTime = 0,
        width = null,
        height = null,
        latitude = null,
        longitude = null,
        place = null,
        placeCountry = null,
        favorite = false,
        permissions = "RGDNVW",
        mountType = mountType,
        ownerId = null,
        hasPreview = true,
        blurHash = null,
        livePhotoPeer = null,
        isLivePhotoVideo = false,
        caption = null,
    )
}
