/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.upload

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.database.uploads.UploadsDatabase
import com.nextcloud.photos.core.domain.upload.ChunkPlan
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.PhotosConfig
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.model.UploadError
import com.nextcloud.photos.core.model.UploadState
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeUploadService
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@RunWith(AndroidJUnit4::class)
class UploadQueueTest {
    private val sources = FakeUploadSources()
    private val server = FakeUploadService()
    private val accounts = FakeAccountRepository()
    private val cancellations = UploadCancellations()
    private val refreshed = mutableListOf<AccountId>()
    private val addedToAlbums = mutableListOf<Triple<AccountId, Long, UploadedMedia>>()
    private val imported = mutableListOf<Pair<ImportActions, UploadedMedia>>()
    private var scheduled = 0
    private val clock = Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC)
    private lateinit var database: UploadsDatabase
    private lateinit var queue: UploadQueue
    private lateinit var runner: UploadRunner
    private lateinit var account: Account

    private val features = object : ServerFeaturesRepository {
        override fun observe(id: AccountId): Flow<ServerFeatures?> =
            flowOf(ServerFeatures("33.0.0", photos = PhotosConfig(uploadFolder = "/Camera uploads")))

        override suspend fun refresh(account: Account, force: Boolean) = error("not used")
    }

    @Before
    fun setUp() = runTest {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            UploadsDatabase::class.java,
        ).allowMainThreadQueries().build()
        val dao = database.uploadDao()
        queue = UploadQueue(dao, sources, { scheduled++ }, features, cancellations, clock)
        runner = UploadRunner(
            dao,
            accounts,
            AccountCredentialsProvider(accounts),
            Uploader(server) { "upload-1" },
            server,
            sources,
            cancellations,
            { refreshed += it.id },
            { accountId, album, file -> addedToAlbums += Triple(accountId, album, file) },
            { _, actions, file -> imported += actions to file },
            clock,
        )
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun destinationIsTheUploadFolderUntilAnotherIsChosen() = runTest {
        assertEquals("/Camera uploads", queue.destination(account))

        sources.add("content://picker/a.jpg", SIZE)
        queue.enqueue(account.id, listOf("content://picker/a.jpg"), "Holidays/2026/", copy = false)

        assertEquals("/Holidays/2026", queue.destination(account))
    }

    @Test
    fun pickedFilesAreReadInPlaceAndSharedFilesAreCopied() = runTest {
        sources.add("content://picker/a.jpg", SIZE)
        sources.add("content://other.app/b.jpg", SIZE, persist = false)
        sources.add("content://picker/c.jpg", SIZE)

        val picked = listOf("content://picker/a.jpg", "content://other.app/b.jpg")
        assertEquals(2, queue.enqueue(account.id, picked, "/Photos", copy = false))
        assertEquals(1, queue.enqueue(account.id, listOf("content://picker/c.jpg"), "/Photos", copy = true))

        val rows = database.uploadDao().withStates(listOf("QUEUED")).sortedBy { it.id }
        assertEquals(listOf(false, true, true), rows.map { it.staged })
        assertEquals("file:///staging/b.jpg", rows[1].sourceUri)
        assertEquals(2, scheduled)
    }

    @Test
    fun filesDroppedOntoAnAlbumGoIntoItOnceUploaded() = runTest {
        sources.add("content://drop/a.jpg", SIZE, persist = false)
        sources.add("content://picker/b.jpg", SIZE)
        queue.enqueue(account.id, listOf("content://drop/a.jpg"), "/Photos", copy = true, albumId = ALBUM)
        queue.enqueue(account.id, listOf("content://picker/b.jpg"), "/Photos", copy = false)

        runner.run()

        val (accountId, album, file) = addedToAlbums.single()
        assertEquals(account.id, accountId)
        assertEquals(ALBUM, album)
        assertEquals("/Photos/a.jpg", file.path)
        assertEquals("a.jpg", file.name)
        assertEquals("image/jpeg", file.mimeType)
        assertTrue(file.fileId > 0)
    }

    /** A library import's file goes in under its own name and gets the export's details once uploaded (§7.18.9). */
    @Test
    fun importedFilesGetTheirDetailsOnceUploaded() = runTest {
        sources.add("file:///staging/0b1c", SIZE)
        val actions = ImportActions(favorite = true, caption = "Lake", albumIds = listOf(ALBUM))
        val file =
            ImportFile("file:///staging/0b1c", "/Photos/Facebook/2023", 1_693_560_000, "412_n.jpg", true, actions)
        assertEquals(1, queue.enqueueImport(account.id, listOf(file)))
        val row = database.uploadDao().withStates(listOf("QUEUED")).single()
        assertTrue("the app's copy is removed after the upload", row.staged)
        assertEquals(1_693_560_000L, row.modifiedAt)

        runner.run()

        val (done, uploaded) = imported.single()
        assertEquals(actions, done)
        assertEquals("/Photos/Facebook/2023/412_n.jpg", uploaded.path)
        assertTrue(addedToAlbums.isEmpty())
    }

    @Test
    fun unreadableFilesAreLeftOut() = runTest {
        assertEquals(0, queue.enqueue(account.id, listOf("content://picker/missing.jpg"), "/Photos", copy = false))
        assertEquals(0, scheduled)
    }

    @Test
    fun runnerUploadsEverythingAndRefreshesTheLibrary() = runTest {
        val a = sources.add("content://picker/a.jpg", SIZE)
        sources.add("content://other.app/b.jpg", SIZE, persist = false)
        queue.enqueue(account.id, listOf("content://picker/a.jpg", "content://other.app/b.jpg"), "/Photos", false)

        assertFalse(runner.run())

        val uploads = queue.uploads.first()
        assertTrue(uploads.all { it.state == UploadState.DONE })
        assertArrayEquals(a, server.files["/Photos/a.jpg"])
        assertTrue("/Photos/b.jpg" in server.files)
        assertEquals(listOf(account.id), refreshed.distinct())
        // The copy of the shared file is deleted, the picker permission given back.
        assertFalse("file:///staging/b.jpg" in sources.files)
        assertTrue("content://picker/a.jpg" in sources.released)
        assertEquals(0, queue.summary.first().active)
    }

    @Test
    fun connectionProblemsAreRetriedAndThenFail() = runTest {
        sources.add("content://picker/a.jpg", SIZE)
        queue.enqueue(account.id, listOf("content://picker/a.jpg"), "/Photos", false)
        server.failure = NetworkException(NetworkFailure.UNREACHABLE)

        assertTrue(runner.run())
        assertEquals(UploadState.QUEUED, queue.uploads.first().single().state)

        repeat(UploadRunner.MAX_ATTEMPTS - 1) { runner.run() }
        val failed = queue.uploads.first().single()
        assertEquals(UploadState.FAILED, failed.state)
        assertEquals(UploadError.OTHER, failed.error)
        assertEquals(1, queue.summary.first().failed)

        server.failure = null
        queue.retry(failed.id)
        assertFalse(runner.run())
        assertEquals(UploadState.DONE, queue.uploads.first().single().state)
    }

    @Test
    fun interruptedProcessResumesTheChunkedUpload() = runTest {
        val size = (ChunkPlan.CHUNK_SIZE * 2).toInt()
        val data = sources.add("content://picker/v.mp4", size)
        queue.enqueue(account.id, listOf("content://picker/v.mp4"), "/Photos", false)
        server.failChunk = 2

        assertTrue(runner.run())
        // The process died with the row still running: the next run takes it up again.
        val row = database.uploadDao().withStates(listOf("QUEUED")).single()
        database.uploadDao().update(row.copy(state = "RUNNING"))
        server.calls.clear()

        assertFalse(runner.run())

        assertArrayEquals(data, server.files["/Photos/v.mp4"])
        assertEquals(listOf("LIST upload-1", "CHUNK 2", "MOVE /Photos/v.mp4"), server.calls)
    }

    @Test
    fun cancelledQueuedUploadIsNotSentAndClearFinishedRemovesIt() = runTest {
        sources.add("content://picker/a.jpg", SIZE)
        queue.enqueue(account.id, listOf("content://picker/a.jpg"), "/Photos", false)
        val id = queue.uploads.first().single().id

        queue.cancel(id)
        runner.run()

        assertEquals(UploadState.CANCELLED, queue.uploads.first().single().state)
        assertTrue(server.files.isEmpty())
        queue.clearFinished()
        assertTrue(queue.uploads.first().isEmpty())
    }

    @Test
    fun removedAccountDropsItsUploads() = runTest {
        sources.add("content://other.app/b.jpg", SIZE, persist = false)
        queue.enqueue(account.id, listOf("content://other.app/b.jpg"), "/Photos", false)

        UploadCleanup(database.uploadDao(), sources, cancellations).cleanUp(account.id)

        assertTrue(queue.uploads.first().isEmpty())
        assertFalse("file:///staging/b.jpg" in sources.files)
        assertEquals("/Camera uploads", queue.destination(account))
    }

    private companion object {
        const val SIZE = 2048
        const val ALBUM = 7L
    }
}
