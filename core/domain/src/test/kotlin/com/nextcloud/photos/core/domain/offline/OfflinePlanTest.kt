/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.offline

import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.OfflineQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflinePlanTest {
    private val photo = OfflineWanted(1, "a", MediaKind.IMAGE)
    private val video = OfflineWanted(2, "b", MediaKind.VIDEO)

    @Test
    fun missingFilesAreDownloadedInOrder() {
        val plan = OfflinePlanner.plan(listOf(video, photo), emptyList(), OfflineQuality.ORIGINALS)

        assertEquals(
            listOf(OfflineDownload(2, OfflineQuality.ORIGINALS), OfflineDownload(1, OfflineQuality.ORIGINALS)),
            plan.downloads,
        )
        assertTrue(plan.removals.isEmpty())
    }

    @Test
    fun currentCopiesAreKept() {
        val stored = listOf(OfflineStored(1, "a", OfflineQuality.ORIGINALS, 10))

        assertTrue(OfflinePlanner.plan(listOf(photo), stored, OfflineQuality.ORIGINALS).isEmpty)
    }

    @Test
    fun aChangedEtagDownloadsAgain() {
        val stored = listOf(OfflineStored(1, "old", OfflineQuality.ORIGINALS, 10))

        val plan = OfflinePlanner.plan(listOf(photo), stored, OfflineQuality.ORIGINALS)

        assertEquals(listOf(OfflineDownload(1, OfflineQuality.ORIGINALS)), plan.downloads)
        assertTrue("the old copy stays until the new one is there", plan.removals.isEmpty())
    }

    @Test
    fun aChangedQualityReplacesPhotosButNotVideos() {
        val stored = listOf(
            OfflineStored(1, "a", OfflineQuality.ORIGINALS, 10),
            OfflineStored(2, "b", OfflineQuality.ORIGINALS, 10),
        )

        val plan = OfflinePlanner.plan(listOf(photo, video), stored, OfflineQuality.LARGE_PREVIEWS)

        assertEquals(listOf(OfflineDownload(1, OfflineQuality.LARGE_PREVIEWS)), plan.downloads)
    }

    @Test
    fun photosWithoutPreviewAreKeptAsOriginals() {
        val raw = OfflineWanted(3, "c", MediaKind.IMAGE, hasPreview = false)

        val plan = OfflinePlanner.plan(listOf(raw), emptyList(), OfflineQuality.LARGE_PREVIEWS)

        assertEquals(listOf(OfflineDownload(3, OfflineQuality.ORIGINALS)), plan.downloads)
    }

    @Test
    fun copiesNoLongerWantedAreRemoved() {
        val stored = listOf(
            OfflineStored(1, "a", OfflineQuality.ORIGINALS, 10),
            OfflineStored(9, "z", OfflineQuality.ORIGINALS, 10),
        )

        val plan = OfflinePlanner.plan(listOf(photo), stored, OfflineQuality.ORIGINALS)

        assertEquals(listOf(9L), plan.removals)
        assertTrue(plan.downloads.isEmpty())
    }

    @Test
    fun aFileWantedTwiceIsDownloadedOnce() {
        val plan = OfflinePlanner.plan(listOf(photo, photo), emptyList(), OfflineQuality.ORIGINALS)

        assertEquals(1, plan.downloads.size)
    }
}
