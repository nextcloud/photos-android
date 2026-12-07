/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.albums

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.toEntityForTest
import com.nextcloud.photos.core.data.outbox.OutboxOperation
import com.nextcloud.photos.core.data.outbox.outboxEntity
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AlbumCollaborator
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeAlbumService
import com.nextcloud.photos.core.testing.FakeSharedFileService
import com.nextcloud.photos.core.testing.albumFile
import com.nextcloud.photos.core.testing.remotePhoto
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock

/**
 * Quick share of a selection (SH-4): album "Shared on …" with the own photos and a public link, a free name, shared
 * files left out, and the album deleted again when a step fails.
 */
@RunWith(AndroidJUnit4::class)
class QuickShareRepositoryTest {
    private val server = FakeAlbumService(files = (1L..4).associate { "/Photos/IMG_$it.jpg" to albumFile(it) })
    private val accounts = FakeAccountRepository()
    private lateinit var databases: LibraryDatabases
    private lateinit var albums: AlbumRepository
    private lateinit var quickShare: QuickShareRepository
    private lateinit var account: Account
    private val title = "Shared on 7 Dec 2026"

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        val credentials = AccountCredentialsProvider(accounts)
        val clock = Clock.systemUTC()
        albums = AlbumRepository(
            databases,
            credentials,
            server,
            { },
            clock,
            AlbumCoverStore(AccountStorage(context), databases, credentials, FakeSharedFileService(), clock),
        )
        quickShare = QuickShareRepository(databases, credentials, server, albums, clock)
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
        databases.get(account.id).mediaDao().upsert(
            (1L..3).map { remotePhoto(it).toEntityForTest() } +
                // A file shared with the user: it can't go into an album.
                remotePhoto(5).copy(mountType = "shared").toEntityForTest(),
        )
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account.id) }

    @Test
    fun createsTheAlbumWithTheOwnPhotosAndALink() = runTest {
        val progress = mutableListOf<Int>()

        val result = quickShare.share(account, listOf(1, 2, 5), title) { done, _ -> progress += done }

        assertEquals(title, result.albumName)
        assertEquals(2, result.added)
        assertEquals(1, result.notOwn)
        assertEquals(server.nextLinkToken, result.token)
        assertEquals(setOf(1L, 2L), server.albums.getValue(title).map { it.fileId }.toSet())
        assertEquals(AlbumCollaborator.Type.LINK, server.collaborators.getValue(title).single().type)
        assertEquals(listOf(0, 1, 2), progress.sorted())
        // It is an own album here at once, with its photos and the link.
        val album = albums.albums(account.id).first().single()
        assertEquals(result.albumId, album.id)
        assertEquals(title, album.name)
        assertEquals(2, album.itemCount)
        assertTrue(album.synced)
        assertEquals(server.nextLinkToken, albums.sharing(account.id, album.id).first()?.linkToken)
        assertEquals(2, databases.get(account.id).albumItemDao().items(album.id, listOf(1, 2)).size)
    }

    @Test
    fun countsWhatCanBeShared() = runTest {
        assertEquals(QuickShareSelection(own = 2, notOwn = 1), quickShare.selection(account.id, listOf(1, 2, 5)))
    }

    @Test
    fun takesTheNextFreeNameOfTheAlbumsHere() = runTest {
        server.albums[title] = mutableListOf()
        server.albums["$title (2)"] = mutableListOf()
        albums.refresh(account)

        assertEquals("$title (3)", quickShare.share(account, listOf(1), title).albumName)
        // The names known here are not even tried.
        assertTrue(server.calls.none { it == "create $title" })
    }

    @Test
    fun takesTheNextNameWhenTheServerHasOneNotSeenHereYet() = runTest {
        server.albums[title] = mutableListOf()

        assertEquals("$title (2)", quickShare.share(account, listOf(1), title).albumName)
        assertEquals(listOf("create $title", "create $title (2)"), server.calls.filter { it.startsWith("create") })
    }

    @Test
    fun aSlashOfTheDateIsNotPartOfTheName() = runTest {
        assertEquals("Shared on 7-12-2026", quickShare.share(account, listOf(1), "Shared on 7/12/2026").albumName)
    }

    @Test
    fun nothingIsMadeWithoutOwnPhotos() = runTest {
        assertThrows(NothingToShareException::class.java) {
            runBlocking { quickShare.share(account, listOf(5), title) }
        }
        assertTrue(server.calls.isEmpty())
    }

    @Test
    fun aFailedCopyDeletesTheAlbumAgain() = runTest {
        val refused = NetworkException(NetworkFailure.OTHER, "HTTP 403", httpStatus = 403)
        server.failing = { call -> refused.takeIf { call.endsWith("/Photos/IMG_2.jpg") } }

        val thrown = assertThrows(NetworkException::class.java) {
            runBlocking { quickShare.share(account, listOf(1, 2), title) }
        }

        assertSame(refused, thrown)
        assertTrue(server.albums.isEmpty())
        assertTrue("delete $title" in server.calls)
        assertTrue(albums.albums(account.id).first().isEmpty())
    }

    @Test
    fun aRefusedLinkDeletesTheAlbumAgain() = runTest {
        server.failing = { call ->
            NetworkException(NetworkFailure.OTHER, "HTTP 403", httpStatus = 403).takeIf { call.startsWith("share") }
        }

        assertThrows(NetworkException::class.java) { runBlocking { quickShare.share(account, listOf(1), title) } }

        assertTrue(server.albums.isEmpty())
        assertTrue(albums.albums(account.id).first().isEmpty())
    }

    @Test
    fun filesBeingDeletedAreLeftOut() = runTest {
        // A queued delete of photo 2 (in its Undo window).
        val row = remotePhoto(2).toEntityForTest()
        databases.get(account.id).outboxDao().upsert(
            outboxEntity(OutboxOperation.Delete(row.path, row.etag, row), fileId = 2, etag = null, now = 0, due = 1),
        )

        assertEquals(QuickShareSelection(own = 1, notOwn = 0), quickShare.selection(account.id, listOf(1, 2)))
    }
}
