/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import kotlinx.serialization.Serializable

/**
 * What the user chose for backup of one account (SPEC §7.18.1, §7.18.2). Stored per account on the device as JSON;
 * unknown fields are ignored when reading.
 *
 * The ledger (SPEC §7.18.3) and duplicate protection (§7.18.4) read them to know which files to keep and where they
 * go, the runs (§7.18.5) when and how to upload them.
 *
 * @param wanted the user chose "Start backup" in the setup or turned backup on in Settings
 * @param setUp the setup step was gone through (or skipped with "Not now") for this account
 * @param folders the device folders the user has seen, switched on or off; folders missing here use the defaults
 */
@Serializable
data class BackupSettings(
    val wanted: Boolean = false,
    val setUp: Boolean = false,
    val folders: List<BackupFolder> = emptyList(),
    /** Videos only on unmetered networks (default on, SPEC §7.18.2). */
    val wifiOnlyVideos: Boolean = true,
    /** Photos only on unmetered networks (default off). */
    val wifiOnlyPhotos: Boolean = false,
    /** Only while charging (default off). */
    val chargingOnly: Boolean = false,
    /** Also the photos already on the device when backup starts, not only new ones from then on (default on). */
    val uploadExisting: Boolean = true,
    /**
     * Also back up edited copies. Android has no separate edited resource: an edit in another app is a new file in
     * the same or another folder, so this only decides whether such copies are kept out (SPEC §7.18.2).
     */
    val includeEdited: Boolean = true,
    /** The user paused backup (notification, Quick Settings tile); it waits until resumed (SPEC §7.18.5). */
    val paused: Boolean = false,
    /** Photos of this device that are not backed up yet show in the Library with a badge (SPEC §7.18.7; default on). */
    val showInLibrary: Boolean = true,
) {
    /** The settings of [folder]; a folder never seen gets the defaults (Camera on, others off). */
    fun folder(folder: DeviceFolder): BackupFolder =
        folders.firstOrNull { it.matches(folder) } ?: BackupFolder.defaultFor(folder)

    /** These settings with [folder] replaced (or added). */
    fun withFolder(folder: BackupFolder): BackupSettings =
        copy(folders = folders.filterNot { it.sameFolder(folder) } + folder)
}

/**
 * Settings of one device folder (a MediaStore bucket) as the Files app keeps them for its auto upload (`SyncedFolder`),
 * so the same photo gets the same remote path whichever app uploads it (SPEC §7.18.2).
 *
 * @param volume MediaStore volume ("external_primary" for the phone's storage, otherwise an SD card)
 * @param relativePath MediaStore `RELATIVE_PATH` of the folder, with a trailing slash ("DCIM/Camera/")
 * @param name the folder's name as MediaStore shows it (`BUCKET_DISPLAY_NAME`, "Camera")
 * @param remotePath the server folder, below the user's files ("/InstantUpload/Camera")
 */
@Serializable
data class BackupFolder(
    val volume: String = DeviceFolder.PRIMARY_VOLUME,
    val relativePath: String,
    val name: String,
    val enabled: Boolean,
    val photos: Boolean = true,
    val videos: Boolean = true,
    val remotePath: String = defaultRemotePath(name),
    val dateSubfolders: DateSubfolders = DateSubfolders.NONE,
    /** The remote folder and its layout were taken from what the Files app uploaded (SPEC §7.18.2). */
    val sameAsFilesApp: Boolean = false,
) {
    fun matches(folder: DeviceFolder): Boolean =
        volume == folder.volume && relativePath.equals(folder.relativePath, ignoreCase = true)

    fun sameFolder(other: BackupFolder): Boolean =
        volume == other.volume && relativePath.equals(other.relativePath, ignoreCase = true)

    companion object {
        /** The Files app's default auto upload folder (`R.string.instant_upload_path`). */
        const val FILES_INSTANT_UPLOAD = "/InstantUpload"

        /** Files' default remote folder for a device folder: "/InstantUpload/<local folder name>". */
        fun defaultRemotePath(name: String): String = "$FILES_INSTANT_UPLOAD/$name"

        /** Camera (`DCIM/Camera`) is on by default, every other folder off (SPEC §7.18.2). */
        fun defaultFor(folder: DeviceFolder): BackupFolder = BackupFolder(
            volume = folder.volume,
            relativePath = folder.relativePath,
            name = folder.name,
            enabled = folder.isCamera,
        )
    }
}

/**
 * Subfolders by capture date, as the Files app's "Use subfolders" with its `SubFolderRule`. Off by default as in Files;
 * when switched on, year/month is the default rule (SPEC §7.18.2).
 */
@Serializable
enum class DateSubfolders {
    NONE,
    YEAR,
    YEAR_MONTH,
    YEAR_MONTH_DAY,
}

/**
 * A folder on the device that holds photos or videos (a MediaStore bucket).
 *
 * @param relativePath MediaStore `RELATIVE_PATH` with a trailing slash ("DCIM/Camera/")
 */
data class DeviceFolder(
    val volume: String = PRIMARY_VOLUME,
    val relativePath: String,
    val name: String,
    val photoCount: Int = 0,
    val videoCount: Int = 0,
) {
    val isCamera: Boolean
        get() = volume == PRIMARY_VOLUME && relativePath.trimEnd('/').equals(CAMERA, ignoreCase = true)

    companion object {
        const val PRIMARY_VOLUME = "external_primary"
        const val CAMERA = "DCIM/Camera"
    }
}

/**
 * The server's rules for file names (capabilities `files.forbidden_filename*`, `files.windows_compatible_filenames`),
 * which the Files app applies to auto upload paths with its `AutoRename` (SPEC §7.18.2).
 */
@Serializable
data class FilenameRules(
    val forbiddenCharacters: List<String> = emptyList(),
    val forbiddenExtensions: List<String> = emptyList(),
    val forbiddenNames: List<String> = emptyList(),
    val forbiddenBaseNames: List<String> = emptyList(),
    /** `files.windows_compatible_filenames`; decides on Nextcloud 32 and newer whether the rules apply. */
    val windowsCompatible: Boolean = false,
)
