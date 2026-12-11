/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.family

import com.nextcloud.photos.core.domain.places.GeoCoordinate
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneOffset

/** The family library's suggestions (SPEC §8, as photos-apple `FamilySuggestionTests`). */
class FamilySuggestionsTest {
    private val utc = ZoneOffset.UTC
    private val members = setOf("Anna", "Ben")

    private fun time(year: Int, month: Int, day: Int, hour: Int = 0) =
        LocalDateTime.of(year, month, day, hour, 0).toEpochSecond(utc)

    @Suppress("LongParameterList")
    private fun item(
        id: Long,
        time: Long,
        lat: Double? = null,
        lon: Double? = null,
        place: String? = null,
        name: String = "IMG.jpg",
        path: String = "/Photos/$id.jpg",
    ) = MediaItem(
        fileId = id,
        path = path,
        name = name,
        mimeType = "image/jpeg",
        kind = MediaKind.IMAGE,
        size = 1,
        etag = "e$id",
        modifiedTime = time,
        uploadTime = null,
        captureTime = time,
        width = null,
        height = null,
        latitude = lat,
        longitude = lon,
        place = place,
        placeCountry = null,
        favorite = false,
        permissions = "RGDNVW",
        mountType = "",
        ownerId = null,
        hasPreview = true,
        blurHash = null,
        livePhotoPeer = null,
        isLivePhotoVideo = false,
        caption = null,
    )

    private fun suggest(
        candidates: List<FamilyCandidate>,
        members: Set<String> = this.members,
        folder: List<FamilyFolderMoment> = emptyList(),
        decided: Set<Long> = emptySet(),
    ) = FamilySuggestions.suggestions(candidates, members, folder, decided, utc)

    @Test
    fun photosWithFamilyMembersAreGroupedByMonth() {
        val result = suggest(
            listOf(
                FamilyCandidate(item(1, time(2026, 10, 3)), setOf("Anna")),
                FamilyCandidate(item(2, time(2026, 10, 20)), setOf("Ben", "Carl")),
                FamilyCandidate(item(3, time(2026, 9, 1)), setOf("Anna")),
                FamilyCandidate(item(4, time(2026, 10, 5)), setOf("Carl")),
                FamilyCandidate(item(5, time(2026, 10, 6))),
            ),
        )
        assertEquals(2, result.size)
        assertEquals("newest first", listOf(2L, 1L), result[0].fileIds)
        assertEquals(FamilySuggestion.Reason.People(listOf("Anna", "Ben"), YearMonth.of(2026, 10)), result[0].reason)
        assertEquals(listOf(3L), result[1].fileIds)
    }

    @Test
    fun photosFromADayAndPlaceTheFamilyFolderHasAreSuggested() {
        val party = time(2026, 7, 4, 15)
        val folder = listOf(FamilyFolderMoment(party, GeoCoordinate(52.52, 13.405)))
        val result = suggest(
            listOf(
                FamilyCandidate(item(1, time(2026, 7, 4, 18), lat = 52.521, lon = 13.406)), // 150 m away, same day
                FamilyCandidate(item(2, time(2026, 7, 4, 9), lat = 48.14, lon = 11.58)), // same day, Munich
                FamilyCandidate(item(3, time(2026, 7, 4, 10))), // same day, no location
                FamilyCandidate(item(4, time(2026, 7, 5), lat = 52.52, lon = 13.405)), // next day
            ),
            folder = folder,
        )
        assertEquals(1, result.size)
        assertEquals(listOf(1L), result.single().fileIds)
        assertEquals(FamilySuggestion.Reason.SharedDay(LocalDate.of(2026, 7, 4), null), result.single().reason)
    }

    @Test
    fun samePlaceNameCountsWithoutCoordinates() {
        val folder = listOf(FamilyFolderMoment(time(2026, 8, 1), place = "Lisbon"))
        val result = suggest(
            listOf(FamilyCandidate(item(7, time(2026, 8, 1, 20), place = "lisbon"))),
            members = emptySet(),
            folder = folder,
        )
        assertEquals(listOf(7L), result.first().fileIds)
        assertEquals(FamilySuggestion.Reason.SharedDay(LocalDate.of(2026, 8, 1), "lisbon"), result.first().reason)
    }

    @Test
    fun decidedScreenshotsAndArchivedNeverComeBack() {
        val result = suggest(
            listOf(
                FamilyCandidate(item(1, time(2026, 10, 3)), setOf("Anna")),
                FamilyCandidate(item(2, time(2026, 10, 3), name = "Screenshot_20261003-100000.png"), setOf("Anna")),
                FamilyCandidate(item(3, time(2026, 10, 3), path = "/.archive/Photos/3.jpg"), setOf("Anna")),
                FamilyCandidate(item(4, time(2026, 10, 3)).copy(isLivePhotoVideo = true), setOf("Anna")),
            ),
            decided = setOf(1),
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun largeGroupsAreSplit() {
        val start = time(2026, 10, 1)
        val result = suggest((1L..450L).map { FamilyCandidate(item(it, start + it * 60), setOf("Anna")) })
        assertEquals(listOf(200, 200, 50), result.map { it.fileIds.size })
        assertEquals("the parts of one month share the month's id", 1, result.map { it.id }.toSet().size)
        assertEquals(450L, result[0].fileIds.first())
    }

    @Test
    fun takenNamesGetANumber() {
        assertEquals("/Family/IMG.jpg", FamilyFileNames.destination("/Family/", "IMG.jpg", 1))
        assertEquals("/Family/IMG 2.jpg", FamilyFileNames.destination("/Family", "IMG.jpg", 2))
        assertEquals("/Family/README 3", FamilyFileNames.destination("/Family", "README", 3))
        assertEquals("IMG 2.MOV", FamilyFileNames.motionName("/Family/IMG 2.HEIC", "IMG.MOV"))
    }
}
