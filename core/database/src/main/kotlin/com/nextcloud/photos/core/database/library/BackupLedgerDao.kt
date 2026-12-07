/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.database.library

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** What a pass compares with MediaStore, for every row of a volume that is on the device. */
data class BackupLedgerKeyRow(
    @ColumnInfo(name = "media_store_id") val mediaStoreId: Long,
    @ColumnInfo(name = "relative_path") val relativePath: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    val size: Long,
    @ColumnInfo(name = "date_modified") val dateModified: Long,
    val generation: Long?,
)

data class BackupStateCount(val state: String, val count: Int)

/** How many files of a backed-up folder are in a state (the backup screen's folder list, SPEC §7.18.6). */
data class BackupFolderStateCount(val folder: String, val state: String, val count: Int)

/** How many files wait for their upload and how many bytes they have. */
data class BackupQueueSize(val count: Int, val bytes: Long)

/** The backup ledger (SPEC §7.18.3). */
@Suppress("TooManyFunctions")
@Dao
interface BackupLedgerDao {
    @Query(
        """SELECT media_store_id, relative_path, display_name, size, date_modified, generation FROM backup_ledger
        WHERE volume = :volume AND present = 1 AND media_store_id IS NOT NULL""",
    )
    suspend fun keys(volume: String): List<BackupLedgerKeyRow>

    @Query("SELECT * FROM backup_ledger WHERE media_store_id IN (:ids)")
    suspend fun byMediaStoreIds(ids: List<Long>): List<BackupLedgerEntity>

    @Query("SELECT * FROM backup_ledger WHERE media_store_id = :id")
    suspend fun byMediaStoreId(id: Long): BackupLedgerEntity?

    /** A row on the server whose file is gone, that may be [displayName] showing again under a new id. */
    @Query(
        """SELECT * FROM backup_ledger WHERE volume = :volume AND relative_path = :relativePath
        AND display_name = :displayName AND size = :size AND present = 0 AND state IN ('UPLOADED', 'MATCHED')
        ORDER BY updated_at DESC LIMIT 1""",
    )
    suspend fun goneOnServer(volume: String, relativePath: String, displayName: String, size: Long): BackupLedgerEntity?

    @Query("SELECT COUNT(*) FROM backup_ledger WHERE present = 0 AND state IN ('UPLOADED', 'MATCHED')")
    suspend fun goneOnServerCount(): Int

    /** Rows that wait (not on the server) of [volume], [limit] at a time after [afterId]. */
    @Query(
        """SELECT * FROM backup_ledger WHERE volume = :volume AND present = 1
        AND state NOT IN ('UPLOADED', 'MATCHED') AND id > :afterId ORDER BY id LIMIT :limit""",
    )
    suspend fun waiting(volume: String, afterId: Long, limit: Int): List<BackupLedgerEntity>

    /**
     * Rows that duplicate protection has not decided yet (SPEC §7.18.4), oldest modification first, [limit] at a time
     * after the row ([afterModified], [afterId]); a pass that was interrupted leaves `RECONCILING` rows, taken again.
     */
    @Query(
        """SELECT * FROM backup_ledger WHERE present = 1 AND media_store_id IS NOT NULL
        AND state IN ('PENDING', 'RECONCILING')
        AND (date_modified > :afterModified OR (date_modified = :afterModified AND id > :afterId))
        ORDER BY date_modified, id LIMIT :limit""",
    )
    suspend fun undecided(afterModified: Long, afterId: Long, limit: Int): List<BackupLedgerEntity>

    /** Rows on the server with one of [sizes] bytes: the own ledger of duplicate protection (layer 1). */
    @Query("SELECT * FROM backup_ledger WHERE state IN ('UPLOADED', 'MATCHED') AND size IN (:sizes)")
    suspend fun onServerWithSizes(sizes: List<Long>): List<BackupLedgerEntity>

    /** The files on the device that are on the server: what "Free up space" may offer (SPEC §7.18.8). */
    @Query(
        """SELECT * FROM backup_ledger WHERE present = 1 AND media_store_id IS NOT NULL
        AND state IN ('UPLOADED', 'MATCHED') ORDER BY COALESCE(date_taken, date_modified * 1000) DESC, id DESC""",
    )
    suspend fun onServerOnDevice(): List<BackupLedgerEntity>

    @Query("SELECT * FROM backup_ledger WHERE id IN (:ids)")
    suspend fun byIds(ids: List<Long>): List<BackupLedgerEntity>

    /** Rows of files on volumes no backed-up folder is on any more. */
    @Query("SELECT * FROM backup_ledger WHERE present = 1 AND volume NOT IN (:volumes)")
    suspend fun outside(volumes: List<String>): List<BackupLedgerEntity>

    /**
     * The files to upload (SPEC §7.18.5): queued, or left `UPLOADING` by a run that was stopped (the process died);
     * oldest modification first, as duplicate protection decided them, after the row ([afterModified], [afterId]).
     */
    @Query(
        """SELECT * FROM backup_ledger WHERE present = 1 AND media_store_id IS NOT NULL
        AND state IN ('QUEUED', 'UPLOADING')
        AND (date_modified > :afterModified OR (date_modified = :afterModified AND id > :afterId))
        ORDER BY date_modified, id LIMIT 1""",
    )
    suspend fun nextToUpload(afterModified: Long, afterId: Long): BackupLedgerEntity?

