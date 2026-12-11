/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.family

import com.nextcloud.photos.core.domain.cleanup.Cleanup
import com.nextcloud.photos.core.domain.places.GeoCoordinate
import com.nextcloud.photos.core.model.ArchivePaths
import com.nextcloud.photos.core.model.MediaItem
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** A photo of the family folder, as far as suggestions need it: when and where it was taken. */
data class FamilyFolderMoment(
    /** Epoch seconds. */
    val captureTime: Long,
    val coordinate: GeoCoordinate? = null,
    val place: String? = null,
) {
    companion object {
        fun of(item: MediaItem) = FamilyFolderMoment(
            captureTime = item.captureTime,
            coordinate = item.latitude?.let { latitude ->
                item.longitude?.let { GeoCoordinate(latitude, it) }
            }?.takeIf { it.isValid },
            place = item.place?.takeIf { it.isNotEmpty() },
        )
    }
}

/** One of the user's own photos that could be suggested, with the named people Recognize found in it. */
data class FamilyCandidate(val item: MediaItem, val people: Set<String> = emptySet())

/** A group of the user's own photos that could go into the family folder (SPEC §8, as iOS `FamilySuggestion`). */
data class FamilySuggestion(
    val reason: Reason,
    /** Newest first. */
    val fileIds: List<Long>,
) {
    sealed interface Reason {
        /** Family members are in them (Recognize); the month they were taken in. */
        data class People(val names: List<String>, val month: YearMonth) : Reason

        /** Taken on a day the family folder has photos from, at the same place. */
        data class SharedDay(val day: LocalDate, val place: String?) : Reason
    }

    /** The parts of one month (or day) share it. */
    val id: String
        get() = when (reason) {
            is Reason.People -> "people-${reason.month}"
            is Reason.SharedDay -> "day-${reason.day}"
        }

    val date: LocalDate
        get() = when (reason) {
            is Reason.People -> reason.month.atDay(1)
            is Reason.SharedDay -> reason.day
        }
}

/**
 * Finds the user's own photos that belong in the family folder (as iOS `FamilySuggestions`): photos the chosen family
 * members are in, and photos taken on a day and at a place the family folder already has photos of (an event the
 * family shared). Nothing is ever moved without the user's confirmation; what the user moved, copied or dismissed is
 * never suggested again.
 */
object FamilySuggestions {
    /** How far apart (metres) two photos of the same day may be taken to count as the same event. */
    const val SAME_EVENT_DISTANCE = 2000.0

    /** At most this many photos in one suggestion; the rest come in the next one. */
    const val MAXIMUM_PER_SUGGESTION = 200

    /**
     * @param candidates the user's own photos and videos (not in the family folder), each with its named people
     * @param members the family members' names
     * @param folder what the family folder already has
     * @param decided photos moved, copied or dismissed before
     */
    fun suggestions(
        candidates: List<FamilyCandidate>,
        members: Set<String>,
        folder: List<FamilyFolderMoment>,
        decided: Set<Long>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<FamilySuggestion> {
        val days = folder.groupBy { day(it.captureTime, zone) }
        val byDay = LinkedHashMap<LocalDate, MutableList<MediaItem>>()
        val placeOfDay = HashMap<LocalDate, String>()
        val byMonth = LinkedHashMap<YearMonth, MutableList<MediaItem>>()
        val namesOfMonth = HashMap<YearMonth, MutableSet<String>>()
        for ((item, people) in candidates.filter { eligible(it.item, decided) }) {
            val day = day(item.captureTime, zone)
            val match = days[day]?.let { sharedPlace(item, it) }
            val present = people intersect members
            if (match != null) {
                byDay.getOrPut(day) { mutableListOf() }.add(item)
                match.name?.let { placeOfDay[day] = it }
            } else if (present.isNotEmpty()) {
                val month = YearMonth.from(day)
                byMonth.getOrPut(month) { mutableListOf() }.add(item)
                namesOfMonth.getOrPut(month) { mutableSetOf() }.addAll(present)
            }
        }
        val result = mutableListOf<FamilySuggestion>()
        for ((day, items) in byDay) {
            split(items).forEach {
                result +=
                    FamilySuggestion(FamilySuggestion.Reason.SharedDay(day, placeOfDay[day]), it)
            }
        }
        for ((month, items) in byMonth) {
            val names = namesOfMonth[month].orEmpty().sortedWith(String.CASE_INSENSITIVE_ORDER)
            split(items).forEach { result += FamilySuggestion(FamilySuggestion.Reason.People(names, month), it) }
        }
        return result.sortedWith(compareByDescending<FamilySuggestion> { it.date }.thenByDescending { it.fileIds.size })
    }

    /** Not decided, no Live Photo motion part, not archived, no screenshot or screen recording. */
    private fun eligible(item: MediaItem, decided: Set<Long>) = item.fileId !in decided && !item.isLivePhotoVideo &&
        !ArchivePaths.isArchived(item.path) && !Cleanup.isScreenshot(item) && !Cleanup.isScreenRecording(item)

    /** Where a photo matched the family folder's photos of its day. */
    data class SharedPlace(val name: String?)

    /**
     * Whether a photo was taken where the family folder's photos of that day were: within [SAME_EVENT_DISTANCE] of one
     * of them, or in the same named place. A photo without a location never matches by day alone (a commute and a
     * family lunch can share a date). Returns the place's name when it matches.
     */
    fun sharedPlace(item: MediaItem, moments: List<FamilyFolderMoment>): SharedPlace? {
        val own = FamilyFolderMoment.of(item)
        for (moment in moments) {
            val a = own.coordinate
            val b = moment.coordinate
            if (a != null && b != null &&
                a.distance(b) <= SAME_EVENT_DISTANCE
            ) {
                return SharedPlace(own.place ?: moment.place)
            }
            if (own.place != null && moment.place != null && own.place.equals(moment.place, ignoreCase = true)) {
                return SharedPlace(own.place)
            }
        }
        return null
    }

    /** Newest first, in parts of at most [MAXIMUM_PER_SUGGESTION]. */
    fun split(items: List<MediaItem>): List<List<Long>> = items
        .sortedWith(compareByDescending<MediaItem> { it.captureTime }.thenByDescending { it.fileId })
        .map { it.fileId }
        .chunked(MAXIMUM_PER_SUGGESTION)

    /** The local day a photo was taken. */
    fun day(captureTime: Long, zone: ZoneId): LocalDate = Instant.ofEpochSecond(captureTime).atZone(zone).toLocalDate()
}

/**
 * Where a file goes in the family folder: its own name, or "name 2.jpg" when that is taken (as iOS `FamilyFileNames`).
 */
object FamilyFileNames {
    /** How many names are tried before giving up. */
    const val MAXIMUM_ATTEMPTS = 20

    fun destination(folder: String, name: String, attempt: Int): String {
        val base = folder.trimEnd('/')
        if (attempt <= 1) return "$base/$name"
        val dot = name.lastIndexOf('.')
        return if (dot <=
            0
        ) {
            "$base/$name $attempt"
        } else {
            "$base/${name.substring(0, dot)} $attempt${name.substring(dot)}"
        }
    }

    /** The motion part keeps the photo's new name with its own extension: "IMG 2.HEIC" + "IMG.MOV" → "IMG 2.MOV". */
    fun motionName(photoTarget: String, videoName: String): String {
        val stem = photoTarget.substringAfterLast('/').substringBeforeLast('.')
        val ext = videoName.substringAfterLast('.', "")
        return if (ext.isEmpty()) stem else "$stem.$ext"
    }
}
