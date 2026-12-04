/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import com.nextcloud.photos.core.data.library.SyncStatus
import com.nextcloud.photos.core.domain.timeline.GridItem
import com.nextcloud.photos.core.domain.timeline.Grouping
import com.nextcloud.photos.core.domain.timeline.TimelineSections
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.network.NetworkFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneOffset

/** Which state the Library shows (SPEC §6.3). */
class LibraryContentTest {
    private val photo: GridItem = TimelineSections.flatten(
        TimelineSections.group(
            listOf(TimelineEntry(1, 0, MediaKind.IMAGE, "image/jpeg", "e", 1, 1, false, false, null)),
            Grouping.DAY,
            ZoneOffset.UTC,
        ),
    ).last()
    private val synced = SyncStatus(lastSuccess = 1)

    @Test
    fun nothingBeforeTheIndexAnswered() = assertEquals(LibraryContent.Blank, LibraryUiState().content)

    @Test
    fun skeletonUntilTheFirstSyncEnds() {
        assertEquals(LibraryContent.FirstSync, LibraryUiState(loaded = true).content)
        assertEquals(
            LibraryContent.FirstSync,
            LibraryUiState(loaded = true, sync = SyncStatus(running = true, initial = true, indexed = 10)).content,
        )
    }

    @Test
    fun emptyAfterASync() = assertEquals(LibraryContent.Empty, LibraryUiState(loaded = true, sync = synced).content)

    @Test
    fun offlineBeforeTheFirstSync() {
        val state =
            LibraryUiState(loaded = true, online = false, sync = SyncStatus(failure = NetworkFailure.UNREACHABLE))
        assertEquals(LibraryContent.Offline, state.content)
        assertNull(state.banner)
    }

    @Test
    fun failureWithoutPhotosFillsTheScreen() {
        NetworkFailure.entries.forEach { failure ->
            val state = LibraryUiState(loaded = true, sync = SyncStatus(failure = failure))
            assertEquals(LibraryContent.Failed(failure), state.content)
            assertNull(state.banner)
        }
    }

    @Test
    fun emptyButOfflineAfterAnEarlierSyncShowsTheBanner() {
        val state = LibraryUiState(
            loaded = true,
            online = false,
            sync = synced.copy(failure = NetworkFailure.UNREACHABLE),
        )
        assertEquals(LibraryContent.Empty, state.content)
        assertEquals(LibraryBanner.Offline, state.banner)
    }

    @Test
    fun photosWithAFailedSyncShowABannerExceptForARejectedLogin() {
        val maintenance = LibraryUiState(
            loaded = true,
            items = listOf(photo),
            sync = synced.copy(failure = NetworkFailure.MAINTENANCE),
        )
        assertEquals(LibraryContent.Photos, maintenance.content)
        assertEquals(LibraryBanner.Failed(NetworkFailure.MAINTENANCE), maintenance.banner)

        // The app shows "Log in again / Remove" above every tab for that (SPEC §4.3).
        val rejected = maintenance.copy(sync = synced.copy(failure = NetworkFailure.UNAUTHORIZED))
        assertNull(rejected.banner)
    }

    @Test
    fun offlineWinsOverTheFailure() {
        val state = LibraryUiState(
            loaded = true,
            items = listOf(photo),
            online = false,
            sync = synced.copy(failure = NetworkFailure.UNREACHABLE),
        )
        assertEquals(LibraryBanner.Offline, state.banner)
    }
}
