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
import com.nextcloud.photos.core.database.library.CaptureCamera
import com.nextcloud.photos.core.database.library.MediaCaptureEntity
import com.nextcloud.photos.core.database.library.TagEntity
import com.nextcloud.photos.core.database.library.TagMemberEntity
import com.nextcloud.photos.core.domain.search.SearchDates
import com.nextcloud.photos.core.domain.search.SmartRules
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.CullingFlag
import com.nextcloud.photos.core.model.SearchFilter
import com.nextcloud.photos.core.model.SmartAlbum
import com.nextcloud.photos.core.model.SmartAlbumList
import com.nextcloud.photos.core.model.SmartCondition
import com.nextcloud.photos.core.model.SmartRule
import com.nextcloud.photos.core.testing.remotePhoto
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneOffset

/** A smart album's photos from its rule (SR-5, as iOS `SmartRuleEvaluator`). */
@RunWith(AndroidJUnit4::class)
class SmartAlbumTimelineTest {
    private val account = AccountId("smart-album-test")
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
                remotePhoto(
                    2,
                    time = at(2023, 7),
                    path = "/Photos/Camera/VID_2.mp4",
                    mimeType = "video/mp4",
                    favorite = true,
                )
                    .toEntityForTest().copy(place = "Porto", placeCountry = "Portugal"),
                remotePhoto(3, time = at(2024, 6), path = "/Photos/Camera/IMG_3.dng", favorite = true).toEntityForTest()
                    .copy(place = "Berlin", placeCountry = "Germany"),
            ),
        )
        db.tagDao().upsert(listOf(TagEntity(7, "Beach", true, true, true, null, 1, null)))
        db.tagDao().addMembers(listOf(TagMemberEntity(7, 1), TagMemberEntity(7, 3)))
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account) }

    private suspend fun ids(rule: SmartRule, sort: String = "newestFirst", limit: Int? = null): List<Long> {
        var album = SmartAlbum.create("Test", rule, 1.0)
        album =
            album.with(
                2.0,
                mapOf(
                    "sort" to kotlinx.serialization.json.JsonPrimitive(sort),
                    "limit" to limit?.let { kotlinx.serialization.json.JsonPrimitive(it) },
                ),
            )
        return repository.smartAlbumTimeline(
            account,
            album,
            nowMillis = at(2024, 7) * MILLIS,
            zone = zone,
        ).first().map {
            it.fileId
        }
    }

    private fun c(condition: SmartCondition) = SmartRule.Condition(condition)

    @Test
    fun conditions() = runTest {
        assertEquals(listOf(2L, 1L), ids(c(SmartCondition.Place("portugal"))))
        assertEquals(listOf(3L, 1L), ids(c(SmartCondition.Tag("beach"))))
        assertEquals(listOf(3L, 2L), ids(c(SmartCondition.Favorite)))
        assertEquals(listOf(2L), ids(c(SmartCondition.MediaType("video"))))
        assertEquals(listOf(3L), ids(c(SmartCondition.MediaType("raw"))))
        assertEquals(listOf(3L, 2L), ids(c(SmartCondition.Folder("/photos/camera/"))))
        assertEquals(emptyList<Long>(), ids(c(SmartCondition.Folder("/Photos/Cam"))))
        assertEquals(listOf(1L), ids(c(SmartCondition.Text("lisb"))))
        assertEquals(listOf(3L), ids(c(SmartCondition.WithinLastDays(60))))
        assertEquals(listOf(2L, 1L), ids(c(SmartCondition.OlderThanDays(60))))
        assertEquals(emptyList<Long>(), ids(c(SmartCondition.Unsupported(kotlinx.serialization.json.JsonNull))))
    }

    /** Ratings and flags (SPEC §7.8): the rating tags; Pick wins over Rejected, as on iOS. */
    @Test
    fun ratingAndFlagConditions() = runTest {
        val db = databases.get(account)
        db.tagDao().upsert(
            listOf(
                TagEntity(30, "★★★★", true, true, true, null, 1, null),
                TagEntity(31, "Pick", true, true, true, null, 1, null),
                TagEntity(32, "Rejected", true, true, true, null, 1, null),
            ),
        )
        db.tagDao().addMembers(
            listOf(TagMemberEntity(30, 1), TagMemberEntity(31, 1), TagMemberEntity(32, 1), TagMemberEntity(32, 2)),
        )
        assertEquals(listOf(1L), ids(c(SmartCondition.Rating(4))))
        assertEquals(emptyList<Long>(), ids(c(SmartCondition.Rating(5))))
        assertEquals(listOf(1L), ids(c(SmartCondition.Flag(CullingFlag.PICK))))
        assertEquals(listOf(2L), ids(c(SmartCondition.Flag(CullingFlag.REJECT))))
        assertEquals(listOf(3L), ids(c(SmartCondition.Flag(CullingFlag.NONE))))
    }

    /** Camera conditions as iOS `SmartRuleEvaluator`: contains, inclusive bounds; no camera data, no match. */
    @Test
    fun cameraConditions() = runTest {
        val db = databases.get(account)
        db.mediaCaptureDao().store(
            listOf(
                MediaCaptureEntity(
                    1,
                    "e1",
                    null,
                    null,
                    CaptureCamera("Fujifilm X100V", null, 23.0, 35.0, 2.0, 160, 1.0 / 500),
                    facts = true,
                ),
                MediaCaptureEntity(
                    3,
                    "e3",
                    null,
                    null,
                    CaptureCamera("Canon EOS R5", "RF50mm F1.2 L USM", 50.0, null, 1.2, 800, 1.0 / 250),
                    facts = true,
                ),
            ),
        )
        assertEquals(listOf(1L), ids(c(SmartCondition.Camera("x100"))))
        assertEquals(listOf(3L), ids(c(SmartCondition.Camera("canon"))))
        assertEquals(listOf(3L), ids(c(SmartCondition.Lens("rf50"))))
        assertEquals(listOf(1L), ids(c(SmartCondition.FocalLength(null, 23.0))))
        assertEquals(listOf(3L, 1L), ids(c(SmartCondition.FocalLength(20.0, 50.0))))
        assertEquals(listOf(3L), ids(c(SmartCondition.Aperture(null, 1.4))))
        assertEquals(listOf(3L), ids(c(SmartCondition.Iso(400.0, null))))
        // The video without camera data: not by a camera, but by "not" a camera.
        assertEquals(listOf(3L, 2L), ids(SmartRule.Not(c(SmartCondition.Camera("fujifilm")))))
    }

    @Test
    fun groupsSortAndLimit() = runTest {
        val portugalNoVideos = SmartRule.All(
            listOf(c(SmartCondition.Place("Portugal")), SmartRule.Not(c(SmartCondition.MediaType("video")))),
        )
        assertEquals(listOf(1L), ids(portugalNoVideos))
        assertEquals(listOf(3L, 2L, 1L), ids(SmartRule.All(emptyList())))
        assertEquals(emptyList<Long>(), ids(SmartRule.AnyOf(emptyList())))
        assertEquals(listOf(1L, 2L), ids(SmartRule.All(emptyList()), sort = "oldestFirst", limit = 2))
    }

    @Test
    fun aSavedSearchFindsWhatTheSearchFound() = runTest {
        val chips = listOf(SearchFilter.Place("Portugal"), SearchDates.year(2023), SearchFilter.Tag(7, "Beach"))
        val searched = repository.searchTimeline(account, chips, zone).first().map { it.fileId }
        assertEquals(listOf(1L), searched)
        assertEquals(searched, ids(SmartRules.fromSearch(chips, zone)))
        // And it survives the shared file.
        val list = SmartAlbumList.decode(
            SmartAlbumList(listOf(SmartAlbum.create("x", SmartRules.fromSearch(chips, zone), 1.0))).encode(),
        )!!
        assertEquals(SmartRules.fromSearch(chips, zone), list.live.single().rule)
    }

    private companion object {
        const val MILLIS = 1000L
    }
}
