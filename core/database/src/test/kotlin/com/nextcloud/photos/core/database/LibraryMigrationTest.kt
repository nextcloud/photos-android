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
import com.nextcloud.photos.core.database.library.BackupLedgerEntity
import com.nextcloud.photos.core.database.library.BackupQueueSize
import com.nextcloud.photos.core.database.library.BackupStateCount
import com.nextcloud.photos.core.database.library.CaptureCamera
import com.nextcloud.photos.core.database.library.ContactBirthdayEntity
import com.nextcloud.photos.core.database.library.ContentLabelCounts
import com.nextcloud.photos.core.database.library.ContentLabelEntity
import com.nextcloud.photos.core.database.library.FamilyDecisionEntity
import com.nextcloud.photos.core.database.library.FolderEntity
import com.nextcloud.photos.core.database.library.FolderItemEntity
import com.nextcloud.photos.core.database.library.LibraryDatabase
import com.nextcloud.photos.core.database.library.MediaCaptureEntity
import com.nextcloud.photos.core.database.library.OfflineFileEntity
import com.nextcloud.photos.core.database.library.OfflinePinEntity
import com.nextcloud.photos.core.database.library.PersonEntity
import com.nextcloud.photos.core.database.library.PlaceEntity
import com.nextcloud.photos.core.database.library.SimilarityCounts
import com.nextcloud.photos.core.database.library.SimilarityEntity
import com.nextcloud.photos.core.database.library.TagEntity
import com.nextcloud.photos.core.database.library.TagMemberEntity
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
                listOf(
                    MediaCaptureEntity(1, "e1", 1718407800, OFFSET, facts = true),
                    MediaCaptureEntity(2, "e2", null, null, facts = true),
                ),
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

    /** 6 → 7 adds the backup ledger (SPEC §7.18.3): the index and offline files stay, the ledger starts empty. */
    @Test
    fun version6To7KeepsTheLibraryAndAddsTheBackupLedger() = runTest {
        helper.createDatabase(NAME, 6).use { db ->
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
            db.execSQL("INSERT INTO offline_pin (kind, target_id, created_at) VALUES ('FILE', 1, 0)")
        }
        helper.runMigrationsAndValidate(NAME, 7, true).close()

        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val database = Room.databaseBuilder(context, LibraryDatabase::class.java, NAME).build()
        try {
            assertEquals(1, database.mediaDao().observeTimeline(null, false).first().size)
            assertEquals(1, database.offlineDao().pinCount())
            val ledger = database.backupLedgerDao()
            assertEquals(emptyList<BackupLedgerEntity>(), ledger.all())
            ledger.apply(listOf(ledgerRow(mediaStoreId = 5)), emptyList())
            assertEquals(listOf(BackupStateCount("PENDING", 1)), ledger.observeCounts().first())
            assertEquals(5L, ledger.keys("external_primary").single().mediaStoreId)
            // The MediaStore id is unique: a row taking it over moves the old one aside.
            val stored = ledger.byMediaStoreId(5)!!
            ledger.apply(listOf(stored.copy(state = "UPLOADED")), emptyList())
            ledger.apply(listOf(ledgerRow(mediaStoreId = 5, name = "b.jpg")), emptyList())
            assertEquals(listOf(null to "UPLOADED", 5L to "PENDING"), ledger.all().map { it.mediaStoreId to it.state })
            assertEquals(1, ledger.setContentHash(5, "abc", size = 10, dateModified = 100))
            assertEquals(0, ledger.setContentHash(5, "abc", size = 11, dateModified = 100))
            ledger.forgetIds("external_primary")
            assertEquals(listOf(null to "UPLOADED"), ledger.all().map { it.mediaStoreId to it.state })
        } finally {
            database.close()
        }
    }

    /** 7 → 8 adds the owner of albums shared with the user and who own albums are shared with (SH-1, SH-3). */
    @Test
    fun version7To8KeepsAlbumsAsOwnAndUnshared() = runTest {
        helper.createDatabase(NAME, 7).use { db ->
            db.execSQL(
                """
                INSERT INTO album (id, name, remote_name, location, item_count, last_photo, date_start, date_end,
                    deleted, content_fetched_at, description, server_cover, chosen_cover, last_modified)
                VALUES (3, 'Lisbon', 'Lisbon', '', 2, 11, 100, 200, 0, NULL, '', NULL, NULL, NULL)
                """.trimIndent(),
            )
        }
        helper.runMigrationsAndValidate(NAME, 8, true).close()

        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val database = Room.databaseBuilder(context, LibraryDatabase::class.java, NAME).build()
        try {
            val album = database.albumDao().get(3)!!
            assertNull(album.owner)
            assertNull(album.ownerName)
            assertEquals("", album.collaborators)
            database.albumDao().setCollaborators("Lisbon", """[{"id":"bob","label":"Bob","type":0}]""")
            val row = database.albumDao().observeAlbums().first().single()
            assertEquals("""[{"id":"bob","label":"Bob","type":0}]""", row.collaborators)
            assertNull(row.owner)
        } finally {
            database.close()
        }
    }

    /** 8 → 9 adds the chunked upload of a backup run to the ledger (SPEC §7.18.5): the rows stay, without one. */
    @Test
    fun version8To9KeepsTheLedgerAndAddsTheUploadInProgress() = runTest {
        helper.createDatabase(NAME, 8).use { db ->
            db.execSQL(
                """
                INSERT INTO backup_ledger (media_store_id, volume, relative_path, display_name, mime_type, video, size,
                    date_taken, date_modified, date_added, generation_added, generation, folder, exif_date_time,
                    content_hash, state, skip_reason, remote_path, remote_file_id, remote_etag, matched_by, attempts,
                    last_error, present, first_seen, updated_at)
                VALUES (5, 'external_primary', 'DCIM/Camera/', 'a.jpg', 'image/jpeg', 0, 10, NULL, 100, 100, 1, 1,
                    'DCIM/Camera/', NULL, NULL, 'QUEUED', NULL, '/InstantUpload/Camera/a.jpg', NULL, NULL, NULL, 0,
                    NULL, 1, 0, 0)
                """.trimIndent(),
            )
        }
        helper.runMigrationsAndValidate(NAME, 9, true).close()

        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val database = Room.databaseBuilder(context, LibraryDatabase::class.java, NAME).build()
        try {
            val ledger = database.backupLedgerDao()
            val row = ledger.byMediaStoreId(5)!!
            assertNull(row.chunkUploadId)
            assertEquals(0L, row.uploadedBytes)
            assertEquals(BackupQueueSize(1, 10), ledger.queueSize())
            assertEquals(row.id, ledger.nextToUpload(Long.MIN_VALUE, 0)?.id)
            ledger.upsert(listOf(row.copy(state = "FAILED", chunkUploadId = "u1", chunkSize = 5, uploadedBytes = 5)))
            assertNull(ledger.nextToUpload(Long.MIN_VALUE, 0))
            assertEquals(1, ledger.retryFailed(now = 1))
            assertEquals("QUEUED" to "u1", ledger.byMediaStoreId(5)!!.let { it.state to it.chunkUploadId })
        } finally {
            database.close()
        }
    }

    /** 9 → 10 adds the folders of the Folders and "Shared with you" views (FS-1, FS-2): the index stays. */
    @Test
    fun version9To10KeepsTheIndexAndAddsFolders() = runTest {
        helper.createDatabase(NAME, 9).use { db ->
            db.execSQL(
                """
                INSERT INTO media (file_id, path, name, mime_type, kind, size, etag, modified_time, upload_time,
                    capture_time, width, height, latitude, longitude, place, place_country, favorite, permissions,
                    mount_type, owner_id, has_preview, blur_hash, live_photo_peer, is_live_photo_video, caption,
                    source_root, sync_generation)
                VALUES (1, '/Photos/a.jpg', 'a.jpg', 'image/jpeg', 'IMAGE', 10, 'e1', 100, NULL, 100, NULL, NULL,
                    NULL, NULL, NULL, NULL, 1, NULL, NULL, NULL, 1, NULL, NULL, 0, NULL, '/Photos', 1)
                """.trimIndent(),
            )
        }
        helper.runMigrationsAndValidate(NAME, 10, true).close()

        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val database = Room.databaseBuilder(context, LibraryDatabase::class.java, NAME).build()
        try {
            assertEquals("a.jpg", database.mediaDao().get(1)?.name)
            val folders = database.folderDao()
            folders.upsert(listOf(FolderEntity("FOLDERS", "/Photos", "/", "Photos", 7, "e", null, null, null, null)))
            assertEquals("", folders.get("FOLDERS", "/Photos")?.previews)
            // The timeline's state shows in the folder's grid.
            folders.upsertItems(listOf(folderItem(1)))
            assertEquals(true, folders.observeTimeline("/Photos").first().single().favorite)
        } finally {
            database.close()
        }
    }

    @Test
    fun version10To11KeepsTheIndexAndAddsTags() = runTest {
        helper.createDatabase(NAME, 10).use { db ->
            db.execSQL(
                """
                INSERT INTO media (file_id, path, name, mime_type, kind, size, etag, modified_time, upload_time,
                    capture_time, width, height, latitude, longitude, place, place_country, favorite, permissions,
                    mount_type, owner_id, has_preview, blur_hash, live_photo_peer, is_live_photo_video, caption,
                    source_root, sync_generation)
                VALUES (1, '/Photos/a.jpg', 'a.jpg', 'image/jpeg', 'IMAGE', 10, 'e1', 100, NULL, 100, NULL, NULL,
                    NULL, NULL, NULL, NULL, 1, NULL, NULL, NULL, 1, NULL, NULL, 0, NULL, '/Photos', 1)
                """.trimIndent(),
            )
        }
        helper.runMigrationsAndValidate(NAME, 11, true).close()

        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val database = Room.databaseBuilder(context, LibraryDatabase::class.java, NAME).build()
        try {
            assertEquals("a.jpg", database.mediaDao().get(1)?.name)
            val tags = database.tagDao()
            tags.upsert(listOf(TagEntity(5, "Beach", true, true, true, null, count = 1, coverFileId = 1)))
            tags.addMembers(listOf(TagMemberEntity(5, 1)))
            assertEquals(-1, tags.get(5)?.membersCount)
            // A tagged photo of the timeline is in the tag's grid, with the index's state.
            assertEquals(true, tags.observeTimeline(5).first().single().favorite)
            assertEquals("e1", tags.observeInUse().first().single().coverEtag)
        } finally {
            database.close()
        }
    }

    /** 11 → 12 adds the server's places (MP-2): the index stays, and its place names make places too. */
    @Test
    fun version11To12KeepsTheIndexAndAddsPlaces() = runTest {
        helper.createDatabase(NAME, 11).use { db ->
            db.execSQL(
                """
                INSERT INTO media (file_id, path, name, mime_type, kind, size, etag, modified_time, upload_time,
                    capture_time, width, height, latitude, longitude, place, place_country, favorite, permissions,
                    mount_type, owner_id, has_preview, blur_hash, live_photo_peer, is_live_photo_video, caption,
                    source_root, sync_generation)
                VALUES (1, '/Photos/a.jpg', 'a.jpg', 'image/jpeg', 'IMAGE', 10, 'e1', 100, NULL, 100, NULL, NULL,
                    38.72, -9.14, 'Lisbon', NULL, 0, NULL, NULL, NULL, 1, NULL, NULL, 0, NULL, '/Photos', 1)
                """.trimIndent(),
            )
        }
        helper.runMigrationsAndValidate(NAME, 12, true).close()

        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val database = Room.databaseBuilder(context, LibraryDatabase::class.java, NAME).build()
        try {
            assertEquals("a.jpg", database.mediaDao().get(1)?.name)
            val places = database.placeDao()
            assertEquals(listOf("Lisbon"), places.observeIndexPlaces().first().map { it.name })
            places.replace(listOf(PlaceEntity("Lisbon", 3, 1, null)))
            assertEquals("e1", places.observeAll().first().single().coverEtag)
            assertEquals(1, places.observeMapPoints().first().size)
        } finally {
            database.close()
        }
    }

    /** 12 → 13 adds the people of Recognize (PE-1…PE-5): the index stays. */
    @Test
    fun version12To13KeepsTheIndexAndAddsPeople() = runTest {
        helper.createDatabase(NAME, 12).use { db ->
            db.execSQL(
                """
                INSERT INTO media (file_id, path, name, mime_type, kind, size, etag, modified_time, upload_time,
                    capture_time, width, height, latitude, longitude, place, place_country, favorite, permissions,
                    mount_type, owner_id, has_preview, blur_hash, live_photo_peer, is_live_photo_video, caption,
                    source_root, sync_generation)
                VALUES (1, '/Photos/a.jpg', 'a.jpg', 'image/jpeg', 'IMAGE', 10, 'e1', 100, NULL, 100, 400, 300,
                    NULL, NULL, NULL, NULL, 1, NULL, NULL, NULL, 1, NULL, NULL, 0, NULL, '/Photos', 1)
                """.trimIndent(),
            )
        }
        helper.runMigrationsAndValidate(NAME, 13, true).close()

        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val database = Room.databaseBuilder(context, LibraryDatabase::class.java, NAME).build()
        try {
            assertEquals("a.jpg", database.mediaDao().get(1)?.name)
            val people = database.personDao()
            people.upsert(listOf(PersonEntity(7, "Anna", 1, 1, 0.1, 0.2, 0.3, 0.4)))
            assertEquals(false, people.get(7)?.hidden)
            // The cover is a photo of the timeline: its version and size come from the index.
            val row = people.observeAll().first().single()
            assertEquals("e1", row.coverEtag)
            assertEquals(400, row.coverPhotoWidth)
        } finally {
            database.close()
        }
    }

    /** 13 → 14 adds media_similarity (similar shots, §7.15): the index stays, nothing is compared yet. */
    @Test
    fun version13To14KeepsTheIndexAndAddsSimilarity() = runTest {
        helper.createDatabase(NAME, 13).use { db ->
            db.execSQL(
                """
                INSERT INTO media (file_id, path, name, mime_type, kind, size, etag, modified_time, upload_time,
                    capture_time, width, height, latitude, longitude, place, place_country, favorite, permissions,
                    mount_type, owner_id, has_preview, blur_hash, live_photo_peer, is_live_photo_video, caption,
                    source_root, sync_generation)
                VALUES (1, '/Photos/a.jpg', 'a.jpg', 'image/jpeg', 'IMAGE', 10, 'e1', 100, NULL, 100, 400, 300,
                    NULL, NULL, NULL, NULL, 0, NULL, NULL, NULL, 1, NULL, NULL, 0, NULL, '/Photos', 1)
                """.trimIndent(),
            )
        }
        helper.runMigrationsAndValidate(NAME, 14, true).close()

        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val database = Room.databaseBuilder(context, LibraryDatabase::class.java, NAME).build()
        try {
            val similarity = database.similarityDao()
            assertEquals(listOf(1L), similarity.unhashed().map { it.fileId })
            assertEquals(SimilarityCounts(total = 1, compared = 0), similarity.observeCounts().first())
            // Rows of files no longer in the index are not stored.
            similarity.store(listOf(SimilarityEntity(1, "e1", 7, 9), SimilarityEntity(2, "e2", 1, 1)))
            assertEquals(emptyList<Long>(), similarity.unhashed().map { it.fileId })
            assertEquals(SimilarityCounts(total = 1, compared = 1), similarity.observeCounts().first())
            similarity.setSignals(1, "e1", "{}")
            val row = similarity.hashed().single()
            assertEquals(7L, row.dhash)
            assertEquals("{}", row.signals)
            assertEquals(true, row.signalsTried)
            // A new version of the file is compared again; a removed file takes its row with it.
            database.mediaDao().get(1)!!.let { database.mediaDao().upsert(listOf(it.copy(etag = "e2"))) }
            assertEquals(listOf(1L), similarity.unhashed().map { it.fileId })
            assertEquals(emptyList<Any>(), similarity.hashed())
            database.mediaDao().delete(listOf(1))
            assertEquals(SimilarityCounts(total = 0, compared = 0), similarity.observeCounts().first())
        } finally {
            database.close()
        }
    }

    /**
     * 14 → 15 adds ml_label and its full-text index (on-device labels and text, SR-7): the index stays, nothing is
     * recognised yet; labels are found by their words and go with their file.
     */
    @Test
    fun version14To15KeepsTheIndexAndAddsContentLabels() = runTest {
        helper.createDatabase(NAME, 14).use { db ->
            db.execSQL(
                """
                INSERT INTO media (file_id, path, name, mime_type, kind, size, etag, modified_time, upload_time,
                    capture_time, width, height, latitude, longitude, place, place_country, favorite, permissions,
                    mount_type, owner_id, has_preview, blur_hash, live_photo_peer, is_live_photo_video, caption,
                    source_root, sync_generation)
                VALUES (1, '/Photos/a.jpg', 'a.jpg', 'image/jpeg', 'IMAGE', 10, 'e1', 100, NULL, 100, 400, 300,
                    NULL, NULL, NULL, NULL, 0, NULL, NULL, NULL, 1, NULL, NULL, 0, NULL, '/Photos', 1)
                """.trimIndent(),
            )
        }
        // Room migrates while opening (not the helper): its onPostMigrate installs the full-text index's triggers, and
        // it validates the schema.

        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val database = Room.databaseBuilder(context, LibraryDatabase::class.java, NAME).build()
        try {
            val labels = database.contentLabelDao()
            assertEquals(listOf(1L), labels.todo().map { it.fileId })
            assertEquals(ContentLabelCounts(total = 1, labeled = 0), labels.observeCounts().first())
            // Rows of files no longer in the index are not stored.
            labels.store(
                listOf(
                    ContentLabelEntity(1, "e1", "dog beach", "HOTEL DEL MAR", 5),
                    ContentLabelEntity(2, "e2", "cat", "", 5),
                ),
            )
            assertEquals(emptyList<Long>(), labels.todo().map { it.fileId })
            assertEquals(ContentLabelCounts(total = 1, labeled = 1), labels.observeCounts().first())
            assertEquals(listOf(1L), matches(database, "beac*"))
            assertEquals(listOf(1L), matches(database, "hotel*"))
            assertEquals(emptyList<Long>(), matches(database, "cat*"))
            // A new version of the file is looked at again; a removed file takes its labels with it.
            database.mediaDao().get(1)!!.let { database.mediaDao().upsert(listOf(it.copy(etag = "e2"))) }
            assertEquals(listOf(1L), labels.todo().map { it.fileId })
            database.mediaDao().delete(listOf(1))
            assertEquals(null, labels.get(1))
            assertEquals(emptyList<Long>(), matches(database, "beac*"))
        } finally {
            database.close()
        }
    }

    /** Insights (SPEC §7.8): the capture rows read before keep their offsets and are read once more for the camera. */
    @Test
    fun version15To16KeepsCapturesAndReadsTheCameraAgain() = runTest {
        helper.createDatabase(NAME, 15).use { db ->
            db.execSQL(
                """
                INSERT INTO media (file_id, path, name, mime_type, kind, size, etag, modified_time, upload_time,
                    capture_time, width, height, latitude, longitude, place, place_country, favorite, permissions,
                    mount_type, owner_id, has_preview, blur_hash, live_photo_peer, is_live_photo_video, caption,
                    source_root, sync_generation)
                VALUES (1, '/Photos/a.jpg', 'a.jpg', 'image/jpeg', 'IMAGE', 10, 'e1', 100, NULL, 100, 400, 300,
                    NULL, NULL, NULL, NULL, 0, NULL, NULL, NULL, 1, NULL, NULL, 0, NULL, '/Photos', 1)
                """.trimIndent(),
            )
            db.execSQL(
                "INSERT INTO media_capture (file_id, etag, local_time, capture_offset) VALUES (1, 'e1', 90, 7200)",
            )
        }
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val database = Room.databaseBuilder(context, LibraryDatabase::class.java, NAME).build()
        try {
            val captures = database.mediaCaptureDao()
            val kept = captures.captures(listOf(1)).single()
            assertEquals(7200, kept.captureOffset)
            assertEquals(null, kept.camera)
            assertEquals(listOf(1L), captures.unread().map { it.fileId })
            assertEquals(1, captures.observeInsightsUnread().first())
            val camera = CaptureCamera("Nikon D700", null, 35.0, null, 2.0, 125, 0.001)
            captures.store(listOf(kept.copy(camera = camera, facts = true)))
            assertEquals(emptyList<Long>(), captures.unread().map { it.fileId })
            assertEquals("Nikon D700", captures.observeInsights().first().single().camera?.camera)
        } finally {
            database.close()
        }
    }

    /** 16 → 17 adds family_decision (the family library, §8): the index stays, nothing is decided yet. */
    @Test
    fun version16To17KeepsTheIndexAndAddsFamilyDecisions() = runTest {
        helper.createDatabase(NAME, 16).use { db ->
            db.execSQL(
                """
                INSERT INTO media (file_id, path, name, mime_type, kind, size, etag, modified_time, upload_time,
                    capture_time, width, height, latitude, longitude, place, place_country, favorite, permissions,
                    mount_type, owner_id, has_preview, blur_hash, live_photo_peer, is_live_photo_video, caption,
                    source_root, sync_generation)
                VALUES (1, '/Photos/a.jpg', 'a.jpg', 'image/jpeg', 'IMAGE', 10, 'e1', 100, NULL, 100, 400, 300,
                    NULL, NULL, NULL, NULL, 0, NULL, NULL, NULL, 1, NULL, NULL, 0, NULL, '/Photos', 1)
                """.trimIndent(),
            )
        }
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val database = Room.databaseBuilder(context, LibraryDatabase::class.java, NAME).build()
        try {
            assertEquals(listOf(1L), database.mediaDao().getAll(listOf(1)).map { it.fileId })
            val family = database.familyDao()
            assertEquals(emptyList<Long>(), family.decidedFileIds())
            family.record(listOf(FamilyDecisionEntity(1, "dismissed", 100), FamilyDecisionEntity(2, "moved", 100)))
            assertEquals(setOf(1L, 2L), family.decidedFileIds().toSet())
            assertEquals(1, family.observeCount("dismissed").first())
            family.forgetAll()
            assertEquals(emptyList<Long>(), family.decidedFileIds())
        } finally {
            database.close()
        }
    }

    @Test
    fun version17To18KeepsTheIndexAndAddsContactBirthdays() = runTest {
        helper.createDatabase(NAME, 17).use { db ->
            db.execSQL(
                """
                INSERT INTO media (file_id, path, name, mime_type, kind, size, etag, modified_time, upload_time,
                    capture_time, width, height, latitude, longitude, place, place_country, favorite, permissions,
                    mount_type, owner_id, has_preview, blur_hash, live_photo_peer, is_live_photo_video, caption,
                    source_root, sync_generation)
                VALUES (1, '/Photos/a.jpg', 'a.jpg', 'image/jpeg', 'IMAGE', 10, 'e1', 100, NULL, 100, 400, 300,
                    NULL, NULL, NULL, NULL, 0, NULL, NULL, NULL, 1, NULL, NULL, 0, NULL, '/Photos', 1)
                """.trimIndent(),
            )
        }
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val database = Room.databaseBuilder(context, LibraryDatabase::class.java, NAME).build()
        try {
            assertEquals(listOf(1L), database.mediaDao().getAll(listOf(1)).map { it.fileId })
            val birthdays = database.contactBirthdayDao()
            assertEquals(emptyList<ContactBirthdayEntity>(), birthdays.all())
            birthdays.replace(listOf(ContactBirthdayEntity("a", "Anna", "Anna", "Anni", 4, 12, 2018)))
            assertEquals(listOf("Anna"), birthdays.all().map { it.name })
        } finally {
            database.close()
        }
    }

    private fun matches(database: LibraryDatabase, word: String): List<Long> =
        database.openHelper.readableDatabase.query(
            "SELECT rowid FROM ml_label_fts WHERE ml_label_fts MATCH ?",
            arrayOf(word),
        ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getLong(0)) } }

    private fun folderItem(fileId: Long) = FolderItemEntity(
        folder = "/Photos",
        fileId = fileId,
        path = "/Photos/a.jpg",
        name = "a.jpg",
        mimeType = "image/jpeg",
        kind = "IMAGE",
        size = 10,
        etag = "e1",
        modifiedTime = 100,
        uploadTime = null,
        captureTime = 100,
        width = null,
        height = null,
        latitude = null,
        longitude = null,
        place = null,
        placeCountry = null,
        favorite = false,
        permissions = null,
        mountType = null,
        ownerId = null,
        hasPreview = true,
        blurHash = null,
        livePhotoPeer = null,
        isLivePhotoVideo = false,
        caption = null,
    )

    private fun ledgerRow(mediaStoreId: Long, name: String = "a.jpg") = BackupLedgerEntity(
        mediaStoreId = mediaStoreId,
        volume = "external_primary",
        relativePath = "DCIM/Camera/",
        displayName = name,
        mimeType = "image/jpeg",
        video = false,
        size = 10,
        dateTaken = null,
        dateModified = 100,
        dateAdded = 100,
        generationAdded = 1,
        generation = 1,
        folder = "DCIM/Camera/",
        exifDateTime = null,
        contentHash = null,
        state = "PENDING",
        skipReason = null,
        remotePath = "/InstantUpload/Camera/$name",
        remoteFileId = null,
        remoteEtag = null,
        matchedBy = null,
        attempts = 0,
        lastError = null,
        present = true,
        firstSeen = 0,
        updatedAt = 0,
    )

    private companion object {
        const val NAME = "migration-test.db"
        const val OFFSET = 9 * 3600
    }
}
