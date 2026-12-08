/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.outbox

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.library.toEntityForTest
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.TimelineFilter
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeAlbumService
import com.nextcloud.photos.core.testing.FakeFileOperations
import com.nextcloud.photos.core.testing.FakeTagService
import com.nextcloud.photos.core.testing.remotePhoto
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock

/** Archive and unarchive through the outbox (SPEC §7.13): optimistic, sent as moves, undone on refusal and Undo. */
@RunWith(AndroidJUnit4::class)
class ArchiveOutboxTest {
    private val files = FakeFileOperations()
    private val accounts = FakeAccountRepository()
    private lateinit var databases: LibraryDatabases
    private lateinit var outbox: Outbox
    private lateinit var library: LibraryRepository
    private lateinit var account: Account

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        outbox = Outbox(
            databases,
            AccountCredentialsProvider(accounts),
            files,
            FakeAlbumService(),
            {},
            Clock.systemUTC(),
            FakeTagService(),
        )
        library = LibraryRepository(databases)
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
        dao.upsert(
            listOf(
                remotePhoto(1).toEntityForTest(),
                remotePhoto(2, path = "/Photos/2026/a b.jpg").toEntityForTest(),
                remotePhoto(3).toEntityForTest().copy(mountType = "shared"),
            ),
        )
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account.id) }

    private val dao get() = databases.get(account.id).mediaDao()

    private suspend fun timelineIds() = library.timeline(account.id, TimelineFilter.ALL).first().map { it.fileId }

    private suspend fun archiveIds() = library.archive(account.id).first().map { it.fileId }

    @Test
    fun archivedPhotosLeaveTheLibraryAtOnceAndAreMovedOnTheServer() = runTest {
        val pending = outbox.archive(account.id, listOf(1, 2), archive = true, timelineFolders = listOf("/Photos"))

        assertEquals(2, pending.count)
        assertEquals(listOf(3L), timelineIds())
        assertEquals(setOf(1L, 2L), archiveIds().toSet())
        assertEquals("/.archive/Photos/2026/a b.jpg", dao.get(2)!!.path)
        assertEquals(1, library.count(account.id).first())

        outbox.run(account)
        assertEquals(
            setOf(
                "/Photos/IMG_1.jpg" to "/.archive/Photos/IMG_1.jpg",
                "/Photos/2026/a b.jpg" to "/.archive/Photos/2026/a b.jpg",
            ),
            files.moves.toSet(),
        )
        assertEquals(0, outbox.pendingCount(account.id).first())
    }

    @Test
    fun filesThatCannotBeMovedAreLeftAlone() = runTest {
        val pending = outbox.archive(account.id, listOf(1, 3), archive = true, timelineFolders = listOf("/Photos")) {
            it.mountType.isNullOrEmpty()
        }

        assertEquals(setOf(1L), pending.operations.keys)
        assertEquals(listOf(3L, 2L).toSet(), timelineIds().toSet())
    }

    @Test
    fun unarchivingMovesThePhotoBackIntoItsTimelineFolder() = runTest {
        outbox.archive(account.id, listOf(1), archive = true, timelineFolders = listOf("/Photos"))
        outbox.run(account)

        outbox.archive(account.id, listOf(1), archive = false, timelineFolders = listOf("/Photos"))

        assertTrue(1L in timelineIds())
        assertEquals("/Photos/IMG_1.jpg", dao.get(1)!!.path)
        assertEquals("/Photos", dao.get(1)!!.sourceRoot)
        outbox.run(account)
        assertEquals("/.archive/Photos/IMG_1.jpg" to "/Photos/IMG_1.jpg", files.moves.last())
    }

    @Test
    fun aPhotoUnarchivedOutsideTheTimelineFoldersLeavesTheIndex() = runTest {
        dao.upsert(listOf(remotePhoto(4, path = "/.archive/Documents/scan.jpg").toEntityForTest()))

        outbox.archive(account.id, listOf(4), archive = false, timelineFolders = listOf("/Photos"))

        assertNull(dao.get(4))
        outbox.run(account)
        assertEquals("/.archive/Documents/scan.jpg" to "/Documents/scan.jpg", files.moves.single())
    }

    @Test
    fun undoBeforeTheMoveWasSentTakesItBack() = runTest {
        val pending = outbox.archive(account.id, listOf(1), archive = true, timelineFolders = listOf("/Photos"))

        assertEquals(1, outbox.undo(pending, listOf("/Photos")))

        assertTrue(1L in timelineIds())
        assertEquals(0, outbox.pendingCount(account.id).first())
        outbox.run(account)
        assertTrue(files.moves.isEmpty())
    }

    @Test
    fun undoAfterTheMoveWasSentMovesItBack() = runTest {
        val pending = outbox.archive(account.id, listOf(1), archive = true, timelineFolders = listOf("/Photos"))
        outbox.run(account)

        outbox.undo(pending, listOf("/Photos"))

        assertTrue(1L in timelineIds())
        outbox.run(account)
        assertEquals("/.archive/Photos/IMG_1.jpg" to "/Photos/IMG_1.jpg", files.moves.last())
    }

    @Test
    fun aRefusedMovePutsThePhotoBack() = runTest {
        files.failure = NetworkException(NetworkFailure.OTHER, httpStatus = 412)
        outbox.archive(account.id, listOf(1), archive = true, timelineFolders = listOf("/Photos"))

        outbox.run(account)

        assertTrue(1L in timelineIds())
        assertEquals("/Photos/IMG_1.jpg", dao.get(1)!!.path)
        assertTrue(archiveIds().isEmpty())
    }

    @Test
    fun offlineTheMoveWaitsAndThePhotoStaysArchived() = runTest {
        files.failure = NetworkException(NetworkFailure.UNREACHABLE)
        outbox.archive(account.id, listOf(1), archive = true, timelineFolders = listOf("/Photos"))

        outbox.run(account)

        assertEquals(listOf(1L), archiveIds())
        assertEquals(1, outbox.pendingCount(account.id).first())
    }
}
