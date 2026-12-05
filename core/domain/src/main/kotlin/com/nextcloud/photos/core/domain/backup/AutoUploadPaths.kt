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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Remote paths of backed-up files, built exactly as the Files app builds its auto upload paths (SPEC §7.18.2), so the
 * same photo gets the same remote path whichever app uploads it:
 * `SyncFolderHelper.getAutoUploadRemotePath` → `FileStorageUtils.getInstantUploadFilePath` → `AutoRename.rename`
 * (nextcloud/android).
 */
object AutoUploadPaths {
    private const val SEPARATOR = "/"
    private val repeatedSeparators = Regex("/+")

    /**
     * The remote path of a file in a backed-up device folder.
     *
     * @param folder the folder's settings (remote folder, date subfolders)
     * @param fileRelativePath MediaStore `RELATIVE_PATH` of the file ("DCIM/Camera/Trip/")
     * @param fileName the file's display name ("IMG_20261205_101500.jpg"), kept as it is apart from [AutoRename]
     * @param captureTime see [AutoUploadCaptureTime]; 0 = unknown (no date subfolders then, as Files)
     * @param serverMajorVersion the server's major version, which decides whether [rules] apply
     */
    @Suppress("LongParameterList")
    fun remotePath(
        folder: BackupFolder,
        fileRelativePath: String,
        fileName: String,
        captureTime: Long,
        rules: FilenameRules,
        serverMajorVersion: Int?,
        locale: Locale = Locale.getDefault(),
        zone: TimeZone = TimeZone.getDefault(),
    ): String {
        val path = instantUploadFilePath(
            filePath = SEPARATOR + fileRelativePath.trimEnd('/') + SEPARATOR + fileName,
            locale = locale,
            remotePath = folder.remotePath,
            syncedFolderLocalPath = SEPARATOR + folder.relativePath,
            dateTaken = captureTime,
            subfolderByDate = folder.dateSubfolders != DateSubfolders.NONE,
            subFolderRule = folder.dateSubfolders.takeIf { it != DateSubfolders.NONE },
            zone = zone,
        )
        return AutoRename.rename(path, rules, serverMajorVersion)
    }

    /**
     * Port of Files' `FileStorageUtils.getInstantUploadFilePath`: remote folder, date subfolders, the file's subfolders
     * below the synced folder, and the file name, joined with "/" and repeated separators collapsed.
     *
     * @param filePath absolute local path of the file
     * @param syncedFolderLocalPath local path of the synced folder (stripped from [filePath]); null or empty keeps the
     *   whole local path
     * @param subFolderRule null with [subfolderByDate] gives no date folders, as Files' `when (null) -> ""`
     */
    @Suppress("LongParameterList")
    fun instantUploadFilePath(
        filePath: String,
        locale: Locale?,
        remotePath: String?,
        syncedFolderLocalPath: String?,
        dateTaken: Long,
        subfolderByDate: Boolean,
        subFolderRule: DateSubfolders?,
        zone: TimeZone = TimeZone.getDefault(),
    ): String {
        val datePath = if (subfolderByDate) subPathFromDate(dateTaken, locale, subFolderRule, zone) else ""
        val relativeSubfolderPath = parentPath(stripSyncedFolderPrefix(filePath, syncedFolderLocalPath))
        val name = filePath.substringAfterLast(SEPARATOR)
        return listOf(remotePath, datePath, relativeSubfolderPath, name)
            .joinToString(SEPARATOR)
            .replace(repeatedSeparators, SEPARATOR)
    }

    private fun subPathFromDate(date: Long, locale: Locale?, rule: DateSubfolders?, zone: TimeZone): String {
        if (date == 0L) return ""
        val pattern = when (rule) {
            DateSubfolders.YEAR -> "yyyy/"
            DateSubfolders.YEAR_MONTH -> "yyyy/MM/"
            DateSubfolders.YEAR_MONTH_DAY -> "yyyy/MM/dd/"
            DateSubfolders.NONE, null -> ""
        }
        // Files formats with the device's locale and time zone; kept so the folders are the same.
        return SimpleDateFormat(pattern, locale ?: Locale.getDefault())
            .apply { timeZone = zone }
            .format(Date(date))
    }

    private fun stripSyncedFolderPrefix(absolutePath: String, syncedFolderLocalPath: String?): String {
        if (syncedFolderLocalPath.isNullOrEmpty()) return absolutePath
        val prefix = syncedFolderLocalPath.removeSuffix(SEPARATOR)
        return when {
            absolutePath.startsWith(prefix) -> absolutePath.substring(prefix.length)
            absolutePath.startsWith(prefix, ignoreCase = true) -> absolutePath.substring(prefix.length)
            else -> SEPARATOR + absolutePath.substringAfterLast(SEPARATOR)
        }
    }

    /** `File(path).parentFile?.absolutePath.orEmpty()` for the paths above, without the file system. */
    private fun parentPath(path: String): String {
        val slash = path.lastIndexOf(SEPARATOR)
        return when {
            slash < 0 -> ""
            slash == 0 -> SEPARATOR
            path.startsWith(SEPARATOR) -> path.substring(0, slash)
            else -> SEPARATOR + path.substring(0, slash)
        }
    }
}
