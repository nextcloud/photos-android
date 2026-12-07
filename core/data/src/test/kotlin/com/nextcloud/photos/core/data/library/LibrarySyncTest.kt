/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.library

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountHealth
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.database.library.OutboxEntity
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.PhotosConfig
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.network.index.IndexQuery
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakePhotoIndexService
import com.nextcloud.photos.core.testing.remotePhoto
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

@RunWith(AndroidJUnit4::class)
class LibrarySyncTest {
    private val server = FakePhotoIndexService()
    private val accounts = FakeAccountRepository()
    private var now = Instant.parse("2026-12-03T10:00:00Z")
    private val clock = object : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?) = this
        override fun instant(): Instant = now
    }
    private var config = PhotosConfig()

    /** The server's settings as last detected; null while never detected. */
    private var detected: PhotosConfig? = config
    private val refreshes = mutableListOf<Boolean>()
    private val features = object : ServerFeaturesRepository {
        override fun observe(id: AccountId): Flow<ServerFeatures?> =
            flowOf(detected?.let { ServerFeatures("33.0.0", photos = it) })

        override suspend fun refresh(account: Account, force: Boolean): Result<ServerFeatures> {
            refreshes += force
            detected = config
            return Result.success(ServerFeatures("33.0.0", photos = config))
        }
    }
    private lateinit var databases: LibraryDatabases
    private lateinit var sync: LibrarySync
    private lateinit var account: Account

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        val credentials = AccountCredentialsProvider(accounts)
        // MockK: RemoteWipeService wraps android-library operations; the sync never gets a 401 here.
        val health = AccountHealth(accounts, credentials, mockk(relaxed = true))
        sync = LibrarySync(databases, features, credentials, server, health, clock)
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account.id) }

    private val dao get() = databases.get(account.id).mediaDao()

    private suspend fun timelineIds() = dao.observeTimeline(null, false).first().map { it.fileId }

    @Test
    fun initialSyncPagesThroughEverythingNewestFirst() = runTest {
        server.put(*(1L..2500L).map { remotePhoto(it) }.toTypedArray())

        assertTrue(sync.sync(account, SyncReason.LAUNCH).isSuccess)

        val ids = timelineIds()
        assertEquals(2500, ids.size)
        assertEquals(2500L, ids.first())
        assertEquals(1L, ids.last())
        assertEquals(2500, sync.status(account.id).first().indexed)
        assertEquals(Instant.parse("2026-12-03T10:00:00Z").epochSecond, sync.status(account.id).first().lastSuccess)
    }

    @Test
    fun hiddenLivePhotoVideosAndNomediaAreNotInTheTimeline() = runTest {
        config = PhotosConfig(nomediaPaths = listOf("/Photos/Private"))
        server.put(
            remotePhoto(1, livePhotoPeer = 2),
            remotePhoto(2, path = "/Photos/IMG_1.mov", mimeType = "video/quicktime", hidden = true, livePhotoPeer = 1),
            remotePhoto(3, path = "/Photos/Private/secret.jpg"),
            remotePhoto(4, path = "/Photos/clip.mp4", mimeType = "video/mp4"),
        )
        sync.sync(account, SyncReason.LAUNCH)

        assertEquals(listOf(4L, 1L), timelineIds())
        assertTrue(dao.get(1)!!.toMediaItem().isLivePhoto)
        assertEquals(listOf(4L), dao.observeTimeline("VIDEO", false).first().map { it.fileId })
    }

    @Test
    fun unchangedFolderOnlyComparesFavorites() = runTest {
        server.put(remotePhoto(1), remotePhoto(2, favorite = true))
        sync.sync(account, SyncReason.LAUNCH)
        server.setFavorite(1, true)
        server.setFavorite(2, false)
        server.requests.clear()

        sync.sync(account, SyncReason.PERIODIC)

        assertTrue(server.requests.all { it == IndexQuery.Favorites })
        assertEquals(listOf(1L), dao.observeTimeline(null, true).first().map { it.fileId })
    }

    @Test
    fun changesAndDeletionsArriveAfterTheFolderChanged() = runTest {
        server.put(remotePhoto(1), remotePhoto(2), remotePhoto(3))
        sync.sync(account, SyncReason.LAUNCH)
        now = now.plusSeconds(60)
        server.remove(2)
        server.put(remotePhoto(4, time = now.epochSecond))

        sync.sync(account, SyncReason.PULL_TO_REFRESH)

        assertEquals(listOf(4L, 3L, 1L), timelineIds())
    }

    @Test
    fun massDeleteIsNotApplied() = runTest {
        server.put(*(1L..30L).map { remotePhoto(it) }.toTypedArray())
        sync.sync(account, SyncReason.LAUNCH)
        server.remove(*(1L..25L).toList().toLongArray())

        sync.sync(account, SyncReason.SYNC_NOW)

        assertEquals(30, timelineIds().size)
    }

    @Test
    fun queuedOperationsKeepTheirOptimisticState() = runTest {
        server.put(remotePhoto(1), remotePhoto(2))
        sync.sync(account, SyncReason.LAUNCH)
        // The user favourited 1 locally; the outbox has not sent it yet.
        dao.setFavorite(listOf(1L), true)
        databases.get(account.id).outboxDao().upsert(
            OutboxEntity(
                kind = "FAVORITE",
                payload = "{}",
                fileId = 1,
                etag = "e1",
                state = "QUEUED",
                createdAt = 0,
                nextAttemptAt = 0,
            ),
        )
        server.put(remotePhoto(2).copy(etag = "changed"))

        sync.sync(account, SyncReason.SYNC_NOW)

        assertTrue(dao.get(1)!!.favorite)
        assertEquals("changed", dao.get(2)!!.etag)
    }

    @Test
    fun timelineFoldersChangedOnTheServerAreReadBeforeEachSync() = runTest {
        server.put(remotePhoto(1), remotePhoto(2, path = "/Camera/IMG_2.jpg"))
        sync.sync(account, SyncReason.LAUNCH)
        assertEquals(listOf(1L), timelineIds())

        // Changed in the web app.
        config = PhotosConfig(sourceFolders = listOf("/Photos", "/Camera"))
        sync.sync(account, SyncReason.PERIODIC)

        assertEquals(listOf(2L, 1L), timelineIds())
        assertEquals(listOf(false, false), refreshes)
    }

    @Test
    fun pullToRefreshReadsTheServerSettingsEvenWhenRecent() = runTest {
        sync.sync(account, SyncReason.PULL_TO_REFRESH)

        assertEquals(listOf(true), refreshes)
    }

    @Test
    fun removedTimelineFolderLosesItsItems() = runTest {
        config = PhotosConfig(sourceFolders = listOf("/Photos", "/Camera"))
        server.put(remotePhoto(1), remotePhoto(2, path = "/Camera/IMG_2.jpg"))
        sync.sync(account, SyncReason.LAUNCH)
        assertEquals(listOf(2L, 1L), timelineIds())

        config = PhotosConfig(sourceFolders = listOf("/Photos"))
        sync.sync(account, SyncReason.PERIODIC)

        assertEquals(listOf(1L), timelineIds())
        assertNull(databases.get(account.id).syncStateDao().get("/Camera"))
    }

    @Test
    fun unknownServerSettingsRemoveNothing() = runTest {
        config = PhotosConfig(sourceFolders = listOf("/Photos", "/Camera"))
        server.put(remotePhoto(1), remotePhoto(2, path = "/Camera/IMG_2.jpg"))
        sync.sync(account, SyncReason.LAUNCH)
        // Settings unknown (detection failed and nothing stored): the sync falls back to the defaults.
        val unavailable = object : ServerFeaturesRepository by features {
            override fun observe(id: AccountId): Flow<ServerFeatures?> = flowOf(null)
        }
        val credentials = AccountCredentialsProvider(accounts)
        val health = AccountHealth(accounts, credentials, mockk(relaxed = true))
        LibrarySync(databases, unavailable, credentials, server, health, clock).sync(account, SyncReason.PERIODIC)

        assertEquals(listOf(2L, 1L), timelineIds())
    }

    @Test
    fun removedAccountLosesItsDatabase() = runTest {
        server.put(remotePhoto(1))
        sync.sync(account, SyncReason.LAUNCH)
        databases.cleanUp(account.id)
        assertNull(dao.get(1))
        assertFalse(timelineIds().isNotEmpty())
    }

    @Test
    fun archivedPhotosAreSyncedFromTheArchiveFolderAndLeftOutOfTheTimeline() = runTest {
        server.put(remotePhoto(1), remotePhoto(2, path = "/.archive/Photos/IMG_2.jpg"))

        sync.sync(account, SyncReason.LAUNCH)

        assertEquals(listOf(1L), timelineIds())
        assertEquals(listOf(2L), dao.observeTimeline(null, false, archived = true).first().map { it.fileId })
        assertEquals("/.archive", dao.get(2)!!.sourceRoot)
        assertEquals(1, dao.observeCount().first())
    }

    @Test
    fun aTimelineFolderAboveTheArchiveLeavesTheArchivedPhotosToIt() = runTest {
        config = PhotosConfig(sourceFolders = listOf("/"))
        detected = config
        server.put(remotePhoto(1), remotePhoto(2, path = "/.archive/Photos/IMG_2.jpg"))

        sync.sync(account, SyncReason.LAUNCH)

        assertEquals(listOf(1L), timelineIds())
        assertEquals(listOf(2L), dao.observeTimeline(null, false, archived = true).first().map { it.fileId })
    }

    @Test
    fun aPhotoArchivedOnTheWebMovesToTheArchive() = runTest {
        server.put(remotePhoto(1), remotePhoto(2))
        sync.sync(account, SyncReason.LAUNCH)
        server.remove(2)
        server.put(remotePhoto(2, path = "/.archive/Photos/IMG_2.jpg"))

        sync.sync(account, SyncReason.SYNC_NOW)

        assertEquals(listOf(1L), timelineIds())
        assertEquals("/.archive/Photos/IMG_2.jpg", dao.get(2)!!.path)
    }

    @Test
    fun aPhotoArchivedHereStaysInTheArchiveUntilTheServerMovedIt() = runTest {
        server.put(remotePhoto(1), remotePhoto(2))
        sync.sync(account, SyncReason.LAUNCH)
        dao.move(2, "/.archive/Photos/IMG_2.jpg", "/.archive")
        databases.get(account.id).outboxDao().upsert(
            OutboxEntity(
                kind = "Move",
                payload = "{}",
                fileId = 2,
                etag = "e2",
                state = "QUEUED",
                createdAt = 0,
                nextAttemptAt = 0,
            ),
        )
        server.put(remotePhoto(3))

        sync.sync(account, SyncReason.SYNC_NOW)

        assertEquals(listOf(3L, 1L), timelineIds())
        assertEquals(listOf(2L), dao.observeTimeline(null, false, archived = true).first().map { it.fileId })
    }
}
