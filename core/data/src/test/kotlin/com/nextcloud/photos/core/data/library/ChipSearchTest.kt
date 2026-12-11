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
import com.nextcloud.photos.core.database.library.AlbumEntity
import com.nextcloud.photos.core.database.library.AlbumItemEntity
import com.nextcloud.photos.core.database.library.CaptureCamera
import com.nextcloud.photos.core.database.library.MediaCaptureEntity
import com.nextcloud.photos.core.database.library.TagEntity
import com.nextcloud.photos.core.database.library.TagMemberEntity
import com.nextcloud.photos.core.domain.search.SearchDates
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.MediaKind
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

    /**
     * Others' photos only known from a shared album (iOS `photosOfSharedAlbumsThatAreNotInTheIndexAreFound`): by the
     * album's title, their name or place, the album chip with the other criteria; not by searches without words or
     * album, and not by chips only own files have.
     */
    @Test
    fun photosOnlyInSharedAlbums() = runTest {
        val db = databases.get(account)
        val family = db.albumDao().insert(AlbumEntity(name = "Family", remoteName = "Family (anna)", owner = "anna"))
        db.albumItemDao().upsertItems(
            listOf(
                member(family, 1, "IMG_1.jpg", at(2023, 6)),
                member(family, 100, "sunset.jpg", at(2024, 8), place = "Zürich"),
                member(family, 101, "dinner.jpg", at(2023, 1)),
            ),
        )
        assertEquals(listOf(100L, 1L, 101L), ids(SearchFilter.Text("family")))
        assertEquals(listOf(100L), ids(SearchFilter.Text("sunset")))
        assertEquals(listOf(100L), ids(SearchFilter.Text("zurich")))
        assertEquals(listOf(101L), ids(SearchFilter.Text("family dinner")))
        val chip = SearchFilter.Album(family, "Family")
        assertEquals(listOf(100L, 1L, 101L), ids(chip))
        assertEquals(listOf(1L, 101L), ids(chip, SearchDates.year(2023)))
        assertEquals(emptyList<Long>(), ids(SearchFilter.Place("Zürich")))
        assertEquals(listOf(1L), ids(SearchFilter.Text("family"), SearchFilter.Tag(7, "Beach")))
    }

    private fun member(album: Long, fileId: Long, name: String, time: Long, place: String? = null) = AlbumItemEntity(
        albumId = album,
        fileId = fileId,
        childName = "$fileId-$name",
        origin = "user",
        path = "photos/anna/albums/Family/$fileId-$name",
        name = name,
        mimeType = "image/jpeg",
        kind = MediaKind.IMAGE.name,
        size = 10,
        etag = "f$fileId",
        modifiedTime = time,
        captureTime = time,
        width = null,
        height = null,
        latitude = null,
        longitude = null,
        place = place,
        favorite = false,
        permissions = null,
        hasPreview = true,
        blurHash = null,
        livePhotoPeer = null,
        isLivePhotoVideo = false,
    )

    /**
     * Camera and lens (iOS SPEC §22.3): the names Insights shows, OR within cameras, AND with the rest; photos whose
     * camera data was not read yet are not found; the vocabulary lists the cameras most used first.
     */
    @Test
    fun cameraAndLensChips() = runTest {
        val db = databases.get(account)
        val x100 = CaptureCamera("Fujifilm X100V", null, 23.0, 35.0, 2.0, 160, 1.0 / 500)
        val r5 = CaptureCamera("Canon EOS R5", "RF50mm F1.2 L USM", 50.0, null, 1.2, 100, 1.0 / 250)
        db.mediaCaptureDao().store(
            listOf(
                MediaCaptureEntity(1, "e1", null, null, x100, facts = true),
                MediaCaptureEntity(2, "e2", null, null, r5, facts = true),
                MediaCaptureEntity(3, "e3", null, null, x100, facts = true),
                // Archived: neither found nor suggested.
                MediaCaptureEntity(4, "e4", null, null, r5, facts = true),
            ),
        )
        val fuji = SearchFilter.Camera("Fujifilm X100V")
        val canon = SearchFilter.Camera("Canon EOS R5")
        assertEquals(listOf(3L, 1L), ids(fuji))
        assertEquals(listOf(3L, 2L, 1L), ids(fuji, canon))
        assertEquals(listOf(1L), ids(fuji, SearchFilter.Place("Lisbon")))
        assertEquals(listOf(2L), ids(SearchFilter.Lens("RF50mm F1.2 L USM")))
        assertEquals(emptyList<Long>(), ids(SearchFilter.Camera("Nikon D700")))
        val vocabulary = repository.searchVocabulary(account).first()
        assertEquals(listOf("Fujifilm X100V", "Canon EOS R5"), vocabulary.cameras)
        assertEquals(listOf("RF50mm F1.2 L USM"), vocabulary.lenses)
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
