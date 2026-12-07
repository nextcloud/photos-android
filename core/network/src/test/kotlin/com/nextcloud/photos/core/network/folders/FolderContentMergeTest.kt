/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.folders

import com.nextcloud.android.lib.resources.photos.folders.PhotoFolder
import com.nextcloud.android.lib.resources.photos.folders.PhotoFolderContent
import com.nextcloud.android.lib.resources.photos.folders.PhotoFolderListing
import com.nextcloud.android.lib.resources.photos.folders.PhotoFolderNode
import com.nextcloud.android.lib.resources.photos.folders.PhotoFolderPreview
import com.nextcloud.android.lib.resources.photos.model.PhotoEntry
import org.junit.Assert.assertEquals
import org.junit.Test

/** The Photos app's listing says what to show, the PROPFIND what the grid needs (FS-1, FS-2). */
class FolderContentMergeTest {
    private val dav = PhotoFolderListing(
        folder = PhotoFolder(1, "/", "", etag = "root"),
        subfolders = listOf(
            PhotoFolder(
                2,
                "/Lisbon",
                "Lisbon",
                "e2",
                permissions = "SRGDNVCK",
                mountType = "shared",
                ownerId = "bob",
                ownerDisplayName = "Bob",
            ),
            PhotoFolder(3, "/Documents", "Documents", "e3"),
            PhotoFolder(4, "/Photos", "Photos", "e4", mountType = ""),
        ),
        files = listOf(
            PhotoEntry(10, "/a.jpg", "a.jpg", "image/jpeg", originalDateTime = 1_700_000_000, width = 4000),
            PhotoEntry(11, "/notes.txt", "notes.txt", "text/plain"),
            PhotoEntry(12, "/shared.jpg", "shared.jpg", "image/jpeg", mountType = "shared"),
        ),
    )

    @Test
    fun ownFoldersShowWhatThePhotosListingNames() {
        val photos = PhotoFolderContent(
            folder = PhotoFolderNode(1, "/", "", isFolder = true),
            children = listOf(
                PhotoFolderNode(
                    4,
                    "/Photos",
                    "Photos",
                    isFolder = true,
                    previews = listOf(PhotoFolderPreview(40, "x")),
                ),
                PhotoFolderNode(10, "/a.jpg", "a.jpg", isFolder = false, mimeType = "image/jpeg"),
            ),
        )

        val content = FolderContentMerge.merge(photos, dav)

        assertEquals("/", content.folder.path)
        assertEquals(listOf("/Photos"), content.subfolders.map { it.path })
        assertEquals(null, content.subfolders.single().mountType)
        assertEquals(listOf(RemotePreview(40, "x")), content.subfolders.single().previews)
        val photo = content.photos.single()
        assertEquals(10L, photo.fileId)
        assertEquals(4000, photo.width)
        assertEquals(1_700_000_000L, photo.originalDateTime)
    }

    @Test
    fun sharedFoldersComeWithWhoSharedThem() {
        val photos = PhotoFolderContent(
            folder = PhotoFolderNode(1, "/", "", isFolder = true),
            children = listOf(
                PhotoFolderNode(2, "/Lisbon", "Lisbon", isFolder = true),
                // Not in the PROPFIND (made meanwhile): shown with what the listing knows.
                PhotoFolderNode(5, "/New", "New", isFolder = true, ownerId = "carol"),
                PhotoFolderNode(12, "/shared.jpg", "shared.jpg", isFolder = false),
            ),
        )

        val content = FolderContentMerge.merge(photos, dav)

        val (lisbon, new) = content.subfolders
        assertEquals("Bob", lisbon.ownerName)
        assertEquals("shared", lisbon.mountType)
        assertEquals("SRGDNVCK", lisbon.permissions)
        assertEquals("carol", new.ownerId)
        assertEquals(listOf(12L), content.photos.map { it.fileId })
        assertEquals("shared", content.photos.single().mountType)
    }
}