    /** What waits for its upload now. */
    @Query(
        """SELECT COUNT(*) AS count, COALESCE(SUM(size), 0) AS bytes FROM backup_ledger WHERE present = 1
        AND media_store_id IS NOT NULL AND state IN ('QUEUED', 'UPLOADING')""",
    )
    suspend fun queueSize(): BackupQueueSize

    /** "Back up now" tries the failed files again (SPEC §7.18.6): they wait for their upload, with new attempts. */
    @Query(
        """UPDATE backup_ledger SET state = 'QUEUED', attempts = 0, updated_at = :now WHERE state = 'FAILED'
        AND present = 1 AND media_store_id IS NOT NULL""",
    )
    suspend fun retryFailed(now: Long): Int

    @Upsert
    suspend fun upsert(rows: List<BackupLedgerEntity>)

    @Query("DELETE FROM backup_ledger WHERE id IN (:ids)")
    suspend fun delete(ids: List<Long>)

    /** Upserts and deletes of one batch in one transaction, so an interrupted pass leaves a consistent ledger. */
    @Transaction
    suspend fun apply(upserts: List<BackupLedgerEntity>, deletes: List<Long>) {
        if (deletes.isNotEmpty()) delete(deletes)
        // A row that takes over a MediaStore id must not meet another row with it.
        val ids = upserts.mapNotNull { it.mediaStoreId }
        if (ids.isNotEmpty()) {
            val keep = upserts.map { it.id }.toSet()
            byMediaStoreIds(ids).filter { it.id !in keep }.forEach { clash ->
                if (clash.state == "UPLOADED" || clash.state == "MATCHED") {
                    upsert(listOf(clash.copy(mediaStoreId = null, present = false)))
                } else {
                    delete(listOf(clash.id))
                }
            }
        }
        if (upserts.isNotEmpty()) upsert(upserts)
    }

    /**
     * MediaStore of [volume] was rebuilt: every id is new. Rows that wait go (the pass finds their files again), rows
     * on the server stay without their id until the same file shows again.
     */
    @Transaction
    suspend fun forgetIds(volume: String) {
        deleteWaiting(volume)
        detachIds(volume)
    }

    @Query("DELETE FROM backup_ledger WHERE volume = :volume AND state NOT IN ('UPLOADED', 'MATCHED')")
    suspend fun deleteWaiting(volume: String)

    @Query("UPDATE backup_ledger SET media_store_id = NULL, present = 0 WHERE volume = :volume")
    suspend fun detachIds(volume: String)

    /** Stores the SHA-256 of a file, unless it changed since it was read. */
    @Query(
        """UPDATE backup_ledger SET content_hash = :hash WHERE media_store_id = :id AND size = :size
        AND date_modified = :dateModified""",
    )
    suspend fun setContentHash(id: Long, hash: String, size: Long, dateModified: Long): Int

    @Query("SELECT * FROM backup_ledger ORDER BY id")
    suspend fun all(): List<BackupLedgerEntity>

    @Query("SELECT state, COUNT(*) AS count FROM backup_ledger WHERE present = 1 GROUP BY state")
    fun observeCounts(): Flow<List<BackupStateCount>>

    @Query("SELECT folder, state, COUNT(*) AS count FROM backup_ledger WHERE present = 1 GROUP BY folder, state")
    fun observeFolderCounts(): Flow<List<BackupFolderStateCount>>

    /**
     * The files on the device that are not on the server and not left out by choice (SPEC §7.18.6, §7.18.7): waiting,
     * being looked for or uploaded, or failed; newest first.
     */
    @Query(
        """SELECT * FROM backup_ledger WHERE present = 1 AND media_store_id IS NOT NULL
        AND state IN ('PENDING', 'RECONCILING', 'QUEUED', 'UPLOADING', 'FAILED')
        ORDER BY COALESCE(date_taken, date_modified * 1000) DESC, id DESC""",
    )
    fun observeNotBackedUp(): Flow<List<BackupLedgerEntity>>

    /** The files whose upload failed, newest first (the backup screen's list with the reasons, SPEC §7.18.6). */
    @Query(
        """SELECT * FROM backup_ledger WHERE present = 1 AND media_store_id IS NOT NULL AND state = 'FAILED'
        ORDER BY updated_at DESC, id DESC""",
    )
    fun observeFailed(): Flow<List<BackupLedgerEntity>>

    @Query("SELECT * FROM backup_ledger WHERE media_store_id = :id")
    fun observeByMediaStoreId(id: Long): Flow<BackupLedgerEntity?>

    /** "Back up now" on chosen files: the failed ones among them wait for their upload again, with new attempts. */
    @Query(
        """UPDATE backup_ledger SET state = 'QUEUED', attempts = 0, updated_at = :now WHERE state = 'FAILED'
        AND present = 1 AND media_store_id IN (:ids)""",
    )
    suspend fun retry(ids: List<Long>, now: Long): Int

    @Query("SELECT * FROM backup_volume WHERE volume = :volume")
    suspend fun volume(volume: String): BackupVolumeEntity?

    @Upsert
    suspend fun upsertVolume(volume: BackupVolumeEntity)

    @Query("SELECT * FROM backup_folder")
    suspend fun folders(): List<BackupFolderEntity>

    @Upsert
    suspend fun upsertFolders(folders: List<BackupFolderEntity>)
}
