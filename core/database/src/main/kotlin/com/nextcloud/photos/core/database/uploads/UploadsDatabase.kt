/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.database.uploads

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * App-wide queue of manual uploads (SPEC §7.17). One database for all accounts, because the share sheet can upload to
 * any account and one worker sends them all; kept apart from the per-account library databases.
 */
@Database(
    entities = [UploadEntity::class, UploadDestinationEntity::class],
    version = 3,
    exportSchema = true,
    // 2: uploads into an album (album_id); 3: what a library import does after the upload (import_actions)
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
abstract class UploadsDatabase : RoomDatabase() {
    abstract fun uploadDao(): UploadDao

    companion object {
        const val NAME = "uploads.db"
    }
}
