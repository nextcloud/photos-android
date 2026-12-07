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

class MediaPathsTest {
    @Test
    fun ownFilesAreBelowTheFilesRoot() {
        assertTrue(MediaPaths.isInOwnFiles("/Photos/2026/IMG_1.jpg"))
        assertTrue(MediaPaths.isInOwnFiles(""))
        assertNull(MediaPaths.davRootPath("/Photos/IMG_1.jpg"))
    }

    @Test
    fun othersPhotosInASharedAlbumAreReadThroughTheAlbum() {
        val path = MediaPaths.sharedAlbumChild("alice", "Lisbon (bob)", "12-Frog.jpg")

        assertFalse(MediaPaths.isInOwnFiles(path))
        assertEquals("/photos/alice/sharedalbums/Lisbon (bob)/12-Frog.jpg", MediaPaths.davRootPath(path))
    }

    @Test
    fun albumsKnowWhetherTheyAreShared() {
        assertFalse(Album(1, "Mine").sharedWithMe)
        assertTrue(Album(2, "Lisbon", owner = AlbumOwner("bob", "Bob")).sharedWithMe)
    }
}
