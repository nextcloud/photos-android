/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.database.library

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Something the user made available offline (SPEC §7.19, as iOS `offlinePin`): a file ([KIND_FILE], from a selection
 * or the viewer) or an album ([KIND_ALBUM], AL-8: its photos as the server lists them); people and places join with
 * their features. No foreign key: a pin outlives a re-read of
 * the index, and the offline pass drops pins of files the index no longer has.
 */
@Entity(tableName = "offline_pin", primaryKeys = ["kind", "target_id"])
data class OfflinePinEntity(
    val kind: String,
    @ColumnInfo(name = "target_id") val targetId: Long,
    @ColumnInfo(name = "created_at") val createdAt: Long,
) {
    companion object {
        const val KIND_FILE = "FILE"
        const val KIND_ALBUM = "ALBUM"
    }
}

/**
 * A copy kept on the device for offline use (as iOS `offlineFile`): [fileName] inside the account's offline folder
 * (relative, so a restored app finds it), the version ([etag]) and [quality] ("ORIGINALS" or "LARGE_PREVIEWS").
 */
@Entity(tableName = "offline_file")
data class OfflineFileEntity(
    @PrimaryKey @ColumnInfo(name = "file_id") val fileId: Long,
    val etag: String,
    val quality: String,
    @ColumnInfo(name = "file_name") val fileName: String,
    val bytes: Long,
    @ColumnInfo(name = "downloaded_at") val downloadedAt: Long,
)
