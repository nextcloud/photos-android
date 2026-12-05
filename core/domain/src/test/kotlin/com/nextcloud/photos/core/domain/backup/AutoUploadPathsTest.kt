/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.backup

import com.nextcloud.photos.core.model.BackupFolder
import com.nextcloud.photos.core.model.DateSubfolders
import com.nextcloud.photos.core.model.FilenameRules
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

/**
 * The Files app's own test vectors for `FileStorageUtils.getInstantUploadFilePath` (nextcloud/android
 * `FileStorageUtilsTest`, UTC, `Locale.ROOT`), so Photos builds the same remote paths (SPEC §7.18.2).
 */
class AutoUploadPathsTest {
    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    @Suppress("LongParameterList")
    private fun files(
        file: String,
        remotePath: String?,
        syncedFolderLocalPath: String?,
        dateTaken: Long,
        subFolderByDate: Boolean,
        subFolderRule: DateSubfolders?,
    ) = AutoUploadPaths.instantUploadFilePath(
        file,
        Locale.ROOT,
        remotePath,
        syncedFolderLocalPath,
        dateTaken,
        subFolderByDate,
        subFolderRule,
        utc,
    )

    private fun instantUploadPath(
        remotePath: String = "/Camera",
        syncedFolderLocalPath: String? = "/sdcard/DCIM",
        subFolderByDate: Boolean = false,
        subFolderRule: DateSubfolders? = DateSubfolders.YEAR_MONTH,
    ) = files(
        "/sdcard/DCIM/file.jpg",
        remotePath,
        syncedFolderLocalPath,
        DATE_2019_10_01,
        subFolderByDate,
        subFolderRule,
    )

    @Test
    fun testInstantUploadPathSubfolder() {
        val result = files("/sdcard/DCIM/subfolder/file.jpg", "/Camera", "/sdcard/DCIM", 123123123L, false, YM)
        assertEquals("/Camera/subfolder/file.jpg", result)
    }

    @Test
    fun testInstantUploadPathNoSubfolder() {
        assertEquals(
            "/Camera/file.jpg",
            files("/sdcard/DCIM/file.jpg", "/Camera", "/sdcard/DCIM", 123123123L, false, YM),
        )
    }

    @Test
    fun testInstantUploadPathEmptyDateZero() {
        assertEquals("/Camera/file.jpg", files("/sdcard/DCIM/file.jpg", "/Camera", "/sdcard/DCIM", 0L, true, YM))
    }

    @Test
    fun testInstantUploadPathWithSubfolderByDate() {
        val result = files("/sdcard/DCIM/file.jpg", "/Camera", "/sdcard/DCIM", DATE_2019_10_01, true, YM)
        assertEquals("/Camera/2019/10/file.jpg", result)
    }

    @Test
    fun testInstantUploadPathWithSubfolderFile() {
        val result = files("/sdcard/DCIM/subfolder/file.jpg", "/Camera", "/sdcard/DCIM", 123123123L, false, YM)
        assertEquals("/Camera/subfolder/file.jpg", result)
    }

    @Test
    fun testInstantUploadPathWithSubfolderByDateWithSubfolderFile() {
        val result = files("/sdcard/DCIM/subfolder/file.jpg", "/Camera", "/sdcard/DCIM", DATE_2019_10_01, true, YM)
        assertEquals("/Camera/2019/10/subfolder/file.jpg", result)
    }

    @Test
    fun instantUploadPathIgnoresLetterCaseOfTheSyncedFolder() {
        val result = files(
            "/storage/emulated/0/DCIM/camera/IMG_20260101_120000.jpg",
            "/Autoupload/Camera",
            "/storage/emulated/0/DCIM/Camera",
            123123123L,
            false,
            YM,
        )
        assertEquals("/Autoupload/Camera/IMG_20260101_120000.jpg", result)
    }

    @Test
    fun instantUploadPathNeverMirrorsALocalPathThatIsNotBelowTheSyncedFolder() {
        val result = files(
            "/storage/emulated/0/Pictures/Other/file.jpg",
            "/Autoupload/Camera",
            "/storage/emulated/0/DCIM/Camera",
            123123123L,
            false,
            YM,
        )
        assertEquals("/Autoupload/Camera/file.jpg", result)
    }

    @Test
    fun instantUploadPathStripsTheSyncedFolderOnlyFromTheStart() {
        val result = files("/sdcard/DCIM/DCIM/file.jpg", "/Camera", "/sdcard/DCIM", 123123123L, false, YM)
        assertEquals("/Camera/DCIM/file.jpg", result)
    }

