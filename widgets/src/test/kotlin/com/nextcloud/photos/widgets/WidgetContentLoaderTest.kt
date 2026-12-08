/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.widgets

import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AppSettings
import com.nextcloud.photos.core.model.BackupPhase
import com.nextcloud.photos.core.model.BackupStatus
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.MemoryKind
import com.nextcloud.photos.core.model.WidgetConfig
import com.nextcloud.photos.core.model.WidgetInterval
import com.nextcloud.photos.core.model.WidgetSource
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeSettingsRepository
import com.nextcloud.photos.core.testing.testAccount
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** What the widgets show (SPEC §7.22): app lock, accounts, sources, rotation, the preview cache and links. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rUS")
class WidgetContentLoaderTest {
    private val alice = testAccount(1)
    private val bob = testAccount(2, server = "https://other.example.com")
    private val settings = FakeSettingsRepository()
    private val library = FakeWidgetLibrary()
    private val previews = FakeWidgetPreviews()

    /** 2026-12-08 10:30 UTC: hour slot 499 090 since 1970, position 10 of 24 photos. */
    private val now = Instant.parse("2026-12-08T10:30:00Z")

    private fun loader(accounts: FakeAccountRepository = FakeAccountRepository(listOf(alice, bob))) =
        WidgetContentLoader(
            context = ApplicationProvider.getApplicationContext(),
            accounts = accounts,
            settings = settings,
            library = library,
            backup = { flowOf(BackupStatus(BackupPhase.UP_TO_DATE)) },
            previews = previews,
            clock = Clock.fixed(now, ZoneOffset.UTC),
        )

    private fun photo(id: Long) = WidgetCandidate(id, "e$id", Instant.parse("2023-12-07T12:00:00Z").epochSecond, 0)

    @Test
    fun appLockShowsNoPhotoAndReadsNothing() = runTest {
        settings.settings.value = AppSettings(appLock = true)
        library.favorites = listOf(photo(1))
        val content = loader().photo(WidgetKind.PHOTO_FRAME, WidgetConfig(), MAX_EDGE)
        assertEquals(WidgetContent.Message(WidgetContent.Reason.LOCKED, "Favourites"), content)
        assertEquals(0, library.reads)
        assertEquals(0, previews.loads)
    }

    @Test
    fun withoutAccountTheWidgetAsksToLogIn() = runTest {
        assertEquals(
            WidgetContent.Message(WidgetContent.Reason.SIGNED_OUT, "On this day"),
            loader(FakeAccountRepository()).photo(WidgetKind.ON_THIS_DAY, WidgetConfig(), MAX_EDGE),
        )
    }

    @Test
    fun theFrameRotatesInOrderAndNamesThePlace() = runTest {
        library.favorites = (1L..24L).map(::photo)
        library.places[11] = "Lisbon"
        val config = WidgetConfig(shuffle = false, interval = WidgetInterval.HOUR)
        val content = loader().photo(WidgetKind.PHOTO_FRAME, config, MAX_EDGE) as WidgetContent.Photo
        assertEquals("Lisbon", content.title)
        assertEquals("Dec 7, 2023", content.subtitle)
        assertEquals("nc-photos://user1@cloud.example.com/photo/11", content.link)
        assertNotNull(content.image)
        assertEquals(listOf(MAX_EDGE), previews.edges)
    }

    @Test
    fun withoutPlaceTheFrameNamesTheDay() = runTest {
        library.favorites = (1L..24L).map(::photo)
        val content = loader().photo(WidgetKind.PHOTO_FRAME, WidgetConfig(shuffle = false), MAX_EDGE)
        assertEquals("Dec 7, 2023", (content as WidgetContent.Photo).title)
        assertEquals(null, content.subtitle)
    }

    @Test
    fun aPhotoWithoutPreviewOnTheDeviceIsPassedOver() = runTest {
        library.favorites = (1L..24L).map(::photo)
        previews.missing += 11L
        val content = loader().photo(WidgetKind.PHOTO_FRAME, WidgetConfig(shuffle = false), MAX_EDGE)
        assertEquals("nc-photos://user1@cloud.example.com/photo/12", (content as WidgetContent.Photo).link)
    }

