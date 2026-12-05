/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.settings

import com.nextcloud.photos.core.data.offline.OfflineProgress
import com.nextcloud.photos.core.data.offline.OfflineUsage
import org.junit.Assert.assertEquals
import org.junit.Test

/** What Settings › Storage says the offline files are doing (SPEC §7.19). */
class StorageStatusTest {
    private val pending = OfflineUsage(wanted = 5, files = 3, bytes = 100, pending = 2)

    @Test
    fun aRunningPassShowsItsProgress() {
        val state = StorageUiState(offline = pending, progress = OfflineProgress(1, 2), metered = true)

        assertEquals(OfflineStatus.Downloading(1, 2), state.status)
    }

    @Test
    fun pendingFilesWaitForWifiOnMeteredNetworks() {
        assertEquals(OfflineStatus.WaitingForWifi(2), StorageUiState(offline = pending, metered = true).status)
        assertEquals(
            OfflineStatus.Waiting(2),
            StorageUiState(offline = pending, metered = true, wifiOnly = false).status,
        )
        assertEquals(OfflineStatus.Waiting(2), StorageUiState(offline = pending).status)
    }

    @Test
    fun nothingPendingIsUpToDate() {
        assertEquals(OfflineStatus.UpToDate, StorageUiState(offline = pending.copy(pending = 0)).status)
    }
}
