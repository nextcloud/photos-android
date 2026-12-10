/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.database

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nextcloud.photos.core.database.uploads.UploadsDatabase
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The upload queue keeps its rows across schema versions (SPEC §7.17). */
@RunWith(AndroidJUnit4::class)
class UploadsMigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), UploadsDatabase::class.java)

    /** 1 → 2 adds album_id (uploads into an album, SPEC §7.24): queued uploads stay, without an album. */
    @Test
    fun version1To2KeepsTheQueue() = runTest {
        helper.createDatabase(NAME, 1).use { db ->
            db.execSQL(
                """
                INSERT INTO uploads (id, account_id, source_uri, staged, name, mime_type, size, modified_at, folder,
                    state, uploaded_bytes, attempt, attempts, created_at)
                VALUES (3, 'a', 'content://picker/1', 0, 'a.jpg', 'image/jpeg', 10, 0, '/Photos', 'QUEUED', 0, 1, 0, 5)
                """.trimIndent(),
            )
        }
        helper.runMigrationsAndValidate(NAME, 2, true).close()

        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val database = Room.databaseBuilder(context, UploadsDatabase::class.java, NAME).build()
        try {
            val row = database.uploadDao().get(3)!!
            assertEquals("a.jpg", row.name)
            assertNull(row.albumId)
        } finally {
            database.close()
        }
    }

    /** 2 → 3 adds import_actions (library imports, SPEC §7.18.9): queued uploads stay, without actions. */
    @Test
    fun version2To3KeepsTheQueue() = runTest {
        helper.createDatabase(NAME, 2).use { db ->
            db.execSQL(
                """
                INSERT INTO uploads (id, account_id, source_uri, staged, name, mime_type, size, modified_at, folder,
                    state, uploaded_bytes, attempt, attempts, created_at, album_id)
                VALUES (4, 'a', 'content://picker/1', 0, 'b.jpg', 'image/jpeg', 10, 0, '/Photos', 'QUEUED', 0, 1, 0, 5, 7)
                """.trimIndent(),
            )
        }
        helper.runMigrationsAndValidate(NAME, 3, true).close()

        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val database = Room.databaseBuilder(context, UploadsDatabase::class.java, NAME).build()
        try {
            val row = database.uploadDao().get(4)!!
            assertEquals(7L, row.albumId)
            assertNull(row.importActions)
        } finally {
            database.close()
        }
    }

    private companion object {
        const val NAME = "uploads-migration-test"
    }
}