    @Test
    fun nothingCachedIsAnEmptyWidget() = runTest {
        library.favorites = listOf(photo(1))
        previews.missing += 1L
        assertEquals(
            WidgetContent.Message(WidgetContent.Reason.EMPTY, "Favourites"),
            loader().photo(WidgetKind.ALBUM, WidgetConfig(), MAX_EDGE),
        )
    }

    @Test
    fun theAlbumWidgetShowsTheAlbumOfItsAccountAndOpensIt() = runTest {
        library.albums[7L] = listOf(photo(3))
        val source = WidgetSource.Album(7, "Sommer / 2025", shared = true)
        val config = WidgetConfig(account = bob.id.value, source = source)
        val content = loader().photo(WidgetKind.ALBUM, config, MAX_EDGE) as WidgetContent.Photo
        assertEquals("Sommer / 2025", content.title)
        assertEquals("nc-photos://user2@other.example.com/album/shared/Sommer%20%2F%202025", content.link)
        assertEquals(bob, library.lastAccount)
    }

    @Test
    fun aPersonsWidgetShowsTheirPhotosAndOpensThePerson() = runTest {
        library.people[4L] = listOf(photo(6))
        val config = WidgetConfig(account = alice.id.value, source = WidgetSource.Person(4, "Anna Example"))
        val content = loader().photo(WidgetKind.ALBUM, config, MAX_EDGE) as WidgetContent.Photo
        assertEquals("Anna Example", content.title)
        assertEquals("nc-photos://user1@cloud.example.com/person/Anna%20Example", content.link)
    }

    @Test
    fun aRemovedAccountFallsBackToTheOneShown() = runTest {
        library.favorites = listOf(photo(1))
        loader().photo(WidgetKind.PHOTO_FRAME, WidgetConfig(account = "gone"), MAX_EDGE)
        assertEquals(alice, library.lastAccount)
    }

    @Test
    fun onThisDaySaysHowLongAgoAndOpensItsMemory() = runTest {
        val day = LocalDate.of(2023, 12, 7)
        val memory = Memory("years-3", MemoryKind.YearsAgo(3), day, day, 5, listOf(5))
        library.onThisDay = listOf(photo(5) to memory)
        val content = loader().photo(WidgetKind.ON_THIS_DAY, WidgetConfig(), MAX_EDGE) as WidgetContent.Photo
        assertEquals("3 years ago", content.title)
        assertEquals("nc-photos://user1@cloud.example.com/memory/years-3", content.link)
    }

    @Test
    fun theBackupWidgetShowsTheStatusLine() = runTest {
        val content = loader().backup() as WidgetContent.Backup
        assertTrue(content.status.isNotEmpty())
        assertFalse(content.active)
    }

    private class FakeWidgetLibrary : WidgetLibrary {
        var favorites = emptyList<WidgetCandidate>()
        val albums = mutableMapOf<Long, List<WidgetCandidate>>()
        val people = mutableMapOf<Long, List<WidgetCandidate>>()
        var onThisDay = emptyList<Pair<WidgetCandidate, Memory>>()
        val places = mutableMapOf<Long, String>()
        var reads = 0
        var lastAccount: Account? = null

        override suspend fun photos(account: Account, source: WidgetSource): List<WidgetCandidate> {
            reads++
            lastAccount = account
            return when (source) {
                is WidgetSource.Album -> albums[source.id].orEmpty()
                is WidgetSource.Person -> people[source.id].orEmpty()
                else -> favorites
            }
        }

        override suspend fun onThisDay(account: Account): List<Pair<WidgetCandidate, Memory>> {
            reads++
            return onThisDay
        }

        override suspend fun place(account: Account, fileId: Long): String? = places[fileId]
    }

    private class FakeWidgetPreviews : WidgetPreviews {
        val missing = mutableSetOf<Long>()
        val edges = mutableListOf<Int>()
        var loads = 0

        override fun has(account: Account, fileId: Long, etag: String): Boolean = fileId !in missing

        override suspend fun load(account: Account, fileId: Long, etag: String, maxEdge: Int): Bitmap? {
            loads++
            edges += maxEdge
            return Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        }
    }

    private companion object {
        const val MAX_EDGE = 600
    }
}
