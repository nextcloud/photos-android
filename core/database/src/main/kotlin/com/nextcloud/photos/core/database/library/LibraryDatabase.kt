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
        AlbumEntity::class,
        AlbumItemEntity::class,
        OfflinePinEntity::class,
        OfflineFileEntity::class,
    ],
    version = 6,
    exportSchema = true,
    // 2: media_probe (video durations, motion photos); 3: media_capture (capture time zones, TL-2);
    // 4: album, album_item, outbox.album_id (AL-1, AL-2); 5: offline_pin, offline_file (available offline, §7.19)
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
    ],
)
@TypeConverters(LibraryConverters::class)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun mediaDao(): MediaDao

    abstract fun mediaProbeDao(): MediaProbeDao

    abstract fun mediaCaptureDao(): MediaCaptureDao

    abstract fun syncStateDao(): SyncStateDao

    abstract fun outboxDao(): OutboxDao

    abstract fun albumDao(): AlbumDao

    abstract fun albumItemDao(): AlbumItemDao
    abstract fun offlineDao(): OfflineDao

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
