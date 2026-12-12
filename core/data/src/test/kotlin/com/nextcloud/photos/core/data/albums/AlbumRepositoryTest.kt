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
import com.nextcloud.photos.core.data.upload.UploadedMedia
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AlbumAddResult
import com.nextcloud.photos.core.model.AlbumCollaborator
import com.nextcloud.photos.core.model.AlbumFilters
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeAlbumService
import com.nextcloud.photos.core.testing.FakeFileOperations
import com.nextcloud.photos.core.testing.FakeSharedFileService
import com.nextcloud.photos.core.testing.FakeTagService
import com.nextcloud.photos.core.testing.albumFile
import com.nextcloud.photos.core.testing.remotePhoto
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** Albums offline-first: the index shows changes at once, the outbox sends them in order (AL-1…AL-5). */
@RunWith(AndroidJUnit4::class)
class AlbumRepositoryTest {
    private val server = FakeAlbumService(
        files = (1L..4).associate { "/Photos/IMG_$it.jpg" to albumFile(it) } +
            ("/Other/outside.jpg" to albumFile(9, "/Other/outside.jpg")),
    )
    private val files = FakeFileOperations()
    private val sharedFiles = FakeSharedFileService()
    private val accounts = FakeAccountRepository()
    private var now = Instant.parse("2026-12-04T10:00:00Z")
    private val clock = object : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?) = this
        override fun instant(): Instant = now
    }
    private lateinit var databases: LibraryDatabases
    private lateinit var albums: AlbumRepository
    private lateinit var covers: AlbumCoverStore
    private lateinit var outbox: Outbox
    private lateinit var library: LibraryRepository
    private lateinit var account: Account

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        val credentials = AccountCredentialsProvider(accounts)
        covers = AlbumCoverStore(AccountStorage(context), databases, credentials, sharedFiles, clock)
        albums = AlbumRepository(databases, credentials, server, { }, clock, covers)
        outbox = Outbox(databases, credentials, files, server, { }, clock, FakeTagService())
        library = LibraryRepository(databases)
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
        databases.get(account.id).mediaDao().upsert(
            (1L..3).map { remotePhoto(it).toEntityForTest() } +
                // A file shared with the user: it can't be added to albums.
                remotePhoto(5).copy(mountType = "shared").toEntityForTest(),
        )
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account.id) }

    private suspend fun list() = albums.albums(account.id).first()

    private suspend fun sendAll() {
        // Removals wait for their Undo window.
        now = now.plusSeconds(60)
        outbox.run(account)
    }

    @Test
    fun listsTheServersAlbums() = runTest {
        server.albums["Lisbon"] = mutableListOf(albumFile(1), albumFile(2))
        server.albums["Empty"] = mutableListOf()
        server.locations["Lisbon"] = "Portugal"

        albums.refresh(account)

        val list = list()
        // Albums without photos first, then the newest photos.
        assertEquals(listOf("Empty", "Lisbon"), list.map { it.name })
        val lisbon = list[1]
        assertEquals(2, lisbon.itemCount)
        assertEquals("Portugal", lisbon.location)
        assertEquals(2L, lisbon.cover?.fileId)
        // The cover's ETag comes from the index, for the preview cache.
        assertEquals("e2", lisbon.cover?.etag)
        assertTrue(lisbon.synced)
    }

    @Test
    fun refreshWithinTenMinutesIsSkippedUnlessForced() = runTest {
        albums.refresh(account)
        albums.refresh(account, force = false)
        now = now.plusSeconds(11 * 60)
        albums.refresh(account, force = false)
        assertEquals(2, server.calls.count { it == "albums" })
    }

    @Test
    fun albumsDeletedOnTheServerGo() = runTest {
        server.albums["Old"] = mutableListOf()
        albums.refresh(account)
        server.albums.remove("Old")

        albums.refresh(account)

        assertTrue(list().isEmpty())
    }

    /** The outbox runs [race] once, after the own albums were listed and before the refresh writes them. */
    private fun raceTheListing(race: suspend () -> Unit) {
        var raced = false
        server.failing = { call ->
            if (call == "list shared albums" && !raced) {
                raced = true
                runBlocking { race() }
            }
            null
        }
    }

    @Test
    fun anAlbumCreatedWhileTheListIsReadKeepsItsId() = runTest {
        // Opening Collections refreshes the list; the user creates an album meanwhile and the outbox sends it.
        val id = albums.create(account.id, "Trip")
        raceTheListing { outbox.run(account) }

        albums.refresh(account)

        // The listing read before the create does not delete the album the user has open.
        val trip = list().single()
        assertEquals(id, trip.id)
        assertTrue(trip.synced)
        assertEquals(2, server.calls.count { it == "albums" })
    }

    @Test
    fun anAlbumQueuedAndSentWhileTheListIsReadStays() = runTest {
        var id = 0L
        raceTheListing {
            id = albums.create(account.id, "Trip")
            outbox.run(account)
        }

        albums.refresh(account)

        assertEquals(listOf(id), list().map { it.id })
    }

    @Test
    fun aRenameSentWhileTheListIsReadLeavesNoGhost() = runTest {
        server.albums["Old"] = mutableListOf()
        albums.refresh(account)
        val id = list().single().id
        albums.rename(account.id, id, "New")
        raceTheListing { outbox.run(account) }

        albums.refresh(account)

        assertEquals(listOf(id to "New"), list().map { it.id to it.name })
    }

    @Test
    fun createdOfflineThenAddedRenamedAndSentInOrder() = runTest {
        server.failure = NetworkException(NetworkFailure.UNREACHABLE)
        val id = albums.create(account.id, "Trip", location = "Porto")
        assertEquals(AlbumAddResult(added = 2, notOwn = 0), albums.add(account.id, id, listOf(1, 2)))
        albums.rename(account.id, id, "Porto 2025")

        // Shown at once, not synced yet.
        val shown = list().single()
        assertEquals("Porto 2025", shown.name)
        assertEquals(2, shown.itemCount)
        assertFalse(shown.synced)
        outbox.run(account)
        assertTrue(server.albums.isEmpty())

        server.failure = null
        now = now.plusSeconds(3600)
        outbox.run(account)

        assertEquals(
            listOf("create Trip", "add Trip /Photos/IMG_1.jpg", "add Trip /Photos/IMG_2.jpg", "rename Trip Porto 2025"),
            server.calls,
        )
        assertEquals(listOf(1L, 2L), server.albums.getValue("Porto 2025").map { it.fileId })
        assertEquals("Porto", server.locations["Porto 2025"])
        assertTrue(list().single().synced)
    }

    @Test
    fun anUploadDroppedOntoTheAlbumIsAddedAndSent() = runTest {
        server.albums["Lisbon"] = mutableListOf()
        server.files = server.files + ("/Photos/new.jpg" to albumFile(40, "/Photos/new.jpg"))
        albums.refresh(account)
        val id = list().single().id
        val uploaded = UploadedMedia(40, "/Photos/new.jpg", "image/jpeg", 1000, 1_700_000_000, "e40")

        albums.addUploaded(account.id, id, uploaded)
        // Twice (a retried upload) adds it once.
        albums.addUploaded(account.id, id, uploaded)

        val shown = library.albumTimeline(account.id, id).first().single()
        assertEquals(40L, shown.fileId)
        outbox.run(account)
        assertEquals(listOf("add Lisbon /Photos/new.jpg"), server.calls.filter { it.startsWith("add") })
        assertEquals(listOf(40L), server.albums.getValue("Lisbon").map { it.fileId })
    }

    @Test
    fun anEditedCopyGoesIntoTheOwnAlbumsOfTheOriginal() = runTest {
        server.albums["Lisbon"] = mutableListOf(albumFile(1))
        server.albums["Porto"] = mutableListOf(albumFile(2))
        // Pulled in by a smart filter: the copy is not added there.
        server.albums["Filtered"] = mutableListOf(albumFile(1).copy(origin = "filters"))
        server.files = server.files + ("/Photos/IMG_1 (edited).jpg" to albumFile(41, "/Photos/IMG_1 (edited).jpg"))
        albums.refresh(account)
        list().forEach { albums.refreshContent(account, it.id) }
        val copy = UploadedMedia(41, "/Photos/IMG_1 (edited).jpg", "image/jpeg", 1000, 1_700_000_000, "e41")

        assertEquals(1, albums.addCopy(account.id, 1, copy))

        val lisbon = list().single { it.name == "Lisbon" }.id
        assertEquals(setOf(1L, 41L), library.albumTimeline(account.id, lisbon).first().map { it.fileId }.toSet())
        outbox.run(account)
        assertEquals(listOf("add Lisbon /Photos/IMG_1 (edited).jpg"), server.calls.filter { it.startsWith("add") })
        // A photo in no album: nothing to add.
        assertEquals(0, albums.addCopy(account.id, 3, copy.copy(fileId = 42)))
    }

    /** SH-9: more photos in a shared album, a new shared album; not on the first listing, seen once opened. */
    @Test
    fun activityInSharedAlbums() = runTest {
        val bob = AlbumCollaborator("bob", "Bob", AlbumCollaborator.Type.USER)
        val trip = server.share("Trip", bob, listOf(albumFile(1)))
        albums.refresh(account)
        assertTrue("the first listing is the baseline", albums.activity(account.id).first().isEmpty())

        server.shared.getValue(trip) += albumFile(2)
        server.share("Porto", bob, listOf(albumFile(3)))
        albums.refresh(account)

        val activity = albums.activity(account.id).first().sortedBy { it.title }
        assertEquals(listOf("Porto" to true, "Trip" to false), activity.map { it.title to it.newAlbum })
        assertEquals(1, activity.single { it.title == "Trip" }.added)
        assertEquals("Bob", activity.first().owner)
        // Opening the album marks it seen.
        albums.refreshContent(account, activity.single { it.title == "Trip" }.albumId)
        assertEquals(listOf("Porto"), albums.activity(account.id).first().map { it.title })
        albums.markActivitySeen(account.id)
        assertTrue(albums.activity(account.id).first().isEmpty())
    }

    /** AL-6: the filters go to the server, the photos it adds come with them and cannot be removed. */
    @Test
    fun smartFiltersAreSavedAndTheirPhotosStay() = runTest {
        server.albums["Lisbon"] = mutableListOf(albumFile(1))
        server.filtered = { if ("Lisbon" in it) listOf(albumFile(2)) else emptyList() }
        albums.refresh(account)
        val id = list().single().id
        albums.refreshContent(account, id)
        val filters = AlbumFilters(
            dateRanges = listOf(AlbumFilters.DateRange(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 1, 31))),
            places = listOf("Lisbon"),
        )

        albums.setFilters(account, id, filters)

        assertEquals(filters, list().single().filters)
        assertEquals(1, albums.filteredCount(account.id, id).first())
        assertEquals(setOf(1L, 2L), library.albumTimeline(account.id, id).first().map { it.fileId }.toSet())
        assertEquals(listOf(1L), albums.removable(account.id, id, listOf(1, 2)))
        // Read back by the next listing.
        albums.refresh(account)
        assertEquals(filters, list().single().filters)
    }

    @Test
    fun anUploadForAnAlbumThatIsGoneIsNotAdded() = runTest {
        albums.addUploaded(account.id, 99, UploadedMedia(40, "/Photos/new.jpg", "image/jpeg", 1000, 0, null))
        outbox.run(account)
        assertTrue(server.calls.none { it.startsWith("add") })
    }

    @Test
    fun aRefreshKeepsQueuedChanges() = runTest {
        server.albums["Lisbon"] = mutableListOf(albumFile(1))
        albums.refresh(account)
        val id = list().single().id
        server.failure = NetworkException(NetworkFailure.UNREACHABLE)
        albums.rename(account.id, id, "Lisboa")
        val created = albums.create(account.id, "New")
        server.failure = null

        albums.refresh(account)

        assertEquals(setOf("Lisboa", "New"), list().map { it.name }.toSet())
        assertTrue(list().any { it.id == created })
    }

    @Test
    fun contentKeepsQueuedAddsAndRemovals() = runTest {
        server.albums["Lisbon"] = mutableListOf(albumFile(1), albumFile(2))
        albums.refresh(account)
        val id = list().single().id
        albums.refreshContent(account, id)
        assertEquals(listOf(2L, 1L), library.albumTimeline(account.id, id).first().map { it.fileId })

        albums.add(account.id, id, listOf(3))
        albums.remove(account.id, id, listOf(1))
        albums.refreshContent(account, id)

        assertEquals(listOf(3L, 2L), library.albumTimeline(account.id, id).first().map { it.fileId })
    }

    @Test
    fun photosOutsideTheTimelineFoldersShowFromTheAlbum() = runTest {
        server.albums["Mixed"] = mutableListOf(albumFile(1), albumFile(9, "/Other/outside.jpg"))
        albums.refresh(account)
        val id = list().single().id

        albums.refreshContent(account, id)

        assertEquals(listOf(9L, 1L), library.albumTimeline(account.id, id).first().map { it.fileId })
        // The viewer, share and save find it too.
        assertEquals("/Other/outside.jpg", library.item(account.id, 9).first()?.path)
        assertEquals(listOf(1L, 9L), library.items(account.id, listOf(1, 9)).map { it.fileId })
    }

    @Test
    fun onlyOwnFilesAreAddedAndOnlyOnce() = runTest {
        val id = albums.create(account.id, "Mine")

        assertEquals(AlbumAddResult(added = 1, notOwn = 1), albums.add(account.id, id, listOf(1, 5)))
        assertEquals(AlbumAddResult(added = 0, notOwn = 0), albums.add(account.id, id, listOf(1)))
    }

    @Test
    fun thePickerOffersOwnPhotosThatAreNotInTheAlbum() = runTest {
        // AL-4: the picker inside an album leaves out shared files and what the album has (also queued adds).
        val id = albums.create(account.id, "Mine")
        assertEquals(listOf(3L, 2L, 1L), library.albumCandidates(account.id, id).first().map { it.fileId })
        assertEquals(1, library.sharedCount(account.id).first())

        albums.add(account.id, id, listOf(2))

        assertEquals(listOf(3L, 1L), library.albumCandidates(account.id, id).first().map { it.fileId })
        // Another album's content does not matter.
        val other = albums.create(account.id, "Other")
        assertEquals(listOf(3L, 2L, 1L), library.albumCandidates(account.id, other).first().map { it.fileId })
    }

    @Test
    fun removalIsSentAfterTheUndoWindowAndUndoKeepsIt() = runTest {
        server.albums["Lisbon"] = mutableListOf(albumFile(1), albumFile(2))
        albums.refresh(account)
        val id = list().single().id
        albums.refreshContent(account, id)

        val first = albums.remove(account.id, id, listOf(1))
        outbox.run(account)
        assertEquals(2, server.albums.getValue("Lisbon").size)
        assertEquals(1, outbox.undo(first))
        assertEquals(2, library.albumTimeline(account.id, id).first().size)

        albums.remove(account.id, id, listOf(2))
        sendAll()
        assertEquals(listOf(1L), server.albums.getValue("Lisbon").map { it.fileId })
        assertTrue(server.calls.contains("remove Lisbon 2-IMG_2.jpg"))
    }

    @Test
    fun deleteRemovesTheAlbumButNotThePhotos() = runTest {
        server.albums["Lisbon"] = mutableListOf(albumFile(1))
        albums.refresh(account)
        val id = list().single().id

        albums.delete(account.id, id)
        assertTrue(list().isEmpty())
        // Not on the server yet: a refresh does not bring it back.
        server.failure = null
        albums.refresh(account)
        assertTrue(list().isEmpty())

        outbox.run(account)
        assertTrue(server.albums.isEmpty())
        assertNull(databases.get(account.id).albumDao().get(id))
        assertEquals(3, library.items(account.id, listOf(1, 2, 3)).size)
    }

    @Test
    fun anAlbumNotOnTheServerYetIsDeletedLocally() = runTest {
        server.failure = NetworkException(NetworkFailure.UNREACHABLE)
        val id = albums.create(account.id, "Draft")
        albums.add(account.id, id, listOf(1))

        albums.delete(account.id, id)
        server.failure = null
        outbox.run(account)

        assertTrue(server.calls.isEmpty())
        assertEquals(0, outbox.pendingCount(account.id).first())
    }

    @Test
    fun anExistingNameOnTheServerBecomesTheAlbum() = runTest {
        server.albums["Trip"] = mutableListOf(albumFile(1))
        val id = albums.create(account.id, "Trip")

        outbox.run(account)
        albums.refresh(account)

        assertEquals(listOf(id), list().map { it.id })
        assertTrue(list().single().synced)
    }

    @Test
    fun aRefusedRenameIsUndone() = runTest {
        server.albums["A"] = mutableListOf()
        server.albums["B"] = mutableListOf()
        albums.refresh(account)
        val a = list().single { it.name == "A" }.id

        albums.rename(account.id, a, "B")
        outbox.run(account)

        assertEquals(listOf("A", "B"), list().map { it.name }.sorted())
    }

    @Test
    fun aRefusedAddLeavesTheAlbum() = runTest {
        server.albums["Lisbon"] = mutableListOf()
        albums.refresh(account)
        val id = list().single().id
        server.files = emptyMap()
        albums.add(account.id, id, listOf(1))

        outbox.run(account)

        assertTrue(library.albumTimeline(account.id, id).first().isEmpty())
    }

    @Test
    fun aDeletedPhotoLeavesItsAlbumsAndUndoBringsItBack() = runTest {
        server.albums["Lisbon"] = mutableListOf(albumFile(1), albumFile(9, "/Other/outside.jpg"))
        albums.refresh(account)
        val id = list().single().id
        albums.refreshContent(account, id)

        val pending = outbox.delete(account.id, listOf(1, 9))
        assertTrue(library.albumTimeline(account.id, id).first().isEmpty())
        // A read of the album while the delete is queued does not bring them back.
        albums.refreshContent(account, id)
        assertTrue(library.albumTimeline(account.id, id).first().isEmpty())

        assertEquals(2, outbox.undo(pending))
        assertEquals(listOf(9L, 1L), library.albumTimeline(account.id, id).first().map { it.fileId })
        assertEquals(listOf(1L), library.items(account.id, listOf(1)).map { it.fileId })
    }

    @Test
    fun favouriteOfAPhotoOnlyInAnAlbumIsSent() = runTest {
        server.albums["Mixed"] = mutableListOf(albumFile(9, "/Other/outside.jpg"))
        albums.refresh(account)
        albums.refreshContent(account, list().single().id)

        outbox.setFavorite(account.id, listOf(9), true)
        outbox.run(account)

        assertTrue(library.item(account.id, 9).first()!!.favorite)
        assertEquals(listOf("/Other/outside.jpg" to true), files.favorites)
    }

    // AL-3: description and location

    @Test
    fun editQueuesLocationAndDescriptionAndARefreshKeepsThem() = runTest {
        server.albums["Lisbon"] = mutableListOf(albumFile(1))
        albums.refresh(account)
        val id = list().single().id

        albums.edit(account.id, id, "Lisbon", location = "Portugal", description = "Summer 2025")
        albums.refresh(account)

        val shown = list().single()
        assertEquals("Portugal", shown.location)
        assertEquals("Summer 2025", shown.description)
        assertFalse(shown.synced)
        outbox.run(account)
        assertTrue("update Lisbon Portugal Summer 2025" in server.calls)
        assertEquals("Summer 2025", server.descriptions["Lisbon"])
        albums.refresh(account)
        assertEquals("Summer 2025", list().single().description)
        assertTrue(list().single().synced)
    }

    @Test
    fun editWithoutChangesQueuesNothingAndARenameStaysARename() = runTest {
        server.albums["Lisbon"] = mutableListOf()
        server.locations["Lisbon"] = "Portugal"
        albums.refresh(account)
        val id = list().single().id

        albums.edit(account.id, id, "Lisboa", location = "Portugal", description = null)
        outbox.run(account)

        assertEquals(
            listOf("rename Lisbon Lisboa"),
            server.calls.filter {
                it.startsWith("rename") ||
                    it.startsWith("update")
            },
        )
    }

    @Test
    fun aRefusedEditIsUndone() = runTest {
        server.albums["Lisbon"] = mutableListOf()
        server.locations["Lisbon"] = "Portugal"
        albums.refresh(account)
        val id = list().single().id
        albums.edit(account.id, id, "Lisbon", location = "Spain", description = "x".repeat(10))
        // The server refuses the description (stock Photos answers 404 for the property).
        server.failure = NetworkException(NetworkFailure.OTHER, "HTTP 403", httpStatus = 403)

        outbox.run(account)

        assertEquals("Portugal", list().single().location)
        assertEquals("", list().single().description)
    }

    @Test
    fun createSendsTheDescription() = runTest {
        albums.create(account.id, "Trip", location = "Porto", description = "With friends")
        outbox.run(account)
        assertEquals("With friends", server.descriptions["Trip"])
        assertEquals("With friends", list().single().description)
    }

    // AL-7: covers, shared with iOS in /.nextcloud-photos/album-covers.json

    private fun coversFile() = sharedFiles.text(COVERS).orEmpty()

    @Test
    fun aChosenCoverShowsAtOnceAndIsWrittenToTheCoversFile() = runTest {
        server.albums["Lisbon"] = mutableListOf(albumFile(1), albumFile(2))
        albums.refresh(account)
        val id = list().single().id
        albums.refreshContent(account, id)
        assertEquals(2L, list().single().cover?.fileId)
        assertFalse(list().single().coverChosen)

        albums.setCover(account, id, 1, serverCover = false)

        assertEquals(1L, list().single().cover?.fileId)
        assertTrue(list().single().coverChosen)
        assertTrue("\"own:Lisbon\"" in coversFile())
        assertTrue("\"cover\": 1" in coversFile())
        assertEquals(listOf("write $COVERS new"), sharedFiles.calls.filter { it.startsWith("write") })
        // Without the extended API the server's cover is not touched.
        outbox.run(account)
        assertTrue(server.calls.none { it.startsWith("update") })
    }

    @Test
    fun onExtendedServersTheServersCoverIsSetToo() = runTest {
        server.albums["Lisbon"] = mutableListOf(albumFile(1), albumFile(2))
        albums.refresh(account)
        val id = list().single().id

        albums.setCover(account, id, 1, serverCover = true)
        outbox.run(account)
        assertEquals(1L, server.covers["Lisbon"])

        albums.setCover(account, id, null, serverCover = true)
        outbox.run(account)
        assertEquals(-1L, server.covers["Lisbon"])
        assertFalse(list().single().coverChosen)
    }

    @Test
    fun coversChosenOnAnotherDeviceShowAfterARefresh() = runTest {
        server.albums["Lisbon"] = mutableListOf(albumFile(1), albumFile(2))
        sharedFiles.put(
            COVERS,
            """{"version":1,"albums":{"own:Lisbon":{"cover":1,"effect":"depth","updated":"2026-12-01T10:00:00Z"}}}""",
        )

        albums.refresh(account)

        assertEquals(1L, list().single().cover?.fileId)
        assertTrue(list().single().coverChosen)
        // Nothing changed here: nothing is written.
        assertTrue(sharedFiles.calls.none { it.startsWith("write") })
    }

    @Test
    fun aChangeOnAnotherDeviceMeanwhileIsMergedNotOverwritten() = runTest {
        server.albums["Lisbon"] = mutableListOf(albumFile(1), albumFile(2))
        server.albums["Rome"] = mutableListOf(albumFile(3))
        sharedFiles.put(COVERS, """{"version":1,"future":"keep","albums":{}}""")
        albums.refresh(account)
        val lisbon = list().single { it.name == "Lisbon" }.id
        // iOS writes its choice for Rome between our read and our write: our If-Match fails with 412.
        var once = true
        sharedFiles.beforeWrite = {
            if (once) {
                once = false
                sharedFiles.put(
                    COVERS,
                    """{"version":1,"future":"keep","albums":{"own:Rome":{"cover":3,"effect":"still",""" +
                        """"updated":"2026-12-04T09:00:00Z","fromIos":true}}}""",
                )
            }
        }

        albums.setCover(account, lisbon, 1, serverCover = false)

        val written = coversFile()
        assertTrue("own:Lisbon" in written)
        assertTrue("own:Rome" in written)
        assertTrue("\"fromIos\": true" in written)
        assertTrue("\"future\": \"keep\"" in written)
        assertEquals(2, sharedFiles.calls.count { it.startsWith("write") })
        assertEquals(3L, list().single { it.name == "Rome" }.cover?.fileId)
    }

    @Test
    fun aCoverChosenOfflineGoesUpWithTheNextRefresh() = runTest {
        server.albums["Lisbon"] = mutableListOf(albumFile(1), albumFile(2))
        albums.refresh(account)
        val id = list().single().id
        sharedFiles.failure = NetworkException(NetworkFailure.UNREACHABLE)

        albums.setCover(account, id, 1, serverCover = false)
        assertEquals(1L, list().single().cover?.fileId)
        assertEquals("", coversFile())

        sharedFiles.failure = null
        albums.refresh(account, force = false)
        assertTrue("own:Lisbon" in coversFile())
    }

    @Test
    fun aRenamedAlbumKeepsItsCover() = runTest {
        server.albums["Lisbon"] = mutableListOf(albumFile(1), albumFile(2))
        albums.refresh(account)
        val id = list().single().id
        albums.setCover(account, id, 1, serverCover = false)

        albums.rename(account.id, id, "Lisboa")
        outbox.run(account)
        albums.refresh(account)

        assertEquals(1L, list().single().cover?.fileId)
        assertTrue("own:Lisboa" in coversFile())
    }

    @Test
    fun aFileThatIsNotACoversFileIsLeftAlone() = runTest {
        server.albums["Lisbon"] = mutableListOf(albumFile(1))
        sharedFiles.put(COVERS, "<html>not json</html>")
        albums.refresh(account)
        val id = list().single().id

        albums.setCover(account, id, 1, serverCover = false)
        albums.refresh(account)

        assertEquals("<html>not json</html>", coversFile())
        // The choice is still shown on this device.
        assertEquals(1L, list().single().cover?.fileId)
    }

    private companion object {
        const val COVERS = "/.nextcloud-photos/album-covers.json"
    }
}
