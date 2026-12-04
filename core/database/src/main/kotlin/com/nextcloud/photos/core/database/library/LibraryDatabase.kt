/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.database.library

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

/** One per account (SPEC §4.3): files/accounts/<id>/library.db. */
@Database(
    entities = [
        MediaEntity::class,
        MediaFtsEntity::class,
        SyncStateEntity::class,
        OutboxEntity::class,
        MediaProbeEntity::class,
        MediaCaptureEntity::class,
    ],
    version = 3,
    exportSchema = true,
    // 2: media_probe (video durations, motion photos); 3: media_capture (capture time zones, TL-2)
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
@TypeConverters(LibraryConverters::class)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun mediaDao(): MediaDao

    abstract fun mediaProbeDao(): MediaProbeDao

    abstract fun mediaCaptureDao(): MediaCaptureDao

    abstract fun syncStateDao(): SyncStateDao

    abstract fun outboxDao(): OutboxDao

    companion object {
        const val FILE_NAME = "library.db"
    }
}

internal class LibraryConverters {
    @TypeConverter
    fun fromIds(ids: List<Long>?): String? = ids?.joinToString(",")

    @TypeConverter
    fun toIds(value: String?): List<Long>? = value?.split(',')?.filter { it.isNotEmpty() }?.map { it.toLong() }
}
