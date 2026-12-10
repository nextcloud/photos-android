/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.cleanup

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.albums.toAlbumItem
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.toEntityForTest
import com.nextcloud.photos.core.database.library.ARCHIVE_ROOT
import com.nextcloud.photos.core.database.library.AlbumEntity
import com.nextcloud.photos.core.domain.cleanup.Cleanup
import com.nextcloud.photos.core.domain.cleanup.Duplicates
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.remotePhoto
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Clean up from the index (SPEC §7.15): the store queries keep every candidate the rules need, and no more. */
@RunWith(AndroidJUnit4::class)
class CleanupRepositoryTest {
    private val accounts = FakeAccountRepository()
    private lateinit var databases: LibraryDatabases
    private lateinit var repository: CleanupRepository
    private lateinit var account: Account

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        repository = CleanupRepository(databases)
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account.id) }

    @Test
    fun duplicatesFromTheIndex() = runTest {
        val db = databases.get(account.id)
        db.mediaDao().upsert(
            listOf(
                remotePhoto(1, time = T, path = "/Photos/a.jpg").toEntityForTest().copy(uploadTime = T + 5),
                remotePhoto(2, time = T, path = "/Backup/a.jpg").toEntityForTest().copy(uploadTime = T + 1),
                remotePhoto(3, time = T, path = "/Other/a.jpg").toEntityForTest().copy(sourceRoot = ARCHIVE_ROOT),
                remotePhoto(4, time = T + 1, path = "/Photos/b.jpg").toEntityForTest(),
                remotePhoto(5, time = T, path = "/Photos/c.jpg").toEntityForTest().copy(width = null, height = null),
            ),
        )
        val sets = repository.duplicates(account.id).first()
        assertEquals(1, sets.size)
        assertEquals(listOf(2L, 1L), sets[0].group.items.map { it.fileId })
        assertEquals(Duplicates.Keeper(2, Duplicates.KeepReason.OLDEST), sets[0].suggested)
        assertEquals(1000L, sets[0].group.wastedBytes)
    }

    @Test
    fun candidatesFromTheIndex() = runTest {
        val big = Cleanup.LARGE_VIDEO_SIZE + 1
        databases.get(account.id).mediaDao().upsert(
            listOf(
                remotePhoto(1, path = "/Photos/Screenshot_2024.jpg").toEntityForTest(),
                remotePhoto(2, path = "/InstantUpload/Screenshots/IMG_1.jpg").toEntityForTest(),
                remotePhoto(3, path = "/Photos/IMG_3.png", mimeType = "image/png").toEntityForTest()
                    .copy(width = 1080, height = 2400),
                remotePhoto(4, path = "/Photos/film.mp4", mimeType = "video/mp4").toEntityForTest()
                    .copy(kind = "VIDEO", size = big),
                remotePhoto(5, path = "/Photos/Screen Recording.mov", mimeType = "video/quicktime").toEntityForTest()
                    .copy(kind = "VIDEO"),
                remotePhoto(6, path = "/Photos/IMG_6.jpg").toEntityForTest(),
                remotePhoto(7, path = "/Photos/old.mp4", mimeType = "video/mp4").toEntityForTest()
                    .copy(kind = "VIDEO", size = big, sourceRoot = ARCHIVE_ROOT),
            ),
        )
        val result = repository.candidates(account.id).first()
            .associate { c -> c.category to c.items.map { it.fileId } }
        assertEquals(
            mapOf(
                Cleanup.Category.SCREENSHOTS to listOf(1L, 2L, 3L),
                Cleanup.Category.SCREEN_RECORDINGS to listOf(5L),
                Cleanup.Category.LARGE_VIDEOS to listOf(4L),
            ),
            result,
        )
    }

    @Test
    fun albumsTheDeletedCopiesLeave() = runTest {
        val db = databases.get(account.id)
        val kept = remotePhoto(1, path = "/Photos/a.jpg").toEntityForTest()
        val copy = remotePhoto(2, path = "/Backup/a.jpg").toEntityForTest()
        db.mediaDao().upsert(listOf(kept, copy))
        val trip = db.albumDao().insert(AlbumEntity(name = "Trip", remoteName = "Trip"))
        val both = db.albumDao().insert(AlbumEntity(name = "Both", remoteName = "Both"))
        val theirs = db.albumDao().insert(AlbumEntity(name = "Theirs", remoteName = "Theirs", owner = "bob"))
        db.albumItemDao().upsertItems(
            listOf(copy.toAlbumItem(trip), copy.toAlbumItem(both), kept.toAlbumItem(both), copy.toAlbumItem(theirs)),
        )
        assertEquals(listOf(LosingAlbum(trip, "Trip")), repository.albumsLosing(account.id, listOf(2), keptId = 1))
        assertEquals(emptyList<LosingAlbum>(), repository.albumsLosing(account.id, listOf(1), keptId = 2))
    }

    private companion object {
        const val T = 1_700_000_000L
    }
}
