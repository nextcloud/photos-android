/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.films

import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.domain.films.GeoPoint
import com.nextcloud.photos.core.domain.films.YearInReview
import com.nextcloud.photos.core.domain.films.YearReviewItem
import com.nextcloud.photos.core.domain.timeline.CaptureTime
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.FaceBox
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.PersonCover
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The year in review (SPEC §8, as iOS §15.1 MF-3) of an account, computed on the device from its index: the photos
 * with their place data, their named people (Recognize, not hidden here) and the labels found on the device.
 */
@Singleton
class YearReviewRepository @Inject constructor(private val databases: LibraryDatabases) {
    /** Years with enough photos for a review, newest first. */
    suspend fun years(account: AccountId, zone: ZoneId = ZoneId.systemDefault()): List<Int> =
        items(account, zone).groupingBy { it.day.year }.eachCount()
            .filterValues { it >= YearInReview.MINIMUM_ITEMS }.keys.sortedDescending()

    /** The review of [year], or null when it has too few photos. */
    suspend fun review(account: AccountId, year: Int, zone: ZoneId = ZoneId.systemDefault()): YearInReview? {
        val items = items(account, zone).filter { it.day.year == year }
        if (items.size < YearInReview.MINIMUM_ITEMS) return null
        return withContext(Dispatchers.Default) { YearInReview.of(year, items) }
    }

    /** The current ETags of [fileIds], for the cards' previews. */
    suspend fun etags(account: AccountId, fileIds: List<Long>): Map<Long, String> =
        databases.get(account).yearReviewDao().etags(fileIds).associate { it.fileId to it.name }

    /**
     * The round faces of the people card (as iOS, which finds the face in the cover): each person's face in their
     * cover photo from Recognize's box, by name; a person whose box is not known gets the photo's middle.
     */
    suspend fun faces(account: AccountId, people: List<YearInReview.Count>): Map<String, PersonCover> {
        if (people.isEmpty()) return emptyMap()
        val faces = databases.get(account).yearReviewDao().faces(people.map { it.cover }.distinct())
        return people.mapNotNull { person ->
            val face = faces.firstOrNull { it.fileId == person.cover && it.name == person.name }
                ?: faces.firstOrNull { it.fileId == person.cover }?.copy(faceX = null)
                ?: return@mapNotNull null
            val box = face.faceX?.let { x ->
                face.faceY?.let { y ->
                    face.faceWidth?.let { width -> face.faceHeight?.let { height -> FaceBox(x, y, width, height) } }
                }
            }
            person.name to PersonCover(person.cover, face.etag, box, face.width, face.height)
        }.toMap()
    }

    private suspend fun items(account: AccountId, zone: ZoneId): List<YearReviewItem> {
        val dao = databases.get(account).yearReviewDao()
        val people = dao.people().groupBy({ it.fileId }, { it.name })
        val labels = dao.labels().associate { it.fileId to it.name.split(' ').filter(String::isNotEmpty).toSet() }
        return withContext(Dispatchers.Default) {
            dao.items().map { row ->
                val capture = CaptureTime.resolve(row.captureTime, row.localTime, row.captureOffset, zone)
                YearReviewItem(
                    fileId = row.fileId,
                    time = capture.instant * MILLIS,
                    day = CaptureTime.localDate(capture.instant, capture.offset, zone),
                    isVideo = row.kind == MediaKind.VIDEO.name,
                    isFavorite = row.favorite,
                    location = GeoPoint.of(row.latitude, row.longitude),
                    place = row.place,
                    country = row.placeCountry,
                    people = people[row.fileId].orEmpty(),
                    labels = labels[row.fileId].orEmpty(),
                )
            }
        }
    }

    private companion object {
        const val MILLIS = 1_000L
    }
}
