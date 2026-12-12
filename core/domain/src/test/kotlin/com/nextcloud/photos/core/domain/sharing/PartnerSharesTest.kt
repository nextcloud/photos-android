/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.sharing

import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.PartnerFolder
import com.nextcloud.photos.core.model.PartnerPaths
import com.nextcloud.photos.core.model.PartnerSettings
import com.nextcloud.photos.core.model.ReceivedShare
import com.nextcloud.photos.core.model.TimelineEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Partner sharing (SH-8), as photos-apple `PartnerTimelineTests`. */
class PartnerSharesTest {
    private val anna = PartnerFolder("/Anna's photos", "anna", "Anna")

    @Test
    fun folderSharesOfPeopleGroupsAndTeamsOncePerFolderByOwner() {
        val shares = listOf(
            share("/Zoe", "Zoe", type = 0),
            share("/Family", "Ben", type = 1),
            share("/Family", "Ben", type = 0),
            share("/Team", "Anna", type = 7),
            share("/IMG_1.jpg", "Anna", folder = false),
            share("/Remote", "Remote", type = 6),
            share("/Link", "Link", type = 3),
        )

        assertEquals(listOf("/Team", "/Family", "/Zoe"), PartnerShares.folderShares(shares).map { it.path })
    }

    @Test
    fun onlyFoldersNoTimelineFolderCoversAreSyncedInAddition() {
        val settings = PartnerSettings(listOf(anna, PartnerFolder("/Photos/Ben", "ben", "Ben")))

        assertEquals(listOf("/Anna's photos"), PartnerShares.extraRoots(settings, listOf("/Photos")))
        assertEquals(emptyList<String>(), PartnerShares.extraRoots(settings, listOf("/")))
    }

    @Test
    fun foldersNoLongerSharedAreStale() {
        val settings = PartnerSettings(listOf(anna, PartnerFolder("/Gone", "ben", "Ben")))

        assertEquals(
            listOf("/Gone"),
            PartnerShares.stale(settings, listOf(share("/Anna's photos", "Anna"))).map {
                it.path
            },
        )
    }

    @Test
    fun partnerPhotosAreMarkedOrHidden() {
        val entries =
            listOf(entry(1, "/Photos/a.jpg"), entry(2, "/Anna's photos/2025/b.jpg"), entry(3, "/Anna's photosX/c.jpg"))

        val shown = PartnerShares.apply(entries, PartnerSettings(listOf(anna)))
        assertEquals(listOf(null, "Anna", null), shown.map { it.partner })

        val hidden = PartnerShares.apply(entries, PartnerSettings(listOf(anna), showInLibrary = false))
        assertEquals(listOf(1L, 3L), hidden.map { it.fileId })

        assertEquals(entries, PartnerShares.apply(entries, PartnerSettings()))
    }

    @Test
    fun pathsBelowAFolder() {
        assertTrue(PartnerPaths.isBelow("/Anna", "/Anna"))
        assertTrue(PartnerPaths.isBelow("/Anna/a.jpg", "/Anna/"))
        assertTrue(PartnerPaths.isBelow("/x.jpg", "/"))
        assertFalse(PartnerPaths.isBelow("/Annabel/a.jpg", "/Anna"))
    }

    private fun share(path: String, owner: String, type: Int = 0, folder: Boolean = true) =
        ReceivedShare(path, folder, type, owner.lowercase(), owner)

    private fun entry(id: Long, path: String) = TimelineEntry(
        fileId = id,
        captureTime = id,
        kind = MediaKind.IMAGE,
        mimeType = "image/jpeg",
        etag = "e$id",
        width = null,
        height = null,
        favorite = false,
        isLivePhoto = false,
        blurHash = null,
        path = path,
    )
}
