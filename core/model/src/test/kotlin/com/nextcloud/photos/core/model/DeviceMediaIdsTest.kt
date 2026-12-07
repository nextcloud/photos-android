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

class DeviceMediaIdsTest {
    @Test
    fun deviceIdsMeetNeitherServerIdsNorHeaders() {
        listOf(1L, 42L, 1_000_000L, Int.MAX_VALUE.toLong()).forEach { mediaStoreId ->
            val id = DeviceMediaIds.of(mediaStoreId)
            assertTrue(id < 0)
            assertTrue(DeviceMediaIds.isDevice(id))
            assertEquals(mediaStoreId, DeviceMediaIds.mediaStoreId(id))
        }
        // Server file ids and the grid's header ids (-1, -2, …).
        listOf(1L, 123_456_789L, -1L, -100_000L).forEach { id ->
            assertFalse(DeviceMediaIds.isDevice(id))
            assertNull(DeviceMediaIds.mediaStoreId(id))
        }
    }

    @Test
    fun anEntryWithABackupStateIsOnTheDevice() {
        val entry = TimelineEntry(
            fileId = DeviceMediaIds.of(7),
            captureTime = 0,
            kind = MediaKind.IMAGE,
            mimeType = "image/jpeg",
            etag = "",
            width = null,
            height = null,
            favorite = false,
            isLivePhoto = false,
            blurHash = null,
            device = DeviceBackup.NOT_BACKED_UP,
        )
        assertTrue(entry.isOnDevice)
        assertFalse(entry.copy(device = null).isOnDevice)
    }
}
