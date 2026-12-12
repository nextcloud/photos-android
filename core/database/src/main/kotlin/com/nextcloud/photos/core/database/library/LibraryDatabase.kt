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
        BackupLedgerEntity::class,
        BackupVolumeEntity::class,
        BackupFolderEntity::class,
        FolderEntity::class,
        FolderItemEntity::class,
        TagEntity::class,
        TagMemberEntity::class,
        TagItemEntity::class,
        PlaceEntity::class,
        PersonEntity::class,
        PersonItemEntity::class,
        SimilarityEntity::class,
        ContentLabelEntity::class,
        ContentLabelFtsEntity::class,
        FamilyDecisionEntity::class,
        ContactBirthdayEntity::class,
        AlbumActivityEntity::class,
        AlbumActivityBaselineEntity::class,
    ],
    version = 20,
    exportSchema = true,
    // 2: media_probe (video durations, motion photos); 3: media_capture (capture time zones, TL-2);
    // 4: album, album_item, outbox.album_id (AL-1, AL-2); 5: offline_pin, offline_file (available offline, §7.19);
    // 6: album description, covers, change time (AL-1, AL-3, AL-7);
    // 7: backup_ledger, backup_volume, backup_folder (backup ledger, §7.18.3);
    // 8: album owner and collaborators (SH-1, SH-3);
    // 9: backup_ledger chunk_upload_id, chunk_size, uploaded_bytes (backup runs resume chunked uploads, §7.18.5);
    // 10: folder, folder_item (Folders and "Shared with you", FS-1, FS-2);
    // 11: tag, media_tag, tag_item (tags, TG-1…TG-3);
    // 12: place (the server's places, MP-2);
    // 13: person, person_item (people from Recognize, PE-1…PE-5);
    // 14: media_similarity (perceptual hashes and best-shot signals for similar shots, §7.15);
    // 15: ml_label, ml_label_fts (on-device labels and text for search, SR-7);
    // 17: family_decision (the family library's remembered decisions, §8);
    // 18: contact_birthday (birthdays from Contacts, §7.9)
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8),
        AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10),
        AutoMigration(from = 10, to = 11),
        AutoMigration(from = 11, to = 12),
        AutoMigration(from = 12, to = 13),
        AutoMigration(from = 13, to = 14),
        AutoMigration(from = 14, to = 15),
        AutoMigration(from = 15, to = 16),
        AutoMigration(from = 16, to = 17),
        AutoMigration(from = 17, to = 18),
        AutoMigration(from = 18, to = 19),
        AutoMigration(from = 19, to = 20),
    ],
)
@TypeConverters(LibraryConverters::class)
@Suppress("TooManyFunctions") // one accessor per DAO
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun mediaDao(): MediaDao

    abstract fun searchDao(): SearchDao

    abstract fun mediaProbeDao(): MediaProbeDao

    abstract fun mediaCaptureDao(): MediaCaptureDao

    abstract fun metadataDao(): MetadataDao

    abstract fun syncStateDao(): SyncStateDao

    abstract fun outboxDao(): OutboxDao

    abstract fun albumDao(): AlbumDao

    abstract fun albumItemDao(): AlbumItemDao

    abstract fun albumActivityDao(): AlbumActivityDao
    abstract fun offlineDao(): OfflineDao

    abstract fun backupLedgerDao(): BackupLedgerDao

    abstract fun folderDao(): FolderDao

    abstract fun tagDao(): TagDao
    abstract fun placeDao(): PlaceDao

    abstract fun personDao(): PersonDao

    abstract fun similarityDao(): SimilarityDao

    abstract fun contentLabelDao(): ContentLabelDao

    abstract fun yearReviewDao(): YearReviewDao

    abstract fun familyDao(): FamilyDao

    abstract fun contactBirthdayDao(): ContactBirthdayDao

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
