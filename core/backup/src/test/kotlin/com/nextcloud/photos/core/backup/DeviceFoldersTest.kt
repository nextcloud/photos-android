/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.model.DeviceFolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeviceFoldersTest {
    @Test
    fun countsPhotosAndVideosPerFolder() {
        val counter = DeviceFolderCounter()
        counter.add("external_primary", "DCIM/Camera/", "Camera", video = false)
        counter.add("external_primary", "DCIM/Camera/", "Camera", video = false)
        counter.add("external_primary", "DCIM/Camera", "Camera", video = true)
        counter.add("external_primary", "Pictures/Screenshots/", null, video = false)
        counter.add("1234-5678", "DCIM/Camera/", "Camera", video = false)
        assertEquals(
            listOf(
                DeviceFolder("external_primary", "DCIM/Camera/", "Camera", photoCount = 2, videoCount = 1),
                DeviceFolder("external_primary", "Pictures/Screenshots/", "Screenshots", photoCount = 1),
                DeviceFolder("1234-5678", "DCIM/Camera/", "Camera", photoCount = 1),
            ),
            counter.folders(),
        )
    }

    @Test
    fun ownSavedPhotosAreLeftOut() {
        val counter = DeviceFolderCounter()
        counter.add("external_primary", "Pictures/Nextcloud Photos/", "Nextcloud Photos", video = false)
        counter.add("external_primary", "Movies/Nextcloud Photos/", "Nextcloud Photos", video = true)
        counter.add("external_primary", "", null, video = false)
        assertEquals(emptyList<DeviceFolder>(), counter.folders())
    }

    @Test
    fun legacyPathsBecomeVolumeAndRelativePath() {
        val root = "/storage/emulated/0/"
        assertEquals(
            "external_primary" to "DCIM/Camera/",
            MediaStoreDeviceFolders.legacyLocation("/storage/emulated/0/DCIM/Camera/IMG_1.jpg", root),
        )
        assertEquals(
            "1234-5678" to "DCIM/Camera/",
            MediaStoreDeviceFolders.legacyLocation("/storage/1234-5678/DCIM/Camera/IMG_1.jpg", root),
        )
        assertNull(MediaStoreDeviceFolders.legacyLocation("IMG_1.jpg", root))
        assertNull(MediaStoreDeviceFolders.legacyLocation("/data/x/IMG_1.jpg", root))
    }
}
