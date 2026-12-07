/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/**
 * The state of a device photo or video in the backup ledger (SPEC §7.18.3), the same states as iOS:
 * `pending → reconciling → matched | queued → uploading → uploaded | failed | skipped`.
 */
enum class BackupState {
    /** Found on the device, not looked for on the server yet. */
    PENDING,

    /** The server is being asked whether it has the file (§7.18.4). */
    RECONCILING,

    /** The server has the file already; [BackupMatch] says how it was found. */
    MATCHED,

    /** Not on the server: waits for its upload. */
    QUEUED,

    UPLOADING,
    UPLOADED,

    /** The last attempt failed (`attempts`, `lastError`); tried again later. */
    FAILED,

    /** Not backed up by choice ([BackupSkipReason]). */
    SKIPPED,
    ;

    /** The file is on the server: it is safe, and a re-scan never uploads it again. */
    val isOnServer: Boolean get() = this == MATCHED || this == UPLOADED
}

/** How the server's copy of a [BackupState.MATCHED] file was found, the layers of SPEC §7.18.4 (as iOS `matchedBy`). */
enum class BackupMatch {
    /** Layer 1: this app uploaded it before (for example under another MediaStore id). */
    OWN_UPLOAD,

    /** Layer 2: the Files app's auto upload folder on the server has it. */
    FILES_APP,

    /** Layer 3: the Files-compatible remote path exists with the same size. */
    REMOTE_PATH,

    /** Layer 4: a server checksum (`oc:checksums`). */
    SERVER_HASH,

    /** Layer 4: same capture time and size. */
    SERVER_TIME_SIZE,

    /** Layer 4: same capture time and name. */
    SERVER_TIME_NAME,

    /** Layer 5: the destination existed when uploading (`If-None-Match: *`). */
    DESTINATION,

    /** The user said so. */
    USER,
}

/** Why a file is [BackupState.SKIPPED]. */
enum class BackupSkipReason {
    /** It was in its folder before backup of the folder began, and "Upload existing photos" is off (SPEC §7.18.2). */
    EXISTING,
}

/**
 * A photo or video as MediaStore describes it (SPEC §7.18.3).
 *
 * @param id MediaStore `_ID`, unique in the device's external media database while its [MediaStoreCursor.version] stays
 * @param volume MediaStore `VOLUME_NAME` ("external_primary", or an SD card's id)
 * @param relativePath `RELATIVE_PATH` with a trailing slash ("DCIM/Camera/")
 * @param dateTaken `DATE_TAKEN` in milliseconds, null when unknown
 * @param dateModified `DATE_MODIFIED` in seconds
 * @param dateAdded `DATE_ADDED` in seconds
 * @param generationAdded `GENERATION_ADDED` (Android 11+), null before
 * @param generationModified `GENERATION_MODIFIED` (Android 11+), null before
 * @param favorite `IS_FAVORITE` (Android 11+; false before), for "Free up space" (SPEC §7.18.8)
 */
data class DeviceMedia(
    val id: Long,
    val volume: String,
    val relativePath: String,
    val displayName: String,
    val mimeType: String?,
    val video: Boolean,
    val size: Long,
    val dateTaken: Long?,
    val dateModified: Long,
    val dateAdded: Long,
    val generationAdded: Long? = null,
    val generationModified: Long? = null,
    val favorite: Boolean = false,
)

/**
 * The few columns a pass compares with the ledger to find what changed, for every file of the backed-up folders.
 */
data class DeviceMediaKey(
    val id: Long,
    val relativePath: String,
    val displayName: String,
    val size: Long,
    val dateModified: Long,
    val generationModified: Long? = null,
)

/**
 * Where a pass over a MediaStore volume stands: `MediaStore.getVersion` changes when the media database is rebuilt
 * (all ids are new then), `MediaStore.getGeneration` grows with every change (Android 11+, null before).
 */
data class MediaStoreCursor(val version: String, val generation: Long?)

/**
 * One row of the backup ledger (SPEC §7.18.3): a device file in a backed-up folder, what is known about its copy on the
 * server, and where it stands.
 *
 * @param mediaStoreId null for a file that is on the server but whose MediaStore row is gone with a rebuilt media
 *   database; it gets its new id when the same file shows again
 * @param folder `RELATIVE_PATH` of the backed-up folder the file belongs to (a folder takes its subfolders along)
 * @param exifDateTime the EXIF `DateTime` that dates the remote path's subfolders (as the Files app), "" when the file
 *   has none, null when not read (only read when the folder has date subfolders)
 * @param contentHash SHA-256 of the file (hex), computed lazily when duplicate protection or "Free up space" needs it,
 *   null again when the file changes
 * @param present the file is on the device in a backed-up folder; a file on the server keeps its row when it is gone
 * @param chunkUploadId the chunked upload in progress (SPEC §7.18.5), kept so it resumes after the process died
 * @param chunkSize the chunk size of that upload
 * @param uploadedBytes bytes of that upload the server has
 */
data class BackupLedgerItem(
    val mediaStoreId: Long?,
    val volume: String,
    val relativePath: String,
    val displayName: String,
    val mimeType: String?,
    val video: Boolean,
    val size: Long,
    val dateTaken: Long?,
    val dateModified: Long,
    val dateAdded: Long,
    val generationAdded: Long?,
    val generationModified: Long?,
    val folder: String,
    val exifDateTime: String? = null,
    val contentHash: String? = null,
    val state: BackupState,
    val skipReason: BackupSkipReason? = null,
    val remotePath: String?,
    val remoteFileId: Long? = null,
    val remoteEtag: String? = null,
    val matchedBy: BackupMatch? = null,
    val attempts: Int = 0,
    val lastError: String? = null,
    val present: Boolean = true,
    val firstSeen: Long,
    val updatedAt: Long,
    val chunkUploadId: String? = null,
    val chunkSize: Long? = null,
    val uploadedBytes: Long = 0,
    /** The ledger's own key; 0 for a row not stored yet. */
    val rowId: Long = 0,
)
