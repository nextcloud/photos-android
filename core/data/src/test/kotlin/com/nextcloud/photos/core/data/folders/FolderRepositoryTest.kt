/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.folders

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.library.toEntityForTest
import com.nextcloud.photos.core.data.outbox.Outbox
import com.nextcloud.photos.core.database.library.OfflinePinEntity
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.FolderPreview
import com.nextcloud.photos.core.model.FolderView
import com.nextcloud.photos.core.model.PhotosConfig
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeAlbumService
import com.nextcloud.photos.core.testing.FakeFileOperations
import com.nextcloud.photos.core.testing.FakeFolderService
import com.nextcloud.photos.core.testing.FakePhotoIndexService
import com.nextcloud.photos.core.testing.FakeTagService
import com.nextcloud.photos.core.testing.remoteFolder
import com.nextcloud.photos.core.testing.remotePhoto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock

/** Folders and "Shared with you" kept in the library database (FS-1, FS-2): read when opened, shown offline. */
@RunWith(AndroidJUnit4::class)
class FolderRepositoryTest {
    private val service = FakeFolderService()
    private val index = FakePhotoIndexService()
    private val accounts = FakeAccountRepository()
    private val files = FakeFileOperations()
    private val features = object : ServerFeaturesRepository {
        override fun observe(id: AccountId): Flow<ServerFeatures?> =
            flowOf(ServerFeatures("33.0.0", photos = PhotosConfig()))

        override suspend fun refresh(account: Account, force: Boolean): Result<ServerFeatures> =
            Result.success(ServerFeatures("33.0.0", photos = PhotosConfig()))
    }
    private lateinit var databases: LibraryDatabases
    private lateinit var folders: FolderRepository
    private lateinit var library: LibraryRepository
    private lateinit var outbox: Outbox
    private lateinit var account: Account

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        val credentials = AccountCredentialsProvider(accounts)
        folders = FolderRepository(databases, credentials, service, index, features, Clock.systemUTC())
        library = LibraryRepository(databases)
        outbox = Outbox(databases, credentials, files, FakeAlbumService(), { }, Clock.systemUTC(), FakeTagService())
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account.id) }

    @Test
    fun aFolderIsReadOnceAndThenShownFromTheDatabase() = runTest {
        service.put(
            "/",
            subfolders = listOf(remoteFolder("/Photos", previews = listOf(11, 12, 13, 14)), remoteFolder("/Archive")),
            photos = listOf(remotePhoto(1, path = "/IMG_1.jpg")),
        )

        folders.refresh(account, FolderView.FOLDERS, "/")

        val root = folders.folder(account.id, FolderView.FOLDERS, "/").first()!!
        assertTrue(root.isRoot)
        assertTrue(root.contentFetched)
        // By name; the server's mosaic is kept.
        val subfolders = folders.subfolders(account.id, FolderView.FOLDERS, "/").first()
        assertEquals(listOf("Archive", "Photos"), subfolders.map { it.name })
        assertEquals(listOf(11L, 12L, 13L, 14L), subfolders[1].previews.map { it.fileId })
        assertEquals(FolderPreview(11, "p11"), subfolders[1].previews.first())
        assertEquals(listOf(1L), library.folderTimeline(account.id, "/").first().map { it.fileId })
        // Offline, and in "Shared with you", nothing of it.
        assertTrue(folders.subfolders(account.id, FolderView.SHARED, "/").first().isEmpty())
        service.failure = NetworkFailure.UNREACHABLE
        assertFailsWith { folders.refresh(account, FolderView.FOLDERS, "/") }
        assertEquals(2, folders.subfolders(account.id, FolderView.FOLDERS, "/").first().size)
    }

    @Test
    fun aRefreshReplacesSubfoldersAndPhotos() = runTest {
        service.put(
            "/Photos",
            subfolders = listOf(remoteFolder("/Photos/2024"), remoteFolder("/Photos/2025")),
            photos = listOf(remotePhoto(1), remotePhoto(2)),
        )
        folders.refresh(account, FolderView.FOLDERS, "/Photos")
        service.put("/Photos", subfolders = listOf(remoteFolder("/Photos/2025")), photos = listOf(remotePhoto(2)))

        folders.refresh(account, FolderView.FOLDERS, "/Photos/")

        assertEquals(
            listOf("/Photos/2025"),
            folders.subfolders(account.id, FolderView.FOLDERS, "/Photos").first().map {
                it.path
            },
        )
        assertEquals(listOf(2L), library.folderTimeline(account.id, "/Photos").first().map { it.fileId })
    }

    @Test
    fun sharedFoldersKnowWhoSharedThem() = runTest {
        service.put(
            "/",
            shared = true,
            subfolders = listOf(remoteFolder("/Lisbon", ownerName = "Bob", permissions = "SRGDNVCK")),
        )

        folders.refresh(account, FolderView.SHARED, "/")

        val lisbon = folders.subfolders(account.id, FolderView.SHARED, "/").first().single()
        assertTrue(lisbon.isSharedWithUser)
        assertEquals("Bob", lisbon.ownerName)
        assertTrue(lisbon.canShare)
        assertEquals(listOf("/" to true), service.requests)
    }

    @Test
    fun mosaicsAreReadForFoldersWithoutThemOncePerVersion() = runTest {
        index.put(remotePhoto(5, path = "/Trip/a.jpg"), remotePhoto(6, path = "/Trip/Day 1/b.jpg"))
        service.put("/", subfolders = listOf(remoteFolder("/Trip", etag = "v1")))
        folders.refresh(account, FolderView.FOLDERS, "/")

        folders.loadPreviews(account, FolderView.FOLDERS, "/")
        folders.loadPreviews(account, FolderView.FOLDERS, "/")

        val trip = folders.subfolders(account.id, FolderView.FOLDERS, "/").first().single()
        assertEquals(setOf(5L, 6L), trip.previews.map { it.fileId }.toSet())
        assertEquals(1, index.requests.size)
        // A new version: the old mosaic shows until it is read again.
        service.put("/", subfolders = listOf(remoteFolder("/Trip", etag = "v2")))
        folders.refresh(account, FolderView.FOLDERS, "/")
        assertEquals(2, folders.subfolders(account.id, FolderView.FOLDERS, "/").first().single().previews.size)
        folders.loadPreviews(account, FolderView.FOLDERS, "/")
        assertEquals(2, index.requests.size)
    }

    @Test
    fun photosOnlyInAFolderCanBeOpenedFavouritedAndDeletedWithUndo() = runTest {
        service.put("/Other", photos = listOf(remotePhoto(9, path = "/Other/IMG_9.jpg")))
        folders.refresh(account, FolderView.FOLDERS, "/Other")
        assertEquals("IMG_9.jpg", library.items(account.id, listOf(9)).single().name)
        assertEquals("IMG_9.jpg", library.item(account.id, 9).first()?.name)

        outbox.setFavorite(account.id, listOf(9), true)
        assertTrue(library.folderTimeline(account.id, "/Other").first().single().favorite)

        val pending = outbox.delete(account.id, listOf(9))
        assertTrue(library.folderTimeline(account.id, "/Other").first().isEmpty())
        // A refresh while the delete is queued leaves it out.
        folders.refresh(account, FolderView.FOLDERS, "/Other")
        assertTrue(library.folderTimeline(account.id, "/Other").first().isEmpty())
        assertEquals(1, outbox.undo(pending))
        assertEquals(listOf(9L), library.folderTimeline(account.id, "/Other").first().map { it.fileId })
    }

    @Test
    fun photosOfTheTimelineKeepTheirStateInAFolder() = runTest {
        databases.get(account.id).mediaDao().upsert(listOf(remotePhoto(1, favorite = true).toEntityForTest()))
        service.put("/Photos", photos = listOf(remotePhoto(1, favorite = false)))

        folders.refresh(account, FolderView.FOLDERS, "/Photos")

        assertTrue(library.folderTimeline(account.id, "/Photos").first().single().favorite)
    }

    @Test
    fun filesOnlyInAFolderCanBeKeptOffline() = runTest {
        service.put("/Other", photos = listOf(remotePhoto(9, path = "/Other/IMG_9.jpg")))
        folders.refresh(account, FolderView.FOLDERS, "/Other")
        val dao = databases.get(account.id).offlineDao()
        dao.upsertPins(listOf(OfflinePinEntity(OfflinePinEntity.KIND_FILE, 9, 0)))

        assertEquals(0, dao.deleteOrphanPins())
        assertEquals(listOf("/Other/IMG_9.jpg"), dao.wanted().map { it.path })
    }

    private suspend fun assertFailsWith(block: suspend () -> Unit) {
        try {
            block()
            fail("Expected a failure")
        } catch (_: NetworkException) {
            // expected
        }
    }
}
