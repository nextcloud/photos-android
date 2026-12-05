/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.offline

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.library.toEntityForTest
import com.nextcloud.photos.core.database.library.AlbumEntity
import com.nextcloud.photos.core.database.library.AlbumItemEntity
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AccountKind
import com.nextcloud.photos.core.model.AppSettings
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.OfflineQuality
import com.nextcloud.photos.core.model.TimelineFilter
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.FakeOfflineDownloader
import com.nextcloud.photos.core.testing.FakeOfflineScheduler
import com.nextcloud.photos.core.testing.FakeSettingsRepository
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
import java.time.ZoneOffset

/** The offline set kept in step with the index and the settings (SPEC §7.19). */
@RunWith(AndroidJUnit4::class)
class OfflineSyncTest {
    private val account =
        Account(AccountId("offline-test"), AccountKind.OWN, "https://cloud.example.com", "a", "a", "A")
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val storage = AccountStorage(context)
    private val databases = LibraryDatabases(context, storage)
    private val scheduler = FakeOfflineScheduler()
    private val downloader = FakeOfflineDownloader()
    private val settings = FakeSettingsRepository(AppSettings())
    private val clock = Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC)
    private val store = OfflineStore(databases, storage, scheduler, clock)
    private val sync = OfflineSync(databases, store, downloader, settings) { _, _ -> albumsReadable }
    private val media get() = databases.get(account.id).mediaDao()
    private var albumsReadable = true

    @Before
    fun setUp() = runTest {
        media.upsert(
            listOf(
                remotePhoto(1).toEntityForTest(),
                remotePhoto(2).toEntityForTest(),
                remotePhoto(3, path = "/Photos/clip.mp4", mimeType = "video/mp4").toEntityForTest(),
            ),
        )
    }

    @After
    fun tearDown() = runTest { storage.cleanUp(account.id) }

    @Test
    fun pinnedFilesAreDownloadedAndShownAsAvailableOffline() = runTest {
        store.pin(account.id, listOf(1, 3))
        assertEquals(listOf(account.id), scheduler.scheduled)
        assertEquals(OfflineUsage(wanted = 2, files = 0, bytes = 0, pending = 2), store.usage(account.id).first())

        assertEquals(OfflineOutcome.DONE, sync.run(account))

        assertEquals("1:e1:ORIGINALS", store.copy(account.id, 1)?.file?.readText())
        assertEquals("3:e3:ORIGINALS", store.copy(account.id, 3)?.file?.readText())
        assertNull(store.copy(account.id, 2))
        val usage = store.usage(account.id).first()
        assertEquals(2, usage.files)
        assertEquals(0, usage.pending)
        assertTrue(usage.bytes > 0)
        val timeline = LibraryRepository(databases).timeline(account.id, TimelineFilter.ALL).first()
        assertEquals(setOf(1L, 3L), timeline.filter { it.availableOffline }.map { it.fileId }.toSet())
        assertEquals(setOf(1L, 3L), timeline.filter { it.offlinePinned }.map { it.fileId }.toSet())
    }

    @Test
    fun aChangedEtagIsDownloadedAgainAndReplacesTheOldCopy() = runTest {
        store.pin(account.id, listOf(1))
        sync.run(account)
        val old = store.copy(account.id, 1)!!.file

        media.upsert(listOf(remotePhoto(1).toEntityForTest().copy(etag = "e1-edited")))
        assertEquals(1, store.usage(account.id).first().pending)
        sync.run(account)

        val copy = store.copy(account.id, 1)!!
        assertEquals("e1-edited", copy.etag)
        assertEquals("1:e1-edited:ORIGINALS", copy.file.readText())
        assertFalse("the old version is deleted", old.exists())
        assertEquals(1, store.directory(account.id).listFiles()!!.size)
        assertEquals(listOf(1L, 1L), downloader.downloads.map { it.first })
    }

    @Test
    fun aCurrentCopyIsNotDownloadedAgain() = runTest {
        store.pin(account.id, listOf(1))
        sync.run(account)
        sync.run(account)

        assertEquals(1, downloader.downloads.size)
    }

    @Test
    fun removingFromOfflineDeletesTheCopyAtOnce() = runTest {
        store.pin(account.id, listOf(1, 2))
        sync.run(account)
        val file = store.copy(account.id, 1)!!.file

        store.unpin(account.id, listOf(1))

        assertFalse(file.exists())
        assertNull(store.copy(account.id, 1))
        assertEquals(1, store.usage(account.id).first().files)
        assertEquals(setOf(2L), store.pinned(account.id, listOf(1, 2)))
    }

    @Test
    fun filesGoneFromTheLibraryLoseTheirPinAndCopy() = runTest {
        store.pin(account.id, listOf(1, 2))
        sync.run(account)
        val file = store.copy(account.id, 2)!!.file

        media.delete(listOf(2))
        sync.run(account)

        assertFalse(file.exists())
        assertEquals(OfflineUsage(wanted = 1, files = 1, bytes = 14, pending = 0), store.usage(account.id).first())
        assertEquals(emptySet<Long>(), store.pinned(account.id, listOf(2)))
    }

    @Test
    fun largePreviewsReplacePhotosButVideosStayOriginals() = runTest {
        store.pin(account.id, listOf(1, 3))
        sync.run(account)

        settings.setOfflineQuality(OfflineQuality.LARGE_PREVIEWS)
        sync.run(account)

        assertEquals(OfflineQuality.LARGE_PREVIEWS, store.copy(account.id, 1)?.quality)
        assertEquals("1:e1:LARGE_PREVIEWS", store.copy(account.id, 1)?.file?.readText())
        assertEquals(OfflineQuality.ORIGINALS, store.copy(account.id, 3)?.quality)
        assertEquals(MediaKind.VIDEO.name, media.get(3)?.kind)
        assertEquals(3, downloader.downloads.size)
    }

    @Test
    fun aConnectionProblemStopsThePassAndKeepsWhatIsDone() = runTest {
        store.pin(account.id, listOf(1, 2))
        downloader.failures[1] = NetworkException(NetworkFailure.UNREACHABLE)

        // Newest first: 2 is downloaded, 1 fails and stops the pass.
        assertEquals(OfflineOutcome.RETRY, sync.run(account))
        assertTrue(store.copy(account.id, 2) != null)
        assertEquals(1, store.usage(account.id).first().pending)
        assertTrue(
            "no partial file is left",
            store.directory(account.id).listFiles()!!.none {
                it.name.endsWith(".part")
            },
        )

        downloader.failures.clear()
        assertEquals(OfflineOutcome.DONE, sync.run(account))
        assertEquals(0, store.usage(account.id).first().pending)
    }

    @Test
    fun aFileTheServerRefusesIsSkippedUntilTheNextPass() = runTest {
        store.pin(account.id, listOf(1, 2))
        downloader.failures[2] = NetworkException(NetworkFailure.OTHER, httpStatus = 404)

        assertEquals(OfflineOutcome.DONE, sync.run(account))

        assertTrue(store.copy(account.id, 1) != null)
        assertEquals(1, store.usage(account.id).first().pending)
    }

    @Test
    fun serverErrorsAreRetried() = runTest {
        store.pin(account.id, listOf(1))
        downloader.failures[1] = NetworkException(NetworkFailure.OTHER, httpStatus = 503)

        assertEquals(OfflineOutcome.RETRY, sync.run(account))
    }

    /** AL-8: an album's photos, also one outside the timeline folders, follow the album as the server lists it. */
    @Test
    fun anAlbumKeepsItsPhotosInStepWithTheServer() = runTest {
        val albumId = album(1, 50)
        store.pinAlbum(account.id, albumId)

        assertEquals(OfflineOutcome.DONE, sync.run(account))
        assertTrue(store.copy(account.id, 1) != null)
        assertEquals("50:e50:ORIGINALS", store.copy(account.id, 50)?.file?.readText())
        assertEquals(listOf(OfflineAlbum(albumId, "Trip", items = 2, bytes = 30)), store.albums(account.id).first())

        // The server's album lost photo 50 and got photo 2.
        setItems(albumId, 1, 2)
        sync.run(account)
        assertNull(store.copy(account.id, 50))
        assertTrue(store.copy(account.id, 2) != null)
    }

    @Test
    fun copiesStayWhileAnAlbumCannotBeRead() = runTest {
        val albumId = album(1, 50)
        store.pinAlbum(account.id, albumId)
        sync.run(account)

        setItems(albumId, 1)
        albumsReadable = false
        sync.run(account)

        assertTrue("not removed without the server's word", store.copy(account.id, 50) != null)
    }

    @Test
    fun removingAnAlbumKeepsPhotosPinnedOnTheirOwn() = runTest {
        val albumId = album(1, 2)
        store.pinAlbum(account.id, albumId)
        store.pin(account.id, listOf(1))
        sync.run(account)

        store.unpinAlbum(account.id, albumId)

        assertTrue(store.copy(account.id, 1) != null)
        assertNull(store.copy(account.id, 2))
    }

    @Test
    fun aDeletedAlbumLosesItsPin() = runTest {
        val albumId = album(1)
        store.pinAlbum(account.id, albumId)
        sync.run(account)

        databases.get(account.id).albumDao().delete(albumId)
        sync.run(account)

        assertEquals(OfflineUsage(), store.usage(account.id).first())
    }

    /** An album whose content was read, with the photos [fileIds] (50 and up are not in the index). */
    private suspend fun album(vararg fileIds: Long): Long {
        val id = databases.get(account.id).albumDao()
            .insert(AlbumEntity(name = "Trip", remoteName = "Trip", contentFetchedAt = 1))
        setItems(id, *fileIds)
        return id
    }

    private suspend fun setItems(albumId: Long, vararg fileIds: Long) {
        val dao = databases.get(account.id).albumItemDao()
        dao.deleteItems(albumId)
        dao.upsertItems(fileIds.map { albumItem(albumId, it) })
    }

    private fun albumItem(albumId: Long, fileId: Long) = AlbumItemEntity(
        albumId = albumId,
        fileId = fileId,
        childName = "$fileId-IMG_$fileId.jpg",
        origin = "user",
        path = "/Albums/IMG_$fileId.jpg",
        name = "IMG_$fileId.jpg",
        mimeType = "image/jpeg",
        kind = MediaKind.IMAGE.name,
        size = 10,
        etag = "e$fileId",
        modifiedTime = fileId,
        captureTime = fileId,
        width = null,
        height = null,
        latitude = null,
        longitude = null,
        place = null,
        favorite = false,
        permissions = null,
        hasPreview = true,
        blurHash = null,
        livePhotoPeer = null,
        isLivePhotoVideo = false,
    )

    @Test
    fun removeAllDeletesPinsAndFiles() = runTest {
        store.pin(account.id, listOf(1, 2, 3))
        sync.run(account)

        store.removeAll(account.id)

        assertEquals(OfflineUsage(), store.usage(account.id).first())
        assertFalse(store.directory(account.id).exists())
        assertTrue(sync.run(account) == OfflineOutcome.DONE && downloader.downloads.size == 3)
    }
}
