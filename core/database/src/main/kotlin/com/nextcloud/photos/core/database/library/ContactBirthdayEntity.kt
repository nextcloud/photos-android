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
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * A birthday read from the user's Nextcloud Contacts (SPEC §7.9, iOS §22.3 `contactBirthday`): only what birthdays
 * need, replaced at each read, deleted when "Birthdays from Contacts" is turned off. Never written back.
 */
@Entity(tableName = "contact_birthday")
data class ContactBirthdayEntity(
    @PrimaryKey val uid: String,
    val name: String,
    @ColumnInfo(name = "given_name") val givenName: String?,
    /** The nicknames, one per line. */
    val nicknames: String,
    val month: Int,
    val day: Int,
    val year: Int?,
)

/** A named person's photo (a person may have several faces in one photo: once). */
data class PersonPhotoRow(val name: String, @ColumnInfo(name = "file_id") val fileId: Long)

@Dao
interface ContactBirthdayDao {
    @Query("SELECT * FROM contact_birthday ORDER BY month, day, name")
    fun observeAll(): Flow<List<ContactBirthdayEntity>>

    @Query("SELECT * FROM contact_birthday ORDER BY month, day, name")
    suspend fun all(): List<ContactBirthdayEntity>

    @Query("DELETE FROM contact_birthday")
    suspend fun deleteAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(birthdays: List<ContactBirthdayEntity>)

    /** Replaces the stored birthdays with what was just read. */
    @Transaction
    suspend fun replace(birthdays: List<ContactBirthdayEntity>) {
        deleteAll()
        insert(birthdays)
    }

    /** The photos of every person by name, as far as they were read (birthday memories). */
    @Query(
        """
        SELECT DISTINCT p.name AS name, i.file_id AS file_id FROM person_item i JOIN person p ON p.id = i.person_id
        """,
    )
    fun observePersonPhotos(): Flow<List<PersonPhotoRow>>
}
