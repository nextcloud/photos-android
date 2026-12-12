/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.database.library

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** Something new in a shared album (SH-9), found by comparing album listings. */
@Entity(tableName = "album_activity", indices = [Index(value = ["album_id", "seen"])])
data class AlbumActivityEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "album_id") val albumId: Long,
    val title: String,
    @ColumnInfo(name = "owner_name") val ownerName: String?,
    val added: Int,
    @ColumnInfo(name = "is_new_album") val isNewAlbum: Boolean,
    @ColumnInfo(name = "detected_at") val detectedAt: Long,
    val seen: Boolean = false,
)

/** Which kinds of album listing ("own", "shared") were seen once: the first only becomes the baseline. */
@Entity(tableName = "album_activity_baseline")
data class AlbumActivityBaselineEntity(@PrimaryKey val kind: String)

/** An unseen entry with what a link to its album needs. */
data class AlbumActivityRow(
    val id: Long,
    @ColumnInfo(name = "album_id") val albumId: Long,
    val title: String,
    @ColumnInfo(name = "owner_name") val ownerName: String?,
    val added: Int,
    @ColumnInfo(name = "is_new_album") val isNewAlbum: Boolean,
    @ColumnInfo(name = "detected_at") val detectedAt: Long,
    @ColumnInfo(name = "remote_name") val remoteName: String?,
    val owner: String?,
)

@Dao
interface AlbumActivityDao {
    @Query(
        """
        SELECT x.id, x.album_id, x.title, x.owner_name, x.added, x.is_new_album, x.detected_at, a.remote_name, a.owner
        FROM album_activity x JOIN album a ON a.id = x.album_id
        WHERE x.seen = 0 AND a.deleted = 0
        ORDER BY x.detected_at DESC, x.id DESC
        """,
    )
    fun observeUnseen(): Flow<List<AlbumActivityRow>>

    @Query("SELECT * FROM album_activity WHERE album_id = :albumId AND seen = 0 ORDER BY id DESC LIMIT 1")
    suspend fun latestUnseen(albumId: Long): AlbumActivityEntity?

    @Insert
    suspend fun insert(entry: AlbumActivityEntity): Long

    @Update
    suspend fun update(entry: AlbumActivityEntity)

    @Query("UPDATE album_activity SET seen = 1 WHERE album_id = :albumId AND seen = 0")
    suspend fun markSeen(albumId: Long)

    @Query("UPDATE album_activity SET seen = 1 WHERE seen = 0")
    suspend fun markAllSeen()

    /** Entries of albums that are gone, and seen ones older than [before]. */
    @Query(
        """
        DELETE FROM album_activity WHERE album_id NOT IN (SELECT id FROM album WHERE deleted = 0)
            OR (seen = 1 AND detected_at < :before)
        """,
    )
    suspend fun prune(before: Long)

    @Query("SELECT EXISTS(SELECT 1 FROM album_activity_baseline WHERE kind = :kind)")
    suspend fun hasBaseline(kind: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun setBaseline(baseline: AlbumActivityBaselineEntity)
}