    @Test
    fun instantUploadPathToleratesATrailingSeparatorOnTheSyncedFolder() {
        assertEquals(
            "/Camera/file.jpg",
            files("/sdcard/DCIM/file.jpg", "/Camera", "/sdcard/DCIM/", 123123123L, false, YM),
        )
    }

    @Test
    fun testInstantUploadPathWithYearRule() {
        assertEquals(
            "/Camera/2019/file.jpg",
            instantUploadPath(subFolderByDate = true, subFolderRule = DateSubfolders.YEAR),
        )
    }

    @Test
    fun testInstantUploadPathWithYearMonthDayRule() {
        val result = instantUploadPath(subFolderByDate = true, subFolderRule = DateSubfolders.YEAR_MONTH_DAY)
        assertEquals("/Camera/2019/10/01/file.jpg", result)
    }

    @Test
    fun testInstantUploadPathWithoutRuleIgnoresDate() {
        assertEquals("/Camera/file.jpg", instantUploadPath(subFolderByDate = true, subFolderRule = null))
    }

    @Test
    fun testInstantUploadPathCollapsesRepeatedSeparators() {
        assertEquals("/Camera/2019/10/file.jpg", instantUploadPath(remotePath = "/Camera//", subFolderByDate = true))
    }

    @Test
    fun testInstantUploadPathWithoutSyncedFolderKeepsFullLocalPath() {
        assertEquals("/Camera/sdcard/DCIM/file.jpg", instantUploadPath(syncedFolderLocalPath = null))
        assertEquals("/Camera/sdcard/DCIM/file.jpg", instantUploadPath(syncedFolderLocalPath = ""))
    }

    // Photos' own entry point with MediaStore relative paths gives the same results as Files with absolute paths.

    private val camera = BackupFolder(relativePath = "DCIM/Camera/", name = "Camera", enabled = true)

    private fun photos(
        folder: BackupFolder,
        relativePath: String,
        name: String,
        rules: FilenameRules = FilenameRules(),
    ) = AutoUploadPaths.remotePath(folder, relativePath, name, DATE_2019_10_01, rules, 33, Locale.ROOT, utc)

    @Test
    fun defaultFolderIsFilesInstantUpload() {
        assertEquals("/InstantUpload/Camera/IMG_1.jpg", photos(camera, "DCIM/Camera/", "IMG_1.jpg"))
    }

    @Test
    fun localSubfoldersAreKept() {
        assertEquals(
            "/InstantUpload/Camera/Trip/Day 1/IMG_1.jpg",
            photos(camera, "DCIM/Camera/Trip/Day 1/", "IMG_1.jpg"),
        )
    }

    @Test
    fun dateSubfoldersComeBeforeLocalSubfolders() {
        val folder = camera.copy(dateSubfolders = DateSubfolders.YEAR_MONTH)
        assertEquals("/InstantUpload/Camera/2019/10/Trip/IMG_1.jpg", photos(folder, "DCIM/Camera/Trip/", "IMG_1.jpg"))
    }

    @Test
    fun sameAsFilesForTheSameSettings() {
        for (rule in DateSubfolders.entries) {
            val folder = camera.copy(remotePath = "/Backup/Phone", dateSubfolders = rule)
            val expected = files(
                "/storage/emulated/0/DCIM/Camera/sub/IMG_1.jpg",
                "/Backup/Phone",
                "/storage/emulated/0/DCIM/Camera",
                DATE_2019_10_01,
                rule != DateSubfolders.NONE,
                rule,
            )
            assertEquals(expected, photos(folder, "DCIM/Camera/sub/", "IMG_1.jpg"))
        }
    }

    @Test
    fun originalNamesAreKeptWithoutServerRules() {
        assertEquals("/InstantUpload/Camera/IMG_1.JPG", photos(camera, "DCIM/Camera/", "IMG_1.JPG"))
    }

    @Test
    fun serverRulesRenameAsFiles() {
        val rules = FilenameRules(forbiddenCharacters = listOf(":"), windowsCompatible = true)
        assertEquals("/InstantUpload/Camera/a_b.jpg", photos(camera, "DCIM/Camera/", "a:b.JPG", rules))
    }

    private companion object {
        const val DATE_2019_10_01 = 1569918628000L
        val YM = DateSubfolders.YEAR_MONTH
    }
}
