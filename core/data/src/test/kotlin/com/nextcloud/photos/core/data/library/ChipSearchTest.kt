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
import com.nextcloud.photos.core.database.library.TagEntity
import com.nextcloud.photos.core.database.library.TagMemberEntity
import com.nextcloud.photos.core.domain.search.SearchDates
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.SearchFilter
import com.nextcloud.photos.core.testing.remotePhoto
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.Month
import java.time.ZoneOffset

/** Search with chips over the index (SR-2): AND between kinds, OR within a kind. */
@RunWith(AndroidJUnit4::class)
class ChipSearchTest {
    private val account = AccountId("chip-search-test")
    private val zone = ZoneOffset.UTC
    private lateinit var databases: LibraryDatabases
    private lateinit var repository: LibraryRepository

    private fun at(year: Int, month: Int) = LocalDate.of(year, month, 10).atStartOfDay(zone).toEpochSecond()

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        repository = LibraryRepository(databases)
        val db = databases.get(account)
        db.mediaDao().upsert(
            listOf(
                remotePhoto(1, time = at(2023, 6), path = "/Photos/Lisbon/IMG_1.jpg").toEntityForTest()
                    .copy(place = "Lisbon", placeCountry = "Portugal"),
                remotePhoto(2, time = at(2023, 7), path = "/Photos/IMG_2.mp4", mimeType = "video/mp4", favorite = true)
                    .toEntityForTest().copy(place = "Porto", placeCountry = "Portugal"),
                remotePhoto(3, time = at(2024, 6), path = "/Photos/Berlin/IMG_3.jpg", favorite = true).toEntityForTest()
                    .copy(place = "Berlin", placeCountry = "Germany"),
                remotePhoto(4, time = at(2024, 6), path = "/.archive/IMG_4.jpg").toEntity("/.archive", generation = 0)
                    .copy(place = "Lisbon", placeCountry = "Portugal"),
            ),
        )
        db.tagDao().upsert(listOf(TagEntity(7, "Beach", true, true, true, null, 1, null)))
        db.tagDao().addMembers(listOf(TagMemberEntity(7, 1), TagMemberEntity(7, 3)))
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account) }

    private suspend fun ids(vararg chips: SearchFilter) =
        repository.searchTimeline(account, chips.toList(), zone).first().map { it.fileId }

    @Test
    fun eachKindOfChip() = runTest {
        assertEquals(listOf(1L), ids(SearchFilter.Place("Lisbon")))
        assertEquals(listOf(2L, 1L), ids(SearchFilter.Place("portugal")))
        assertEquals(listOf(3L, 1L), ids(SearchFilter.Tag(7, "Beach")))
        assertEquals(listOf(2L, 1L), ids(SearchDates.year(2023)))
        assertEquals(listOf(1L), ids(SearchDates.month(2023, Month.JUNE)))
        assertEquals(listOf(3L, 2L), ids(SearchFilter.Favorites))
        assertEquals(listOf(2L), ids(SearchFilter.Videos))
        assertEquals(listOf(3L, 1L), ids(SearchFilter.Photos))
        assertEquals(listOf(3L), ids(SearchFilter.Text("berl")))
    }

    /** At least n stars (SPEC §7.8): the highest rating tag counts, names in any case. */
    @Test
    fun ratingChipsFindPhotosWithAtLeastThatManyStars() = runTest {
        val db = databases.get(account)
        db.tagDao().upsert(
            listOf(
                TagEntity(20, "★★★", true, true, true, null, 1, null),
                TagEntity(21, "★★★★★", true, true, true, null, 1, null),
                TagEntity(22, "★", true, true, true, null, 1, null),
            ),
        )
        db.tagDao().addMembers(listOf(TagMemberEntity(20, 1), TagMemberEntity(21, 3), TagMemberEntity(22, 2)))
        assertEquals(listOf(3L, 1L), ids(SearchFilter.Rating(3)))
        assertEquals(listOf(3L), ids(SearchFilter.Rating(4)))
        assertEquals(listOf(3L, 2L, 1L), ids(SearchFilter.Rating(1)))
        assertEquals(listOf(3L), ids(SearchFilter.Rating(3), SearchFilter.Favorites))
        // The rating tags are not suggested as tags.
        assertEquals(listOf("Beach"), repository.searchVocabulary(account).first().tags.map { it.name })
    }

    @Test
    fun andBetweenKindsOrWithinAKind() = runTest {
        assertEquals(listOf(1L), ids(SearchFilter.Place("Portugal"), SearchFilter.Tag(7, "Beach")))
        assertEquals(listOf(3L, 1L), ids(SearchFilter.Place("Lisbon"), SearchFilter.Place("Berlin")))
        assertEquals(listOf(3L), ids(SearchFilter.Favorites, SearchFilter.Photos))
        assertEquals(emptyList<Long>(), ids(SearchFilter.Place("Berlin"), SearchDates.year(2023)))
    }

    @Test
    fun theArchiveAndBlankWordsFindNothing() = runTest {
        assertEquals(listOf(1L), ids(SearchFilter.Text("lisbon")))
        assertEquals(emptyList<Long>(), ids(SearchFilter.Text(" * ")))
        assertEquals(emptyList<Long>(), ids())
    }

    @Test
    fun vocabularyHasPlacesCountriesAndTagsInUse() = runTest {
        val vocabulary = repository.searchVocabulary(account).first()
        assertEquals(
            setOf("Lisbon", "Porto", "Berlin", "Portugal", "Germany"),
            vocabulary.places.toSet(),
        )
        assertEquals(listOf(SearchFilter.Tag(7, "Beach")), vocabulary.tags)
    }
}
