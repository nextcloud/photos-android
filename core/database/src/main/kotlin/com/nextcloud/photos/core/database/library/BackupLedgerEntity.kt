/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.database.library

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * The backup ledger (SPEC §7.18.3): one row per device photo or video in a backed-up folder, in the library database of
 * the account it is backed up to. [state] is a `BackupState`, [matchedBy] a `BackupMatch`, [skipReason] a
 * `BackupSkipReason` (core/model), stored by name.
 *
 * [mediaStoreId] is unique while MediaStore keeps its version; when the media database is rebuilt, rows of files on
 * the server lose it (null) until the same file shows again. [generation] is MediaStore's `GENERATION_MODIFIED`
 * (Android 11+). [chunkUploadId], [chunkSize] and [uploadedBytes] belong to the upload in progress (§7.18.5).
 */
@Entity(
    tableName = "backup_ledger",
    indices = [
        Index(value = ["media_store_id"], unique = true),
        Index(value = ["state"]),
        Index(value = ["volume", "relative_path", "display_name"]),
    ],
)
data class BackupLedgerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "media_store_id") val mediaStoreId: Long?,
    val volume: String,
    @ColumnInfo(name = "relative_path") val relativePath: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "mime_type") val mimeType: String?,
    val video: Boolean,
    val size: Long,
    @ColumnInfo(name = "date_taken") val dateTaken: Long?,
    @ColumnInfo(name = "date_modified") val dateModified: Long,
    @ColumnInfo(name = "date_added") val dateAdded: Long,
    @ColumnInfo(name = "generation_added") val generationAdded: Long?,
    @ColumnInfo(name = "generation") val generation: Long?,
    val folder: String,
    @ColumnInfo(name = "exif_date_time") val exifDateTime: String?,
    @ColumnInfo(name = "content_hash") val contentHash: String?,
    val state: String,
    @ColumnInfo(name = "skip_reason") val skipReason: String?,
    @ColumnInfo(name = "remote_path") val remotePath: String?,
    @ColumnInfo(name = "remote_file_id") val remoteFileId: Long?,
    @ColumnInfo(name = "remote_etag") val remoteEtag: String?,
    @ColumnInfo(name = "matched_by") val matchedBy: String?,
    val attempts: Int,
    @ColumnInfo(name = "last_error") val lastError: String?,
    val present: Boolean,
    @ColumnInfo(name = "first_seen") val firstSeen: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    /** The chunked upload (v2) in progress for this file, so it resumes after the process died (SPEC §7.18.5). */
    @ColumnInfo(name = "chunk_upload_id") val chunkUploadId: String? = null,
    @ColumnInfo(name = "chunk_size") val chunkSize: Long? = null,
    /** Bytes the server has of the upload in progress, for the progress after a resume. */
    @ColumnInfo(name = "uploaded_bytes", defaultValue = "0") val uploadedBytes: Long = 0,
)

/** Where the backup passes over one MediaStore volume stand (SPEC §7.18.3). */
@Entity(tableName = "backup_volume")
data class BackupVolumeEntity(
    @PrimaryKey val volume: String,
    /** `MediaStore.getVersion`: another version means a rebuilt media database with new ids. */
    val version: String,
    /** `MediaStore.getGeneration` taken before the last pass read anything (Android 11+). */
    val generation: Long?,
    val scope: String,
    @ColumnInfo(name = "full_scan_at") val fullScanAt: Long,
)

/** When the backup of a device folder began, in seconds: what MediaStore added up to then is "existing". */
@Entity(tableName = "backup_folder", primaryKeys = ["volume", "relative_path"])
data class BackupFolderEntity(
    val volume: String,
    /** Lower case, with a trailing slash. */
    @ColumnInfo(name = "relative_path") val relativePath: String,
    val since: Long,
)
