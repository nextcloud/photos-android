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
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RawQuery
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

/**
 * What the user did with a photo the family library suggested (SPEC §8, iOS `familyDecision`, migration
 * `v6-family-decisions`): `moved`, `copied` or `dismissed`; such a photo is never suggested again. No foreign key: a
 * moved photo may leave the index, and the decision must stay.
 *
 * @param decidedAt epoch seconds
 */
@Entity(tableName = "family_decision")
data class FamilyDecisionEntity(
    @PrimaryKey @ColumnInfo(name = "file_id") val fileId: Long,
    val decision: String,
    @ColumnInfo(name = "decided_at") val decidedAt: Long,
)

/** A photo's named person (Recognize), for the family members of suggestions. */
data class FilePerson(@ColumnInfo(name = "file_id") val fileId: Long, val name: String)

/** The family library's decisions and the queries of its suggestions (SPEC §8, as iOS `FamilyStore`). */
@Dao
interface FamilyDao {
    @Query("SELECT file_id FROM family_decision")
    suspend fun decidedFileIds(): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun record(decisions: List<FamilyDecisionEntity>)

    /** Forgets every decision (another family folder, or "Suggest Dismissed Photos Again"). */
    @Query("DELETE FROM family_decision")
    suspend fun forgetAll()

    @Query("SELECT COUNT(*) FROM family_decision WHERE decision = :decision")
    fun observeCount(decision: String): Flow<Int>

    /** Media rows chosen by a condition built in core/data (members' photos, days of the family folder). */
    @RawQuery
    suspend fun media(query: SupportSQLiteQuery): List<MediaEntity>

    /** The named people (not Recognize's numbered clusters) in [fileIds]. */
    @Query(
        """
        SELECT DISTINCT i.file_id, p.name FROM person_item i JOIN person p ON p.id = i.person_id
        WHERE i.file_id IN (:fileIds) AND p.name GLOB '*[^0-9]*'
        """,
    )
    suspend fun people(fileIds: List<Long>): List<FilePerson>

    /** The ids of [names]'s people, to read their photos. */
    @Query("SELECT id FROM person WHERE name IN (:names)")
    suspend fun personIds(names: List<String>): List<Long>
}
