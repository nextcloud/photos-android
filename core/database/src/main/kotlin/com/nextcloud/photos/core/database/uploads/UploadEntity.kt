/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.database.uploads

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One file of a manual upload (SPEC §7.17). Kept until the user clears finished uploads, so the transfers view can
 * show them and the worker can resume after the process died.
 *
 * @param sourceUri content URI the file is read from (a persisted picker or document permission), or a file URI of a
 *   copy in the app's staging folder (shared files, whose permission ends with the share)
 * @param staged the source is the app's own copy and is deleted when the upload finishes
 * @param modifiedAt capture or modification time of the source (epoch seconds), sent as X-OC-MTime; 0 when unknown
 * @param chunkUploadId the chunked upload folder on the server, kept to resume (iOS ChunkedUploadDriver)
 * @param chunkSize the chunk size the upload was started with; a resume keeps it
 * @param attempt name attempt for collisions (1 = the original name, 2 = "name (2)", …)
 * @param albumId the album (its id in the account's library database) the file is added to once uploaded (AL-4, a
 *   drop onto an album, SPEC §7.24); null for a plain upload
 * @param importActions what a library import does once the file is on the server (SPEC §7.18.9: favourite, caption
 *   as a comment, position, albums), as JSON; null for other uploads
 */
@Entity(tableName = "uploads", indices = [Index("account_id"), Index("state")])
data class UploadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "account_id") val accountId: String,
    @ColumnInfo(name = "source_uri") val sourceUri: String,
    val staged: Boolean,
    val name: String,
    @ColumnInfo(name = "mime_type") val mimeType: String,
    val size: Long,
    @ColumnInfo(name = "modified_at") val modifiedAt: Long,
    val folder: String,
    val state: String,
    @ColumnInfo(name = "uploaded_bytes") val uploadedBytes: Long = 0,
    @ColumnInfo(name = "remote_path") val remotePath: String? = null,
    @ColumnInfo(name = "chunk_upload_id") val chunkUploadId: String? = null,
    @ColumnInfo(name = "chunk_size") val chunkSize: Long? = null,
    val attempt: Int = 1,
    val attempts: Int = 0,
    val error: String? = null,
    @ColumnInfo(name = "file_id") val fileId: Long? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "finished_at") val finishedAt: Long? = null,
    @ColumnInfo(name = "album_id") val albumId: Long? = null,
    @ColumnInfo(name = "import_actions") val importActions: String? = null,
)

/** The upload folder last chosen for an account (SPEC §7.17: default the Photos upload folder, then remembered). */
@Entity(tableName = "upload_destinations")
data class UploadDestinationEntity(
    @PrimaryKey @ColumnInfo(name = "account_id") val accountId: String,
    val folder: String,
)
