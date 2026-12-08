/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.memories

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.albums.AlbumCoverStore
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.library.toEntityForTest
import com.nextcloud.photos.core.database.library.MediaCaptureEntity
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.MemoryKind
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeAlbumService
import com.nextcloud.photos.core.testing.FakeSharedFileService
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
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Memories from the library index (ME-1…ME-4): capture time zones, a memory's photos, "Save as album". */
@RunWith(AndroidJUnit4::class)
class MemoriesRepositoryTest {
    private val accounts = FakeAccountRepository()
    private val now = Instant.parse("2026-12-04T15:00:00Z")
    private val clock = object : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?): Clock = fixed(now, zone)
        override fun instant(): Instant = now
    }
    private val newYork = ZoneId.of("America/New_York")
    private lateinit var databases: LibraryDatabases
    private lateinit var memories: MemoriesRepository
    private lateinit var albums: AlbumRepository
    private lateinit var account: Account

    private fun at(y: Int, m: Int, d: Int, h: Int, zone: ZoneId = ZoneOffset.UTC): Long =
        LocalDateTime.of(y, m, d, h, 0).atZone(zone).toEpochSecond()

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        val credentials = AccountCredentialsProvider(accounts)
        val covers = AlbumCoverStore(AccountStorage(context), databases, credentials, FakeSharedFileService(), clock)
        albums = AlbumRepository(databases, credentials, FakeAlbumService(), { }, clock, covers)
        memories = MemoriesRepository(databases, LibraryRepository(databases), albums, clock)
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
        val trip = (0L until 8).map { i ->
            remotePhoto(10 + i, time = at(2026, 8, 1, 8 + i.toInt())).toEntityForTest()
                .copy(place = if (i < 5) "Lisbon" else "Porto", etag = "trip$i")
        }
        val onThisDay = listOf(
            remotePhoto(1, time = at(2025, 12, 3, 18)).toEntityForTest(),
            remotePhoto(2, time = at(2025, 12, 2, 18), favorite = true).toEntityForTest()
                .copy(blurHash = "LKO2?U%2Tw=w"),
            // Shared with the user: in the memory, but not in an album the user makes of it.
            remotePhoto(3, time = at(2025, 12, 4, 18)).toEntityForTest().copy(mountType = "shared"),
            // The hidden video of a Live Photo is never part of a memory.
            remotePhoto(4, time = at(2025, 12, 4, 18), hidden = true, mimeType = "video/quicktime").toEntityForTest(),
        )
        databases.get(account.id).mediaDao().upsert(trip + onThisDay)
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account.id) }

    @Test
    fun onThisDayAndTripsFromTheIndex() = runTest {
        val snapshot = memories.memories(account.id, ZoneOffset.UTC).first()
        val years = snapshot.onThisDay.single()
        assertEquals(MemoryKind.YearsAgo(1), years.kind)
        assertEquals(listOf(2L, 1L, 3L), years.items)
        assertEquals(2L, years.cover)
        assertEquals("e2", years.coverEtag)
        assertEquals("LKO2?U%2Tw=w", years.coverBlurHash)
        assertEquals(LocalDate.of(2025, 12, 2), years.firstDay)
        val trip = snapshot.trips.single()
        assertEquals(MemoryKind.Trip(listOf("Lisbon", "Porto")), trip.kind)
        assertEquals("trip3", trip.coverEtag) // nearest the middle of 08:00…15:00, the earlier of two
        assertNull(snapshot.recap)
    }

    @Test
    fun theDayIsTheOneWhereThePhotoWasTaken() = runTest {
        // 01:00 on 1 December 2025 in Tokyo, which Nextcloud 33 reports as 01:00 UTC (the wall-clock time as UTC).
        val wallClock = at(2025, 12, 1, 1)
        val db = databases.get(account.id)
        db.mediaDao().upsert(listOf(remotePhoto(50, time = wallClock).toEntityForTest()))
        // In New York on 4 December, "on this day" reaches back to 1 December. Without its EXIF the photo counts as
        // 1 December 01:00 UTC, which is 30 November in New York: not on this day.
        assertTrue(memories.memories(account.id, newYork).first().onThisDay.single().items.none { it == 50L })
        // With its EXIF (taken at +09:00) it is the morning of 1 December in Tokyo.
        db.mediaCaptureDao().upsert(listOf(MediaCaptureEntity(50, "e50", wallClock, 9 * 3600)))
        val memory = memories.memories(account.id, newYork).first().onThisDay.single()
        assertTrue(50L in memory.items)
        assertEquals(LocalDate.of(2025, 12, 1), memory.firstDay)
    }

    @Test
    fun aMemorysPhotosOldestFirst() = runTest {
        val id = memories.memories(account.id, ZoneOffset.UTC).first().trips.single().id
        assertEquals((10L..17).toList(), memories.timeline(account.id, id, ZoneOffset.UTC).first().map { it.fileId })
        assertNull(memories.memory(account.id, "trip-0", ZoneOffset.UTC).first())
    }

    @Test
    fun saveAsAlbumTakesTheOwnPhotosAndAFreeName() = runTest {
        albums.create(account.id, "Lisbon & Porto")
        val snapshot = memories.memories(account.id, ZoneOffset.UTC).first()
        val trip = memories.saveAsAlbum(account.id, snapshot.trips.single(), "Lisbon & Porto", "Trip")
        assertEquals("Lisbon & Porto (2)", trip.name)
        assertEquals(8, trip.added)
        assertEquals(0, trip.notOwn)
        val album = albums.album(account.id, trip.albumId).first()!!
        assertEquals("Lisbon & Porto", album.location)

        val years = memories.saveAsAlbum(account.id, snapshot.onThisDay.single(), "2/12/2025 – 4/12/2025", "Memory")
        assertEquals("2-12-2025 – 4-12-2025", years.name)
        assertEquals(2, years.added)
        assertEquals(1, years.notOwn)
        assertEquals("", albums.album(account.id, years.albumId).first()!!.location)
    }
}
