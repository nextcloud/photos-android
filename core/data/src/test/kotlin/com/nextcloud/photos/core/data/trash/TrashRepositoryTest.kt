/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.trash

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountHealth
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.LibrarySync
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.PhotosConfig
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.model.TrashedItem
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakePhotoIndexService
import com.nextcloud.photos.core.testing.FakeTrashService
import com.nextcloud.photos.core.testing.remotePhoto
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock

/** "Recently deleted" (SPEC §7.14): only media, newest first, restore syncs the library, failures per item. */
@RunWith(AndroidJUnit4::class)
class TrashRepositoryTest {
    private val trash = FakeTrashService()
    private val server = FakePhotoIndexService()
    private val accounts = FakeAccountRepository()
    private val config = PhotosConfig(imageMimes = listOf("image/jpeg"), videoMimes = listOf("video/mp4"))
    private val features = object : ServerFeaturesRepository {
        override fun observe(id: AccountId): Flow<ServerFeatures?> =
            flowOf(ServerFeatures("33.0.0", trashbin = true, photos = config))

        override suspend fun refresh(account: Account, force: Boolean): Result<ServerFeatures> =
            Result.success(ServerFeatures("33.0.0", trashbin = true, photos = config))
    }
    private lateinit var databases: LibraryDatabases
    private lateinit var repository: TrashRepository
    private lateinit var account: Account

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        val credentials = AccountCredentialsProvider(accounts)
        val health = AccountHealth(accounts, credentials, mockk(relaxed = true))
        val sync = LibrarySync(databases, features, credentials, server, health, Clock.systemUTC())
        repository = TrashRepository(credentials, trash, features, sync)
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
        trash.items = listOf(
            trashed("old.jpg", 1, deletedAt = 100),
            trashed("clip.mp4", 2, deletedAt = 300, mime = "video/mp4"),
            trashed("notes.txt", 3, deletedAt = 400, mime = "text/plain"),
            trashed("photo.heic", 4, deletedAt = 200, mime = "image/heic"),
        )
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account.id) }

    @Test
    fun listsOnlyPhotosAndVideosNewestDeletionFirst() = runTest {
        assertEquals(listOf(2L, 4L, 1L), repository.list(account).map { it.fileId })
    }

    @Test
    fun restoreBringsThePhotosBackIntoTheLibrary() = runTest {
        val items = repository.list(account).filter { it.fileId == 1L }
        server.put(remotePhoto(1))

        val result = repository.restore(account, items)

        assertEquals(listOf("old.jpg.d100"), result.done)
        assertEquals(listOf("old.jpg.d100"), trash.restored)
        // The library synced: the restored photo is in it again.
        assertEquals(
            listOf(1L),
            databases.get(account.id).mediaDao().observeTimeline(null, false).first().map {
                it.fileId
            },
        )
    }

    @Test
    fun restoreReportsTheItemsThatFailed() = runTest {
        val items = repository.list(account)
        trash.failingRestores["clip.mp4.d300"] = NetworkException(NetworkFailure.OTHER, httpStatus = 500)

        val result = repository.restore(account, items)

        assertEquals(setOf("photo.heic.d200", "old.jpg.d100"), result.done.toSet())
        assertEquals(listOf("clip.mp4.d300"), result.failed)
        assertTrue(result.failure is NetworkException)
    }

    @Test
    fun deletePermanentlyAndEmpty() = runTest {
        repository.deletePermanently(account, repository.list(account).take(1))
        assertEquals(listOf("clip.mp4.d300"), trash.deleted)

        repository.empty(account)
        assertEquals(1, trash.emptied)
        assertTrue(repository.list(account).isEmpty())
    }

    private fun trashed(name: String, fileId: Long, deletedAt: Long, mime: String = "image/jpeg") =
        TrashedItem("$name.d$deletedAt", fileId, name, "Photos/$name", deletedAt, mime, 1)
}
