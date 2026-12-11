/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.family

import com.nextcloud.photos.core.domain.family.SharedFolders.SHARE_GROUP
import com.nextcloud.photos.core.domain.family.SharedFolders.SHARE_LINK
import com.nextcloud.photos.core.domain.family.SharedFolders.SHARE_USER
import com.nextcloud.photos.core.model.SharedFolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Finding the family folder (SPEC §8, as photos-apple `SharedFoldersTests`). */
class SharedFoldersTest {
    /**
     * The top level of alice's files: her own folders (one shared with a user, one only by link, one not at all), a
     * share she received, a read-only share, a group folder and a hidden folder.
     */
    private val root = listOf(
        TopLevelFolder("/Family photos", "RGDNVCK", "", listOf(SHARE_USER, SHARE_LINK)),
        TopLevelFolder("/Holiday", "RGDNVCK", "", listOf(SHARE_LINK)),
        TopLevelFolder("/Photos", "RGDNVCK", ""),
        TopLevelFolder("/Grandpa's scans", "SRGDNVCK", "shared", ownerDisplayName = "Grandpa"),
        TopLevelFolder("/Read only", "SG", "shared"),
        TopLevelFolder("/Team Smith", "RMGDNVCK", "group"),
        TopLevelFolder("/.nextcloud-photos", "RGDNVCK", "group"),
    )

    @Test
    fun findsWritableSharedFolders() {
        val received = listOf(
            FolderShare("/Shared/Kids/", true, SHARE_USER, permissions = 7, ownerDisplayName = "Ben"),
            FolderShare("/Shared/Tax/", true, SHARE_USER, permissions = 1, ownerDisplayName = "Ben"),
            FolderShare("/Grandpa's scans/", true, SHARE_USER, permissions = 31, ownerDisplayName = "Grandpa"),
        )
        val own = listOf(
            FolderShare("/Family photos/", true, SHARE_USER, shareWith = "ben", shareWithDisplayName = "Ben"),
            FolderShare("/Family photos/", true, SHARE_GROUP, shareWith = "family", shareWithDisplayName = "Family"),
            FolderShare("/Holiday/", true, SHARE_LINK),
            FolderShare(
                "/Photos/2026/Wedding/",
                true,
                SHARE_GROUP,
                shareWith = "family",
                shareWithDisplayName = "Family",
            ),
            FolderShare("/Photos/a.jpg", false, SHARE_USER, shareWith = "ben"),
        )
        val folders = SharedFolders.combine(root, received, own)
        assertEquals(
            listOf("/Family photos", "/Grandpa's scans", "/Shared/Kids", "/Team Smith", "/Photos/2026/Wedding"),
            folders.map { it.path },
        )
        assertEquals(SharedFolder.Kind.OWN, folders[0].kind)
        assertEquals(listOf("Ben", "Family"), folders[0].sharedWith)
        assertEquals(SharedFolder.Kind.RECEIVED, folders[1].kind)
        assertEquals("Grandpa", folders[1].ownerDisplayName)
        assertEquals("Ben", folders[2].ownerDisplayName)
        assertEquals(SharedFolder.Kind.GROUP_FOLDER, folders[3].kind)
        assertEquals("Wedding", folders[4].name)
    }

    @Test
    fun nothingSharedMeansNoFolders() {
        assertTrue(SharedFolders.combine(root.filter { it.path == "/Photos" }, emptyList(), emptyList()).isEmpty())
    }
}
