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

/** The device folders of the backup setup and settings (SPEC §7.18.2). */
object BackupFolders {
    /**
     * An enabled folder that already includes [folder], because [folder] lies below it: as in the Files app, a backed
     * up folder takes its subfolders along (their path below it is kept on the server).
     */
    fun includedIn(folder: DeviceFolder, settings: BackupSettings, all: List<DeviceFolder>): BackupFolder? =
        all.asSequence()
            .filter { it.volume == folder.volume && it.relativePath.length < folder.relativePath.length }
            .filter { folder.relativePath.startsWith(it.relativePath, ignoreCase = true) }
            .map { settings.folder(it) }
            .filter { it.enabled }
            .minByOrNull { it.relativePath.length }

    /** The folders in the order the setup lists them: Camera first, then by name. */
    fun ordered(folders: List<DeviceFolder>): List<DeviceFolder> = folders.sortedWith(
        compareBy<DeviceFolder> {
            !it.isCamera
        }.thenBy { it.name.lowercase() }.thenBy { it.relativePath },
    )
}

/**
 * Guesses the date subfolders the Files app used in a remote folder from the names of its subfolders ("2026" →
 * "12" → "05"), so "Use the same folder" also keeps Files' layout. The user sees and can change the result.
 */
object FilesFolderLayout {
    private val year = Regex("""\d{4}""")
    private val twoDigits = Regex("""\d{2}""")

    /**
     * @param subfolders the names of the subfolders of a remote folder (one listing per call)
     */
    suspend fun guess(remoteFolder: String, subfolders: suspend (String) -> List<String>): DateSubfolders {
        val folder = remoteFolder.trimEnd('/')
        val years = subfolders(folder).filter { year.matches(it) }
        val latestYear = years.maxOrNull() ?: return DateSubfolders.NONE
        val months = subfolders("$folder/$latestYear").filter { twoDigits.matches(it) }
        val latestMonth = months.maxOrNull() ?: return DateSubfolders.YEAR
        val days = subfolders("$folder/$latestYear/$latestMonth").filter { twoDigits.matches(it) }
        return if (days.isEmpty()) DateSubfolders.YEAR_MONTH else DateSubfolders.YEAR_MONTH_DAY
    }
}
