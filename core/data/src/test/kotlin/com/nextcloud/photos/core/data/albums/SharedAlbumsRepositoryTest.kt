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
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.library.toEntityForTest
import com.nextcloud.photos.core.data.outbox.Outbox
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AlbumAddResult
import com.nextcloud.photos.core.model.AlbumCollaborator
import com.nextcloud.photos.core.model.AlbumOwner
import com.nextcloud.photos.core.model.AlbumPhotosSortOrder
import com.nextcloud.photos.core.model.AlbumSharing
import com.nextcloud.photos.core.model.MediaPaths
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeAlbumService
import com.nextcloud.photos.core.testing.FakeFileOperations
import com.nextcloud.photos.core.testing.FakeSharedFileService
import com.nextcloud.photos.core.testing.FakeTagService
import com.nextcloud.photos.core.testing.albumFile
import com.nextcloud.photos.core.testing.othersAlbumFile
import com.nextcloud.photos.core.testing.remotePhoto
import kotlinx.coroutines.flow.first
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

/**
 * Albums shared with the user (SH-3) offline-first: listed with their owner, others' photos shown but not changed, own
 * photos added and removed, leaving through the outbox; and who own albums are shared with, kept for the cards.
 */
@RunWith(AndroidJUnit4::class)
class SharedAlbumsRepositoryTest {
    private val server = FakeAlbumService(files = (1L..3).associate { "/Photos/IMG_$it.jpg" to albumFile(it) })
    private val files = FakeFileOperations()
    private val accounts = FakeAccountRepository()
    private var now = Instant.parse("2026-12-07T10:00:00Z")
    private val clock = object : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?) = this
        override fun instant(): Instant = now
    }
    private val bob = AlbumCollaborator("bob", "Bob Example", AlbumCollaborator.Type.USER)
    private lateinit var databases: LibraryDatabases
    private lateinit var albums: AlbumRepository
    private lateinit var outbox: Outbox
    private lateinit var library: LibraryRepository
    private lateinit var account: Account

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        val credentials = AccountCredentialsProvider(accounts)
        val covers = AlbumCoverStore(AccountStorage(context), databases, credentials, FakeSharedFileService(), clock)
        albums = AlbumRepository(databases, credentials, server, { }, clock, covers)
        outbox = Outbox(databases, credentials, files, server, { }, clock, FakeTagService())
        library = LibraryRepository(databases)
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
        databases.get(account.id).mediaDao().upsert((1L..3).map { remotePhoto(it).toEntityForTest() })
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account.id) }

    private suspend fun list() = albums.albums(account.id).first()

    private suspend fun sharedAlbum() = list().single { it.sharedWithMe }

    private suspend fun sendAll() {
        // Removals wait for their Undo window.
        now = now.plusSeconds(60)
        outbox.run(account)
    }

    @Test
    fun sharedAlbumsAreListedWithTheirTitleAndOwner() = runTest {
        server.albums["Lisbon (bob)"] = mutableListOf()
        server.share("Lisbon", bob, listOf(othersAlbumFile(20), othersAlbumFile(21)))

        albums.refresh(account)

        val shared = sharedAlbum()
        assertEquals("Lisbon", shared.name)
        assertEquals(AlbumOwner("bob", "Bob Example"), shared.owner)
        assertEquals(2, shared.itemCount)
        assertEquals(21L, shared.cover?.fileId)
        // The title is not the server's name, and that is no change waiting to sync.
        assertTrue(shared.synced)
        // An own album of the same name as the shared one's server name is another album.
        val own = list().single { !it.sharedWithMe }
        assertEquals("Lisbon (bob)", own.name)
        assertNull(own.owner)
    }

    @Test
    fun anAlbumNoLongerSharedGoesAndOwnAlbumsStay() = runTest {
        server.albums["Mine"] = mutableListOf()
        val name = server.share("Lisbon", bob)
        albums.refresh(account)
        assertEquals(2, list().size)

        server.shared.remove(name)
        albums.refresh(account)

        assertEquals(listOf("Mine"), list().map { it.name })
    }

    @Test
    fun othersPhotosShowFromTheAlbumAndOpenThroughIt() = runTest {
        val name = server.share("Lisbon", bob, listOf(othersAlbumFile(20, "Frog.jpg"), albumFile(1)))
        albums.refresh(account)
        val id = sharedAlbum().id

        albums.refreshContent(account, id)

        val photos = library.albumTimeline(account.id, id, AlbumPhotosSortOrder.OLDEST).first()
        assertEquals(setOf(1L, 20L), photos.map { it.fileId }.toSet())
        val others = photos.single { it.fileId == 20L }
        assertFalse(others.isInOwnFiles)
        assertEquals("dav:/photos/alice/sharedalbums/$name/20-Frog.jpg", others.path)
        assertEquals("/photos/alice/sharedalbums/$name/20-Frog.jpg", MediaPaths.davRootPath(others.path))
        assertTrue(photos.single { it.fileId == 1L }.isInOwnFiles)
        assertEquals("items shared $name", server.calls.last())
        // The viewer finds the photo through the album.
        assertFalse(library.item(account.id, 20).first()!!.isInOwnFiles)
    }

    @Test
    fun ownPhotosAreAddedOthersAreLeftOut() = runTest {
        val name = server.share("Lisbon", bob, listOf(othersAlbumFile(20)))
        albums.refresh(account)
        val id = sharedAlbum().id
        albums.refreshContent(account, id)

        // Another user's photo from this album can't be added to another album; own ones can be added here.
        val mine = albums.create(account.id, "Mine")
        assertEquals(AlbumAddResult(added = 0, notOwn = 1), albums.add(account.id, mine, listOf(20)))
        assertEquals(AlbumAddResult(added = 2, notOwn = 0), albums.add(account.id, id, listOf(1, 2)))
        sendAll()

        assertEquals(
            listOf("add shared $name /Photos/IMG_1.jpg", "add shared $name /Photos/IMG_2.jpg"),
            server.calls.filter { it.startsWith("add") },
        )
        assertEquals(setOf(20L, 1L, 2L), server.shared.getValue(name).map { it.fileId }.toSet())
    }

    @Test
    fun onlyOwnPhotosAreRemoved() = runTest {
        val name = server.share("Lisbon", bob, listOf(othersAlbumFile(20), albumFile(1)))
        albums.refresh(account)
        val id = sharedAlbum().id
        albums.refreshContent(account, id)

        assertEquals(listOf(1L), albums.removable(account.id, id, listOf(1, 20)))
        val pending = albums.remove(account.id, id, listOf(1, 20))
        assertEquals(1, pending.operationIds.size)
        sendAll()

        assertEquals(listOf("remove shared $name 1-IMG_1.jpg"), server.calls.filter { it.startsWith("remove") })
        assertEquals(listOf(20L), server.shared.getValue(name).map { it.fileId })
    }

    @Test
    fun othersPhotosAreNeitherFavouritedNorDeleted() = runTest {
        server.share("Lisbon", bob, listOf(othersAlbumFile(20)))
        albums.refresh(account)
        val id = sharedAlbum().id
        albums.refreshContent(account, id)

        outbox.setFavorite(account.id, listOf(20), true)
        val pending = outbox.delete(account.id, listOf(20))
        sendAll()

        assertTrue(pending.operationIds.isEmpty())
        assertTrue(files.favorites.isEmpty())
        assertTrue(files.deletes.isEmpty())
        val photo = library.albumTimeline(account.id, id, AlbumPhotosSortOrder.OLDEST).first().single()
        assertFalse(photo.favorite)
    }

    @Test
    fun leavingHidesTheAlbumAtOnceAndLeavesOnTheServer() = runTest {
        val name = server.share("Lisbon", bob, listOf(othersAlbumFile(20)))
        albums.refresh(account)
        val id = sharedAlbum().id

        albums.delete(account.id, id)
        assertTrue(list().isEmpty())
        // A refresh before the outbox ran keeps it hidden.
        albums.refresh(account)
        assertTrue(list().isEmpty())
        sendAll()

        assertTrue("delete shared $name" in server.calls)
        assertTrue(server.shared.isEmpty())
        albums.refresh(account)
        assertTrue(list().isEmpty())
    }

    @Test
    fun ownAlbumsKeepWhoTheyAreSharedWith() = runTest {
        val link = AlbumCollaborator("Token0123456789abcdefABCDEF01234", "Public link", AlbumCollaborator.Type.LINK)
        server.albums["Lisbon"] = mutableListOf()
        server.collaborators["Lisbon"] = listOf(bob, link)

        albums.refresh(account)

        val lisbon = list().single()
        assertEquals(listOf(bob, link), lisbon.collaborators)
        assertEquals(AlbumSharing(listOf(bob, link)), albums.sharing(account.id, lisbon.id).first())

        // The share sheet's changes show at once, without a new listing.
        albums.rememberSharing(account.id, "Lisbon", AlbumSharing(listOf(link)))
        assertEquals(listOf(link), list().single().collaborators)
    }
}
