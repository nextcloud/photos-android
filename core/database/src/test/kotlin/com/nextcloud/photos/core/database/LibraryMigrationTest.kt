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
import com.nextcloud.photos.core.database.library.AlbumEntity
import com.nextcloud.photos.core.database.library.LibraryDatabase
import com.nextcloud.photos.core.database.library.MediaCaptureEntity
import com.nextcloud.photos.core.database.library.OfflineFileEntity
import com.nextcloud.photos.core.database.library.OfflinePinEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The library index keeps its rows across schema versions (SPEC §5.3). */
@RunWith(AndroidJUnit4::class)
class LibraryMigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), LibraryDatabase::class.java)

    /** 2 → 3 adds media_capture (TL-2): the index stays, the capture offsets are read again. */
    @Test
    fun version2To3KeepsTheIndexAndAddsCaptureOffsets() = runTest {
        helper.createDatabase(NAME, 2).use { db ->
            db.execSQL(
                """
                INSERT INTO media (file_id, path, name, mime_type, kind, size, etag, modified_time, upload_time,
                    capture_time, width, height, latitude, longitude, place, place_country, favorite, permissions,
                    mount_type, owner_id, has_preview, blur_hash, live_photo_peer, is_live_photo_video, caption,
                    source_root, sync_generation)
                VALUES (1, '/Photos/tokyo.jpg', 'tokyo.jpg', 'image/jpeg', 'IMAGE', 10, 'e1', 100, NULL, 1718407800,
                    4, 3, NULL, NULL, NULL, NULL, 0, NULL, NULL, NULL, 1, NULL, NULL, 0, NULL, '/Photos', 1)
                """.trimIndent(),
            )
        }
        helper.runMigrationsAndValidate(NAME, 3, true).close()

        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val database = Room.databaseBuilder(context, LibraryDatabase::class.java, NAME).build()
        try {
            val row = database.mediaDao().observeTimeline(null, false).first().single()
            assertEquals(1718407800L, row.captureTime)
            assertNull(row.captureOffset)
            assertEquals(listOf(1L), database.mediaCaptureDao().unread().map { it.fileId })

            database.mediaCaptureDao().store(
                listOf(MediaCaptureEntity(1, "e1", 1718407800, OFFSET), MediaCaptureEntity(2, "e2", null, null)),
            )
            val stored = database.mediaDao().observeTimeline(null, false).first().single()
            assertEquals(OFFSET, stored.captureOffset)
            assertEquals(1718407800L, stored.localTime)
            assertEquals(emptyList<Long>(), database.mediaCaptureDao().unread().map { it.fileId })
            // Rows of files no longer in the index are not stored; removed files take their row with them.
            assertEquals(listOf(1L), database.mediaCaptureDao().captures(listOf(1, 2)).map { it.fileId })
            database.mediaDao().delete(listOf(1))
            assertEquals(emptyList<MediaCaptureEntity>(), database.mediaCaptureDao().captures(listOf(1)))
        } finally {
            database.close()
        }
    }

    /** 3 → 4 adds album, album_item and outbox.album_id (AL-1, AL-2): queued writes stay, albums start empty. */
    @Test
    fun version3To4KeepsTheOutboxAndAddsAlbums() = runTest {
        helper.createDatabase(NAME, 3).use { db ->
            db.execSQL(
                """
                INSERT INTO outbox (id, kind, payload, file_id, etag, state, attempts, last_error, created_at,
                    next_attempt_at)
                VALUES (7, 'Favorite', '{"type":"favorite","path":"/a.jpg","favorite":true}', 1, 'e1', 'QUEUED', 0,
                    NULL, 1, 1)
                """.trimIndent(),
            )
        }
        helper.runMigrationsAndValidate(NAME, 4, true).close()

        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val database = Room.databaseBuilder(context, LibraryDatabase::class.java, NAME).build()
        try {
            val queued = database.outboxDao().get(7)!!
            assertEquals(1L, queued.fileId)
            assertNull(queued.albumId)
            assertEquals(emptyList<Any>(), database.albumDao().observeAlbums().first())
            val id = database.albumDao().insert(AlbumEntity(name = "Trip", remoteName = null))
            assertEquals(listOf("Trip"), database.albumDao().observeAlbums().first().map { it.name })
            database.albumDao().delete(id)
        } finally {
            database.close()
        }
    }

    /** 4 → 5 adds offline_pin and offline_file (SPEC §7.19): the index stays, nothing is offline yet. */
    @Test
    fun version4To5KeepsTheIndexAndAddsOfflineTables() = runTest {
        helper.createDatabase(NAME, 4).use { db ->
            db.execSQL(
                """
                INSERT INTO media (file_id, path, name, mime_type, kind, size, etag, modified_time, upload_time,
                    capture_time, width, height, latitude, longitude, place, place_country, favorite, permissions,
                    mount_type, owner_id, has_preview, blur_hash, live_photo_peer, is_live_photo_video, caption,
                    source_root, sync_generation)
                VALUES (1, '/Photos/a.jpg', 'a.jpg', 'image/jpeg', 'IMAGE', 10, 'e1', 100, NULL, 100,
                    4, 3, NULL, NULL, NULL, NULL, 0, NULL, NULL, NULL, 1, NULL, NULL, 0, NULL, '/Photos', 1)
                """.trimIndent(),
            )
        }
        helper.runMigrationsAndValidate(NAME, 5, true).close()

        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val database = Room.databaseBuilder(context, LibraryDatabase::class.java, NAME).build()
        try {
            val row = database.mediaDao().observeTimeline(null, false).first().single()
            assertEquals(false, row.availableOffline)
            database.offlineDao().upsertPins(listOf(OfflinePinEntity(OfflinePinEntity.KIND_FILE, 1, 0)))
            database.offlineDao().upsertFile(OfflineFileEntity(1, "e1", "ORIGINALS", "1-e1.jpg", 10, 0))
            val offline = database.mediaDao().observeTimeline(null, false).first().single()
            assertEquals(true, offline.availableOffline)
            assertEquals(true, offline.offlinePinned)
        } finally {
            database.close()
        }
    }

    /** 5 → 6 adds an album's description, covers and change time (AL-3, AL-7, AL-1): albums stay, without them. */
    @Test
    fun version5To6KeepsAlbumsAndAddsDescriptionAndCovers() = runTest {
        helper.createDatabase(NAME, 5).use { db ->
            db.execSQL(
                """
                INSERT INTO album (id, name, remote_name, location, item_count, last_photo, date_start, date_end,
                    deleted, content_fetched_at)
                VALUES (3, 'Lisbon', 'Lisbon', 'Portugal', 2, 11, 100, 200, 0, NULL)
                """.trimIndent(),
            )
        }
        helper.runMigrationsAndValidate(NAME, 6, true).close()

        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val database = Room.databaseBuilder(context, LibraryDatabase::class.java, NAME).build()
        try {
            val album = database.albumDao().get(3)!!
            assertEquals("", album.description)
            assertNull(album.chosenCover)
            assertNull(album.serverCover)
            assertNull(album.lastModified)
            val row = database.albumDao().observeAlbums().first().single()
            assertEquals(11L, row.coverFileId)
            assertEquals(false, row.coverChosen)
            database.albumDao().setChosenCover("Lisbon", 12)
            val chosen = database.albumDao().observeAlbums().first().single()
            assertEquals(12L, chosen.coverFileId)
            assertEquals(true, chosen.coverChosen)
        } finally {
            database.close()
        }
    }

    private companion object {
        const val NAME = "migration-test.db"
        const val OFFSET = 9 * 3600
    }
}
