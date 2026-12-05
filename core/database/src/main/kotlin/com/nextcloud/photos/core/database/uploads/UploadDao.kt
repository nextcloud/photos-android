/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.database.uploads

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface UploadDao {
    @Insert
    suspend fun insert(uploads: List<UploadEntity>): List<Long>

    @Update
    suspend fun update(upload: UploadEntity)

    @Query("SELECT * FROM uploads WHERE id = :id")
    suspend fun get(id: Long): UploadEntity?

    /** Newest first, for the transfers view. */
    @Query("SELECT * FROM uploads ORDER BY created_at DESC, id DESC")
    fun observeAll(): Flow<List<UploadEntity>>

    /** The next one to upload, oldest first, leaving out [skip] (waiting for a retry). */
    @Query("SELECT * FROM uploads WHERE state = :state AND id NOT IN (:skip) ORDER BY created_at, id LIMIT 1")
    suspend fun next(state: String, skip: List<Long>): UploadEntity?

    @Query("SELECT * FROM uploads WHERE state IN (:states)")
    suspend fun withStates(states: List<String>): List<UploadEntity>

    @Query("UPDATE uploads SET state = :to WHERE state = :from")
    suspend fun moveState(from: String, to: String): Int

    @Query("UPDATE uploads SET uploaded_bytes = :bytes WHERE id = :id")
    suspend fun setProgress(id: Long, bytes: Long)

    @Query("DELETE FROM uploads WHERE id IN (:ids)")
    suspend fun delete(ids: List<Long>)

    @Query("SELECT * FROM uploads WHERE account_id = :accountId")
    suspend fun forAccount(accountId: String): List<UploadEntity>

    @Query("DELETE FROM uploads WHERE account_id = :accountId")
    suspend fun deleteAccount(accountId: String)

    @Upsert
    suspend fun setDestination(destination: UploadDestinationEntity)

    @Query("SELECT folder FROM upload_destinations WHERE account_id = :accountId")
    suspend fun destination(accountId: String): String?

    @Query("DELETE FROM upload_destinations WHERE account_id = :accountId")
    suspend fun deleteDestination(accountId: String)
}
