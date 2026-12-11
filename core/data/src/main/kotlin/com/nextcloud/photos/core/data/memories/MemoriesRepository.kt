/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.memories

import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.people.ContactBirthdays
import com.nextcloud.photos.core.database.library.MemoryRow
import com.nextcloud.photos.core.domain.memories.Birthdays
import com.nextcloud.photos.core.domain.memories.Memories
import com.nextcloud.photos.core.domain.memories.MemoriesSnapshot
import com.nextcloud.photos.core.domain.memories.MemoryCandidate
import com.nextcloud.photos.core.domain.timeline.CaptureTime
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.MemoryKind
import com.nextcloud.photos.core.model.PersonBirthday
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.model.TimelineFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton

/** What "Save as album" did with a memory (ME-4). */
data class MemoryAlbumResult(val albumId: Long, val name: String, val added: Int, val notOwn: Int)

/**
 * The memories of an account (SPEC §7.12 ME-1…ME-4): computed on the device from the library index with the rules of
 * [Memories] (as iOS; no server has a memories API), again when the index changes and when the day changes.
 */
@Singleton
class MemoriesRepository @Inject constructor(
    private val databases: LibraryDatabases,
    private val library: LibraryRepository,
    private val albums: AlbumRepository,
    private val clock: Clock,
    /** The people's birthdays from Contacts (§7.9); null in tests that do not need them. */
    private val birthdays: ContactBirthdays? = null,
) {
    /**
     * On this day, the year in review, the trips and the people's birthdays of the library. [zone] is this device's
     * time zone.
     */
    fun memories(account: AccountId, zone: ZoneId = ZoneId.systemDefault()): Flow<MemoriesSnapshot> = combine(
        databases.get(account).mediaDao().observeMemoryRows().distinctUntilChanged(),
        days(zone),
        birthdaySources(account),
    ) { rows, today, people -> snapshot(rows, today, zone, people) }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()

    /** Who has a birthday, and the photos of each named person. */
    private fun birthdaySources(account: AccountId): Flow<BirthdaySources> {
        val source = birthdays ?: return flowOf(BirthdaySources())
        return combine(
            source.personBirthdays(account),
            databases.get(account).contactBirthdayDao().observePersonPhotos().distinctUntilChanged(),
        ) { people, photos ->
            BirthdaySources(people, photos.groupBy({ it.name }, { it.fileId }))
        }
    }

    private data class BirthdaySources(
        val people: List<PersonBirthday> = emptyList(),
        val photos: Map<String, List<Long>> = emptyMap(),
    )

    /** One memory by its id; null once it is gone (another day, photos deleted). */
    fun memory(account: AccountId, id: String, zone: ZoneId = ZoneId.systemDefault()): Flow<Memory?> =
        memories(account, zone).map { it.find(id) }.distinctUntilChanged()

    /** A memory's photos as the grid and the viewer show them: oldest first, not stacked. */
    fun timeline(account: AccountId, id: String, zone: ZoneId = ZoneId.systemDefault()): Flow<List<TimelineEntry>> =
        combine(memory(account, id, zone), library.timeline(account, TimelineFilter.ALL, stack = false, zone = zone)) {
                memory,
                entries,
            ->
            val ids = memory?.items?.toHashSet().orEmpty()
            entries.filter { it.fileId in ids }.asReversed()
        }.flowOn(Dispatchers.Default)

    /** The names of the user's own albums, which a saved memory must not take. */
    suspend fun albumNames(account: AccountId): Set<String> =
        albums.albums(account).first().filterNot { it.sharedWithMe }.mapTo(HashSet()) { it.name }

    /**
     * "Save as album" (ME-4, as iOS `saveAsAlbum`): an own album named [name] (made free with " (2)"… by
     * [Memories.albumName]) with the user's own photos of [memory]; a trip's places become its location. The album
     * shows at once and is created on the server by the outbox.
     */
    suspend fun saveAsAlbum(account: AccountId, memory: Memory, name: String, fallback: String): MemoryAlbumResult {
        val albumName = Memories.albumName(name, albumNames(account), fallback)
        val location = (memory.kind as? MemoryKind.Trip)?.places?.joinToString(" & ").orEmpty()
        val id = albums.create(account, albumName, location = location)
        val result = albums.add(account, id, memory.items)
        return MemoryAlbumResult(id, albumName, result.added, result.notOwn)
    }

    private fun snapshot(
        rows: List<MemoryRow>,
        today: LocalDate,
        zone: ZoneId,
        people: BirthdaySources,
    ): MemoriesSnapshot {
        val candidates = rows.map { row ->
            val capture = CaptureTime.resolve(row.captureTime, row.localTime, row.captureOffset, zone)
            MemoryCandidate(row.fileId, capture.instant, capture.offset, row.favorite, row.place)
        }
        val byId = rows.associateBy { it.fileId }
        val withCover = { memory: Memory ->
            val cover = byId[memory.cover]
            memory.copy(coverEtag = cover?.etag.orEmpty(), coverBlurHash = cover?.blurHash)
        }
        val snapshot = Memories.compute(candidates, today, zone)
        val byFile = candidates.associateBy { it.fileId }
        val birthdayMemories = Birthdays.memories(
            people.people,
            { person -> people.photos[person].orEmpty().mapNotNull { byFile[it] } },
            today,
            zone,
        )
        val recapYear = (snapshot.recap?.kind as? MemoryKind.YearRecap)?.year
        val pastYears = candidates.groupingBy { it.day(zone).year }.eachCount()
            .filter { (year, count) -> year != recapYear && count >= Memories.RECAP_MINIMUM }.keys.sortedDescending()
        return MemoriesSnapshot(
            onThisDay = snapshot.onThisDay.map(withCover),
            recap = snapshot.recap?.let(withCover),
            trips = snapshot.trips.map(withCover),
            pastRecaps = pastYears.mapNotNull { Memories.yearRecap(candidates, zone, it)?.let(withCover) },
            birthdays = birthdayMemories.map { it.copy(memory = withCover(it.memory)) },
        )
    }

    /** Today in [zone], again at each midnight. */
    private fun days(zone: ZoneId): Flow<LocalDate> = flow {
        while (true) {
            val now = ZonedDateTime.now(clock.withZone(zone))
            emit(now.toLocalDate())
            val midnight = now.toLocalDate().plusDays(1).atStartOfDay(zone)
            delay(Duration.between(now, midnight).toMillis().coerceAtLeast(1))
        }
    }.distinctUntilChanged()
}
