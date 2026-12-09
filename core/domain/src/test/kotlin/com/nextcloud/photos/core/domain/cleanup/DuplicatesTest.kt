/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.cleanup

import com.nextcloud.photos.core.domain.cleanup.Duplicates.KeepReason
import com.nextcloud.photos.core.domain.cleanup.Duplicates.Keeper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The cases of iOS `DuplicateKeeperTests` and `duplicatesBySizeTimeAndDimensions`. */
class DuplicatesTest {
    private fun photo(id: Long, path: String, size: Long = 100, time: Long = T, dims: Boolean = true) = file(
        id,
        path.substringAfterLast('/'),
        mime = "image/jpeg",
        size = size,
        captureTime = time,
        width = if (dims) WIDTH else null,
        height = if (dims) HEIGHT else null,
        folder = path.substringBeforeLast('/'),
    )

    @Suppress("LongParameterList")
    private fun copy(
        id: Long,
        path: String,
        uploaded: Long? = null,
        favorite: Boolean = false,
        mount: String = "",
        permissions: String = "RGDNVW",
    ) = file(
        id, path.substringAfterLast('/'), mime = "image/jpeg", size = 10, uploadTime = uploaded, favorite = favorite,
        permissions = permissions, mountType = mount, folder = path.substringBeforeLast('/'),
    )

    @Test
    fun duplicatesBySizeTimeAndDimensions() {
        val items = listOf(
            photo(1, "/a.jpg"),
            photo(2, "/copy/a.jpg"),
            photo(3, "/b.jpg", size = 101),
            photo(4, "/c.jpg", dims = false),
            photo(5, "/d.jpg", time = T + 1),
        )
        val groups = Duplicates.groups(items)
        assertEquals(1, groups.size)
        assertEquals(listOf(1L, 2L), groups[0].items.map { it.fileId })
        assertEquals(100L, groups[0].wastedBytes)
    }

    @Test
    fun groupsWastingTheMostComeFirst() {
        val items = listOf(
            photo(1, "/a.jpg", size = 10),
            photo(2, "/b/a.jpg", size = 10),
            photo(3, "/c.jpg", size = 50),
            photo(4, "/d/c.jpg", size = 50),
            photo(5, "/e/c.jpg", size = 50),
        )
        assertEquals(listOf(100L, 10L), Duplicates.groups(items).map { it.wastedBytes })
    }

    @Test
    fun keepsTheOnlyFavourite() {
        val keeper = Duplicates.keeper(listOf(copy(1, "/a.jpg", uploaded = 2020), copy(2, "/b.jpg", favorite = true)))
        assertEquals(Keeper(2, KeepReason.FAVORITE), keeper)
    }

    @Test
    fun keepsTheOwnFileOverASharedOne() {
        val keeper = Duplicates.keeper(
            listOf(copy(1, "/Shared/a.jpg", mount = "shared", permissions = "SRG"), copy(2, "/b.jpg")),
        )
        assertEquals(Keeper(2, KeepReason.OWN_FILE), keeper)
    }

    @Test
    fun keepsTheOldestUpload() {
        val keeper = Duplicates.keeper(
            listOf(
                copy(1, "/a.jpg", uploaded = 2024),
                copy(2, "/b.jpg", uploaded = 2021),
                copy(3, "/c.jpg", uploaded = 2022),
            ),
        )
        assertEquals(Keeper(2, KeepReason.OLDEST), keeper)
    }

    @Test
    fun fallsBackToTheFirstPath() {
        val keeper = Duplicates.keeper(listOf(copy(2, "/b.jpg", uploaded = 2024), copy(1, "/a.jpg", uploaded = 2024)))
        assertEquals(Keeper(1, KeepReason.FIRST_BY_PATH), keeper)
        assertNull(Duplicates.keeper(emptyList()))
    }

    @Test
    fun twoFavouritesAreDecidedByAge() {
        val keeper = Duplicates.keeper(
            listOf(
                copy(1, "/a.jpg", uploaded = 2019),
                copy(2, "/b.jpg", uploaded = 2023, favorite = true),
                copy(3, "/c.jpg", uploaded = 2022, favorite = true),
            ),
        )
        assertEquals(Keeper(3, KeepReason.OLDEST), keeper)
    }

    @Test
    fun deletableLeavesTheKeptAndForeignCopies() {
        val group = Duplicates.Group(
            "k",
            listOf(
                copy(1, "/a.jpg"),
                copy(2, "/b.jpg"),
                copy(3, "/Shared/c.jpg", mount = "shared", permissions = "SRG"),
            ),
        )
        assertEquals(listOf(2L), Duplicates.deletable(group, keptId = 1).map { it.fileId })
    }

    @Test
    fun totalsCountEachFileOnce() {
        val video = copy(1, "/v.mp4")
        assertEquals(
            30L,
            CleanupTotals.bytes(listOf(listOf(video, copy(2, "/b.jpg")), listOf(video, copy(3, "/c.jpg")))),
        )
    }

    private companion object {
        const val T = 1_700_000_000L
        const val WIDTH = 4000
        const val HEIGHT = 3000
    }
}
