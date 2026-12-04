/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.library

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.domain.timeline.CaptureTime
import com.nextcloud.photos.core.domain.timeline.Grouping
import com.nextcloud.photos.core.domain.timeline.TimelineSections
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.TimelineFilter
import com.nextcloud.photos.core.network.FileExif
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.remotePhoto
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** TL-2: capture offsets read from the server's EXIF after a sync, and the timeline grouped by them. */
@RunWith(AndroidJUnit4::class)
class CaptureOffsetsTest {
    private val accounts = FakeAccountRepository()
    private val berlin = ZoneId.of("Europe/Berlin")
    private lateinit var databases: LibraryDatabases
    private lateinit var account: Account
    private val requested = mutableListOf<List<Long>>()
    private var offline = false

    /** EXIF as Nextcloud 33 has it: the server's original_date_time is the wall-clock time read as UTC. */
    private val exif = mapOf(
        TOKYO_NIGHT to mapOf("DateTimeOriginal" to "2024:06:15 00:30:00", "OffsetTimeOriginal" to "+09:00"),
        TOKYO_EVENING to mapOf("DateTimeOriginal" to "2024:06:14 20:00:00", "OffsetTimeOriginal" to "+09:00"),
        HOME to mapOf("DateTimeOriginal" to "2024:06:14 23:30:00"),
    )

    private val offsets by lazy {
        CaptureOffsets(databases, read = { _, ids ->
            requested += ids
            if (offline) throw IOException("offline")
            // GONE is not listed by the server.
            ids.filter { it != GONE }.map { FileExif(it, "e$it", exif[it].orEmpty()) }
        })
    }

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
        databases.get(account.id).mediaDao().upsert(
            listOf(
                remotePhoto(TOKYO_NIGHT, time = wallClock("2024-06-15T00:30:00")),
                remotePhoto(TOKYO_EVENING, time = wallClock("2024-06-14T20:00:00")),
                remotePhoto(HOME, time = wallClock("2024-06-14T23:30:00")),
                remotePhoto(VIDEO, time = instant("2024-06-14T18:00:00+02:00"), mimeType = "video/mp4"),
                remotePhoto(GONE, time = instant("2024-06-01T12:00:00+02:00")),
            ).map { it.toEntityForTest() },
        )
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account.id) }

    private fun wallClock(text: String) = LocalDateTime.parse(text).toEpochSecond(ZoneOffset.UTC)

    private fun instant(text: String) = OffsetDateTime.parse(text).toEpochSecond()

    private suspend fun timeline() =
        LibraryRepository(databases).timeline(account.id, TimelineFilter.ALL, zone = berlin).first()

    @Test
    fun photosGroupByTheDateWhereTheyWereTaken() = runTest {
        offsets.fill(account)

        // One request for the photos; the video has no EXIF.
        assertEquals(listOf(listOf(TOKYO_NIGHT, HOME, TOKYO_EVENING, GONE)), requested)
        val entries = timeline()
        val byId = entries.associateBy { it.fileId }
        assertEquals(instant("2024-06-15T00:30:00+09:00"), byId.getValue(TOKYO_NIGHT).captureTime)
        assertEquals(TOKYO, byId.getValue(TOKYO_NIGHT).captureOffset)
        // No offset: the camera's clock counts in the device's zone.
        assertEquals(instant("2024-06-14T23:30:00+02:00"), byId.getValue(HOME).captureTime)
        assertNull(byId.getValue(HOME).captureOffset)
        assertEquals(instant("2024-06-14T18:00:00+02:00"), byId.getValue(VIDEO).captureTime)

        val days = TimelineSections.group(entries, Grouping.DAY, berlin)
            .map { day -> day.day to day.items.map { it.fileId } }
        assertEquals(
            listOf(
                LocalDate.of(2024, 6, 15) to listOf(TOKYO_NIGHT),
                // Within a day by instant: 23:30 and 18:00 in Berlin, 20:00 in Tokyo (13:00 in Berlin).
                LocalDate.of(2024, 6, 14) to listOf(HOME, VIDEO, TOKYO_EVENING),
                LocalDate.of(2024, 6, 1) to listOf(GONE),
            ),
            days,
        )
        assertEquals(entries, CaptureTime.inTimelineOrder(entries, berlin))
    }

    @Test
    fun eachVersionIsReadOnce() = runTest {
        offsets.fill(account)
        offsets.fill(account)
        assertEquals(1, requested.size)

        // A new version of a photo is read again.
        databases.get(account.id).mediaDao()
            .upsert(
                listOf(remotePhoto(HOME, time = wallClock("2024-06-14T23:30:00")).copy(etag = "new").toEntityForTest()),
            )
        offsets.fill(account)
        assertEquals(listOf(HOME), requested.last())
    }

    @Test
    fun failuresAreQuietAndTriedAgain() = runTest {
        offline = true
        offsets.fill(account)
        assertNull(timeline().first { it.fileId == TOKYO_NIGHT }.captureOffset)

        offline = false
        offsets.fill(account)
        assertEquals(TOKYO, timeline().first { it.fileId == TOKYO_NIGHT }.captureOffset)
    }

    private companion object {
        const val TOKYO_NIGHT = 1L
        const val TOKYO_EVENING = 2L
        const val HOME = 3L
        const val VIDEO = 4L
        const val GONE = 5L
        const val TOKYO = 9 * 3600
    }
}
