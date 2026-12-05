/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.backup

import com.nextcloud.photos.core.model.BackupFolder
import com.nextcloud.photos.core.model.BackupSettings
import com.nextcloud.photos.core.model.DateSubfolders
import com.nextcloud.photos.core.model.DeviceFolder
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class BackupFoldersTest {
    private val camera = DeviceFolder(relativePath = "DCIM/Camera/", name = "Camera", photoCount = 3)
    private val trip = DeviceFolder(relativePath = "DCIM/Camera/Trip/", name = "Trip", photoCount = 1)
    private val screenshots = DeviceFolder(relativePath = "Pictures/Screenshots/", name = "Screenshots")
    private val sdCamera = DeviceFolder(volume = "1234-5678", relativePath = "DCIM/Camera/", name = "Camera")

    @Test
    fun cameraIsOnByDefaultOthersOff() {
        val settings = BackupSettings()
        assertTrue(settings.folder(camera).enabled)
        assertFalse(settings.folder(screenshots).enabled)
        assertFalse("Only the phone's own Camera", settings.folder(sdCamera).enabled)
        assertEquals("/InstantUpload/Camera", settings.folder(camera).remotePath)
        assertEquals("/InstantUpload/Screenshots", settings.folder(screenshots).remotePath)
        assertEquals(DateSubfolders.NONE, settings.folder(camera).dateSubfolders)
    }

    @Test
    fun storedSettingsWinOverTheDefaults() {
        val settings = BackupSettings().withFolder(BackupFolder.defaultFor(camera).copy(enabled = false))
        assertFalse(settings.folder(camera).enabled)
        val again = settings.withFolder(settings.folder(camera).copy(enabled = true))
        assertEquals(1, again.folders.size)
        assertTrue(again.folder(camera).enabled)
    }

    @Test
    fun subfolderOfAnEnabledFolderIsIncluded() {
        val all = listOf(camera, trip, screenshots)
        assertEquals("DCIM/Camera/", BackupFolders.includedIn(trip, BackupSettings(), all)?.relativePath)
        assertNull(BackupFolders.includedIn(camera, BackupSettings(), all))
        val cameraOff = BackupSettings().withFolder(BackupFolder.defaultFor(camera).copy(enabled = false))
        assertNull(BackupFolders.includedIn(trip, cameraOff, all))
    }

    @Test
    fun cameraIsListedFirst() {
        assertEquals(listOf(camera, screenshots, trip), BackupFolders.ordered(listOf(trip, screenshots, camera)))
    }

    @Test
    fun filesLayoutIsGuessedFromTheServerFolders() = runTest {
        val server = mapOf(
            "/InstantUpload/Camera" to listOf("2025", "2026", "Trip"),
            "/InstantUpload/Camera/2026" to listOf("11", "12"),
            "/InstantUpload/Camera/2026/12" to listOf("01", "05"),
            "/InstantUpload/Flat" to listOf("Trip"),
            "/InstantUpload/Years" to listOf("2026"),
            "/InstantUpload/Months" to listOf("2026"),
            "/InstantUpload/Months/2026" to listOf("12"),
        )
        val list: suspend (String) -> List<String> = { server[it].orEmpty() }
        assertEquals(DateSubfolders.YEAR_MONTH_DAY, FilesFolderLayout.guess("/InstantUpload/Camera", list))
        assertEquals(DateSubfolders.NONE, FilesFolderLayout.guess("/InstantUpload/Flat", list))
        assertEquals(DateSubfolders.YEAR, FilesFolderLayout.guess("/InstantUpload/Years", list))
        assertEquals(DateSubfolders.YEAR_MONTH, FilesFolderLayout.guess("/InstantUpload/Months/", list))
    }

    @Test
    fun captureTimeIsExifForJpegAndTiffElseModificationTime() {
        val utc = TimeZone.getTimeZone("UTC")
        val exif = Calendar.getInstance(utc).apply {
            clear()
            set(2019, Calendar.OCTOBER, 1, 8, 30, 28)
        }.timeInMillis
        assertEquals(exif, AutoUploadCaptureTime.of("IMG_1.JPG", "2019:10:01 08:30:28", 5L, utc, Locale.ROOT))
        assertEquals(exif, AutoUploadCaptureTime.of("scan.tiff", "2019:10:01 08:30:28", 5L, utc, Locale.ROOT))
        assertEquals(5L, AutoUploadCaptureTime.of("IMG_1.heic", "2019:10:01 08:30:28", 5L, utc, Locale.ROOT))
        assertEquals(5L, AutoUploadCaptureTime.of("VID_1.mp4", null, 5L, utc, Locale.ROOT))
        assertEquals(5L, AutoUploadCaptureTime.of("IMG_1.jpg", "   ", 5L, utc, Locale.ROOT))
        assertEquals(5L, AutoUploadCaptureTime.of("IMG_1.jpg", "garbage", 5L, utc, Locale.ROOT))
    }
}
