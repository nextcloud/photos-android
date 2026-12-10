/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.watch

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.domain.companion.WatchCandidate
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AppSettings
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.MemoryKind
import com.nextcloud.photos.core.model.WatchDigest
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeSettingsRepository
import com.nextcloud.photos.core.testing.testAccount
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** What the phone sends to the watch (SPEC §10): app lock, signed out, On this day, the newest memory, favourites. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rUS")
class WatchDigestBuilderTest {
    private val alice = testAccount(1)
    private val settings = FakeSettingsRepository()
    private val library = FakeWatchLibrary()
    private val loaded = mutableListOf<Long>()
    private val today = LocalDate.of(2026, 12, 10)

    private fun builder(accounts: FakeAccountRepository = FakeAccountRepository(listOf(alice))) = WatchDigestBuilder(
        context = ApplicationProvider.getApplicationContext(),
        accounts = accounts,
        settings = settings,
        library = library,
        images = { _, photo ->
            loaded += photo.fileId
            if (photo.fileId == MISSING) null else byteArrayOf(photo.fileId.toByte())
        },
        clock = Clock.fixed(Instant.parse("2026-12-10T10:00:00Z"), ZoneOffset.UTC),
    )

    private fun photo(id: Long, year: Int, favorite: Boolean = false) = WatchCandidate(
        id,
        "e$id",
        LocalDate.of(year, 12, 10).atStartOfDay().toEpochSecond(ZoneOffset.UTC),
        place = "Lisbon".takeIf { id == 1L },
        favorite = favorite,
    )

    private fun memory(id: String, kind: MemoryKind, items: List<Long>) =
        Memory(id, kind, LocalDate.of(2023, 12, 10), LocalDate.of(2023, 12, 10), items.first(), items)

    @Test
    fun appLockSendsAnEmptyLockedDigestAndReadsNothing() = runTest {
        settings.settings.value = AppSettings(appLock = true)
        val watchPackage = builder().build()
        assertEquals(WatchDigest(today.toEpochDay(), locked = true), watchPackage.digest)
        assertTrue(watchPackage.files.isEmpty())
        assertEquals(0, library.reads)
    }

    @Test
    fun withoutAccountTheWatchAsksToLogIn() = runTest {
        assertEquals(WatchDigest(today.toEpochDay(), signedOut = true), builder(FakeAccountRepository()).build().digest)
    }

    @Test
    fun onThisDayFavouritesAndThePhotoOfTheDay() = runTest {
        library.onThisDay = listOf(memory("y3", MemoryKind.YearsAgo(3), listOf(1, 2)))
        library.photos = mapOf(1L to photo(1, 2023, favorite = true), 2L to photo(2, 2023))
        library.favorites = listOf(photo(1, 2023, favorite = true), photo(5, 2025, favorite = true))
        val watchPackage = builder().build()
        val digest = watchPackage.digest
        assertEquals("3 years ago", digest.onThisDayTitle)
        assertEquals(listOf(2L, 1L), digest.photos(WatchDigest.Section.ON_THIS_DAY).map { it.id })
        // Today's favourite is not sent twice.
        assertEquals(listOf(5L), digest.photos(WatchDigest.Section.FAVORITES).map { it.id })
        assertEquals(1L, digest.photoOfTheDay)
        assertEquals("Lisbon", digest.photoOfTheDayEntry?.place)
        assertEquals(digest.files, watchPackage.files.keys)
        assertTrue(watchPackage.isConsistent())
    }

    @Test
    fun severalYearsAreOnThisDay() = runTest {
        library.onThisDay = listOf(
            memory("y1", MemoryKind.YearsAgo(1), listOf(1)),
            memory("y3", MemoryKind.YearsAgo(3), listOf(2)),
        )
        library.photos = mapOf(1L to photo(1, 2025), 2L to photo(2, 2023))
        assertEquals("On this day", builder().build().digest.onThisDayTitle)
    }

    @Test
    fun withoutOnThisDayTheNewestMemoryFillsIn() = runTest {
        library.newest = memory("r2025", MemoryKind.YearRecap(2025), listOf(3))
        library.photos = mapOf(3L to photo(3, 2025))
        val digest = builder().build().digest
        assertEquals("2025 in review", digest.onThisDayTitle)
        assertEquals(listOf(3L), digest.photos(WatchDigest.Section.ON_THIS_DAY).map { it.id })
    }

    @Test
    fun aPhotoThatCannotBeLoadedIsLeftOut() = runTest {
        library.favorites = listOf(photo(MISSING, 2020, favorite = true), photo(6, 2021, favorite = true))
        val digest = builder().build().digest
        assertEquals(listOf(6L), digest.photos.map { it.id })
        assertEquals(6L, digest.photoOfTheDay)
        assertNull(digest.onThisDayTitle)
    }

    private class FakeWatchLibrary : WatchLibrary {
        var onThisDay: List<Memory> = emptyList()
        var newest: Memory? = null
        var photos: Map<Long, WatchCandidate> = emptyMap()
        var favorites: List<WatchCandidate> = emptyList()
        var reads = 0

        override suspend fun onThisDay(account: Account): List<Memory> = onThisDay.also { reads++ }

        override suspend fun newestMemory(account: Account): Memory? = newest.also { reads++ }

        override suspend fun photos(account: Account, ids: List<Long>): List<WatchCandidate> =
            ids.mapNotNull { photos[it] }.also { reads++ }

        override suspend fun favorites(account: Account): List<WatchCandidate> = favorites.also { reads++ }

        override fun changes(account: Account): Flow<Unit> = emptyFlow()
    }

    private companion object {
        const val MISSING = 99L
    }
}
