/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.library

import androidx.sqlite.db.SimpleSQLiteQuery
import com.nextcloud.photos.core.data.albums.toMediaItem
import com.nextcloud.photos.core.data.folders.toMediaItem
import com.nextcloud.photos.core.data.people.toMediaItem
import com.nextcloud.photos.core.data.tags.toMediaItem
import com.nextcloud.photos.core.database.library.ARCHIVE_ROOT
import com.nextcloud.photos.core.database.library.AlbumOnlyRow
import com.nextcloud.photos.core.database.library.TimelineRow
import com.nextcloud.photos.core.domain.albums.AlbumSorting
import com.nextcloud.photos.core.domain.insights.InsightsFilter
import com.nextcloud.photos.core.domain.insights.PhotoInsights
import com.nextcloud.photos.core.domain.search.AlbumOnlySearch
import com.nextcloud.photos.core.domain.search.SearchVocabulary
import com.nextcloud.photos.core.domain.stacks.Stacks
import com.nextcloud.photos.core.domain.timeline.Capture
import com.nextcloud.photos.core.domain.timeline.CaptureTime
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AlbumPhotosSortOrder
import com.nextcloud.photos.core.model.CullingTags
import com.nextcloud.photos.core.model.MapArea
import com.nextcloud.photos.core.model.MapSelection
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.People
import com.nextcloud.photos.core.model.SearchFilter
import com.nextcloud.photos.core.model.SmartAlbum
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.model.TimelineFilter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** Reads the library index of an account. The UI never waits for the network (SPEC §4.2). */
@Singleton
@Suppress("TooManyFunctions") // one reader per view of the library
class LibraryRepository @Inject constructor(private val databases: LibraryDatabases) {

    /**
     * The timeline, newest first: by the date where each photo was taken, then by instant ([CaptureTime], TL-2); with
     * [stack], copies of one shot and camera bursts are stacked (TL-6). [zone] is this device's time zone, for photos
     * without an offset; group the entries in the same zone.
     */
    fun timeline(
        account: AccountId,
        filter: TimelineFilter,
        stack: Boolean = false,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Flow<List<TimelineEntry>> {
        val kind = when (filter) {
            TimelineFilter.PHOTOS -> MediaKind.IMAGE.name
            TimelineFilter.VIDEOS -> MediaKind.VIDEO.name
            TimelineFilter.ALL, TimelineFilter.FAVORITES -> null
        }
        return databases.get(account).mediaDao()
            .observeTimeline(kind, favoritesOnly = filter == TimelineFilter.FAVORITES)
            .distinctUntilChanged()
            .map { rows ->
                val entries = CaptureTime.inTimelineOrder(rows.map { it.toEntry(zone) }, zone)
                if (stack) Stacks.build(entries) else entries
            }
    }

    /**
     * The archived photos and videos (SPEC §7.13), newest first like the timeline; not stacked, so each can be
     * unarchived on its own.
     */
    fun archive(account: AccountId, zone: ZoneId = ZoneId.systemDefault()): Flow<List<TimelineEntry>> =
        databases.get(account).mediaDao()
            .observeTimeline(kind = null, favoritesOnly = false, archived = true)
            .distinctUntilChanged()
            .map { rows -> CaptureTime.inTimelineOrder(rows.map { it.toEntry(zone) }, zone) }

    /**
     * An album's photos (AL-2) in [order] (oldest or newest first), with the timeline's sections. Albums are not
     * stacked (as on iOS): an album shows every copy it has.
     */
    fun albumTimeline(
        account: AccountId,
        albumId: Long,
        order: AlbumPhotosSortOrder = AlbumPhotosSortOrder.NEWEST,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Flow<List<TimelineEntry>> = databases.get(account).albumItemDao().observeTimeline(albumId)
        .distinctUntilChanged()
        .map { rows -> AlbumSorting.photos(CaptureTime.inTimelineOrder(rows.map { it.toEntry(zone) }, zone), order) }

    /**
     * The photos and videos directly in a folder of the Folders or "Shared with you" view (FS-1, FS-2), newest first.
     */
    fun folderTimeline(
        account: AccountId,
        folder: String,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Flow<List<TimelineEntry>> = databases.get(account).folderDao().observeTimeline(folder)
        .distinctUntilChanged()
        .map { rows -> CaptureTime.inTimelineOrder(rows.map { it.toEntry(zone) }, zone) }

    /** The photos of a place (MP-2), in the timeline's order; from the index, so also offline. */
    fun placeTimeline(
        account: AccountId,
        place: String,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Flow<List<TimelineEntry>> = databases.get(account).placeDao().observePlaceTimeline(place)
        .distinctUntilChanged()
        .map { rows -> CaptureTime.inTimelineOrder(rows.map { it.toEntry(zone) }, zone) }

    /** The photos of a country (TG-3), of a year when it has one, in the timeline's order. */
    fun countryTimeline(
        account: AccountId,
        country: MapSelection.OfCountry,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Flow<List<TimelineEntry>> = databases.get(account).placeDao()
        .observeCountryTimeline(country.code, country.from ?: Long.MIN_VALUE, country.to ?: Long.MAX_VALUE)
        .distinctUntilChanged()
        .map { rows -> CaptureTime.inTimelineOrder(rows.map { it.toEntry(zone) }, zone) }

    /** The geotagged photos of an area of the map within its time range (MP-1), in the timeline's order. */
    fun areaTimeline(
        account: AccountId,
        area: MapArea,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Flow<List<TimelineEntry>> = databases.get(account).placeDao()
        .observeAreaTimeline(
            west = area.west,
            south = area.south,
            east = area.east,
            north = area.north,
            from = area.from ?: Long.MIN_VALUE,
            to = area.to ?: Long.MAX_VALUE,
        )
        .distinctUntilChanged()
        .map { rows -> CaptureTime.inTimelineOrder(rows.map { it.toEntry(zone) }, zone) }

    /**
     * The photos and videos of the tag [tagId] (TG-3), newest first: the ones read with the tag's photos (any folder)
     * and the timeline's photos that have it.
     */
    fun tagTimeline(
        account: AccountId,
        tagId: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Flow<List<TimelineEntry>> = databases.get(account).tagDao().observeTimeline(tagId)
        .distinctUntilChanged()
        .map { rows -> CaptureTime.inTimelineOrder(rows.map { it.toEntry(zone) }, zone) }

    /** The photos of the person [personId] (PE-3) as last read, newest first; one tile per photo. */
    fun personTimeline(
        account: AccountId,
        personId: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Flow<List<TimelineEntry>> = databases.get(account).personDao().observeTimeline(personId)
        .distinctUntilChanged()
        .map { rows -> CaptureTime.inTimelineOrder(rows.map { it.toEntry(zone) }, zone) }

    /**
     * The photos that can be added to the album (AL-4, the picker inside an album): the timeline's own files that are
     * not in it yet, in timeline order. Not stacked, so every copy can be picked.
     */
    fun albumCandidates(
        account: AccountId,
        albumId: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Flow<List<TimelineEntry>> = databases.get(account).mediaDao().observeAlbumCandidates(albumId)
        .distinctUntilChanged()
        .map { rows -> CaptureTime.inTimelineOrder(rows.map { it.toEntry(zone) }, zone) }

    /** How many photos of the timeline are shared with the user; only own files can be in albums (AL-4). */
    fun sharedCount(account: AccountId): Flow<Int> =
        databases.get(account).mediaDao().observeSharedCount().distinctUntilChanged()

    /**
     * A `photo/<fileId>` link may open it (SPEC §4.6, as iOS `DeepLink.mayOpen`): file ids are easy to guess and a link
     * can come from any app, so it opens only what the library shows anyway, never an archived photo (§7.13, which
     * needs the Archive's own unlock) or the hidden video half of a Live Photo.
     */
    suspend fun mayOpen(account: AccountId, fileId: Long): Boolean = databases.get(account).mediaDao().get(fileId)
        ?.let { !it.isLivePhotoVideo && it.sourceRoot != ARCHIVE_ROOT } == true

    /** A file of the index, or one only known from an album, a folder, a tag or a person (outside the timeline). */
    fun item(account: AccountId, fileId: Long): Flow<MediaItem?> {
        val db = databases.get(account)
        return combine(
            db.mediaDao().observe(fileId),
            db.albumItemDao().observeAnyItem(fileId),
            db.folderDao().observeAnyItem(fileId),
            db.tagDao().observeAnyItem(fileId),
            db.personDao().observeAnyItem(fileId),
        ) { media, album, folder, tag, person ->
            media?.toMediaItem() ?: folder?.toMediaItem() ?: tag?.toMediaItem() ?: person?.toMediaItem()
                ?: album?.toMediaItem()
        }
    }

    /** Files of the index, and files only known from folders (FS-1, FS-2), tags (TG-3), people (PE-3) or albums. */
    suspend fun items(account: AccountId, fileIds: List<Long>): List<MediaItem> {
        val db = databases.get(account)
        val media = db.mediaDao().getAll(fileIds).map { it.toMediaItem() }
        val known = media.map { it.fileId }.toSet()
        val missing = fileIds.filterNot { it in known }
        val inFolders = if (missing.isEmpty()) {
            emptyList()
        } else {
            db.folderDao().anyItems(missing).map {
                it.toMediaItem()
            }
        }
        val notInFolders = missing - inFolders.map { it.fileId }.toSet()
        val inTags = if (notInFolders.isEmpty()) {
            emptyList()
        } else {
            db.tagDao().anyItems(notInFolders).map {
                it.toMediaItem()
            }
        }
        val notInTags = notInFolders - inTags.map { it.fileId }.toSet()
        val ofPeople = if (notInTags.isEmpty()) {
            emptyList()
        } else {
            db.personDao().anyItems(notInTags).map {
                it.toMediaItem()
            }
        }
        val stillMissing = notInTags - ofPeople.map { it.fileId }.toSet()
        val others = inFolders + inTags + ofPeople + if (stillMissing.isEmpty()) {
            emptyList()
        } else {
            db.albumItemDao().anyItems(stillMissing).map {
                it.toMediaItem()
            }
        }
        val byId = (media + others).associateBy { it.fileId }
        return fileIds.distinct().mapNotNull { byId[it] }
    }

    /** Which of [fileIds] show a person of the Recognize app (PE-1). */
    suspend fun withPeople(account: AccountId, fileIds: List<Long>): Set<Long> {
        val dao = databases.get(account).personDao()
        // In chunks: SQLite takes a limited number of arguments.
        return fileIds.chunked(QUERY_CHUNK).flatMapTo(HashSet()) { chunk -> dao.itemsOfFiles(chunk).map { it.fileId } }
    }

    /**
     * Local search over name, folder, place, country, caption and tags (SPEC §7.7 basic part, SR-3): every word must
     * match the start of a word of one of them, for example "lisb 2024" finds "Lisbon/2024/IMG_1.jpg" and "beach dog"
     * a photo in "Beach/" with the tag "Dog". Newest first.
     */
    suspend fun search(account: AccountId, query: String, limit: Int = SEARCH_LIMIT): List<TimelineEntry> {
        val args = mutableListOf<Any>()
        val condition = SearchSql.textCondition(query, args) ?: return emptyList()
        args += limit
        val sql = "SELECT media.* FROM media WHERE media.is_live_photo_video = 0 " +
            "AND media.source_root != '$ARCHIVE_ROOT' AND $condition ORDER BY media.capture_time DESC LIMIT ?"
        return databases.get(account).mediaDao().search(SimpleSQLiteQuery(sql, args.toTypedArray()))
            .map { it.toMediaItem().toEntry() }
    }

    /**
     * The timeline's files that the chips find (SR-2: AND between kinds, OR within a kind), in the timeline's order;
     * follows changes of the index. No chips, or only blank words: nothing.
     */
    fun searchTimeline(
        account: AccountId,
        filters: List<SearchFilter>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Flow<List<TimelineEntry>> {
        val query = filters.takeIf { it.isNotEmpty() }?.let { SearchSql.timeline(it, zone) }
            ?: return flowOf(emptyList())
        val db = databases.get(account)
        val indexed = db.searchDao().observeTimeline(query).distinctUntilChanged()
        // Others' photos in shared albums (and own ones outside the timeline folders), as iOS (SR-3).
        val albumOnly = if (AlbumOnlySearch.applies(filters)) {
            db.albumItemDao().observeAlbumOnly().distinctUntilChanged().map { rows ->
                rows.filter { AlbumOnlySearch.matches(it.toPhoto(), filters, zone) }.map { it.timeline }
            }
        } else {
            flowOf(emptyList())
        }
        return combine(indexed, albumOnly) { rows, members ->
            CaptureTime.inTimelineOrder((rows + members).map { it.toEntry(zone) }, zone)
        }
    }

    private fun AlbumOnlyRow.toPhoto() = AlbumOnlySearch.Photo(
        name = name,
        place = place,
        albumTitles = titles.split(AlbumOnlyRow.SEPARATOR),
        albumIds = albumIds.split(',').mapNotNull(String::toLongOrNull).toSet(),
        captureTime = timeline.captureTime,
        video = timeline.kind == MediaKind.VIDEO.name,
        favorite = timeline.favorite,
    )

    /** A smart album's photos (SR-5) in its order and up to its limit; follows changes of the index. */
    fun smartAlbumTimeline(
        account: AccountId,
        album: SmartAlbum,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Flow<List<TimelineEntry>> = databases.get(account).searchDao()
        .observeTimeline(SmartRuleSql.timeline(album, nowMillis))
        .distinctUntilChanged()
        .map { rows ->
            val entries = rows.map { it.toEntry(zone) }
            if (album.newestFirst) CaptureTime.inTimelineOrder(entries, zone) else entries
        }

    /** The photos of a bar of Insights (SPEC §7.8), newest first; an hour is checked on the camera's clock. */
    fun insightsTimeline(
        account: AccountId,
        filter: InsightsFilter,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Flow<List<TimelineEntry>> = databases.get(account).searchDao()
        .observeTimeline(InsightsSql.timeline(filter))
        .distinctUntilChanged()
        .map { rows ->
            val kept = if (filter is InsightsFilter.Hour) {
                rows.filter { row ->
                    PhotoInsights.hour(row.localTime, row.captureTime, row.captureOffset) { time ->
                        zone.rules.getOffset(Instant.ofEpochSecond(time)).totalSeconds
                    } == filter.hour
                }
            } else {
                rows
            }
            CaptureTime.inTimelineOrder(kept.map { it.toEntry(zone) }, zone)
        }

    /**
     * The places, named people, tags, albums, cameras and lenses the search suggests (SR-1, iOS SPEC §22.3). The
     * rating and flag tags (SPEC §7.8) are left out, as on iOS: ratings have their own chip.
     */
    fun searchVocabulary(account: AccountId): Flow<SearchVocabulary> {
        val dao = databases.get(account).searchDao()
        val names = combine(dao.observePlaces(), dao.observePeople(), dao.observeTags(), dao.observeAlbums()) {
                places,
                people,
                tags,
                albums,
            ->
            SearchVocabulary(
                places = places.distinct(),
                people = people.filterNot { People.isUnnamed(it.name) }.map { SearchFilter.Person(it.id, it.name) },
                tags = tags.filter { CullingTags.meaning(it.name) == null }.map { SearchFilter.Tag(it.id, it.name) },
                albums = albums.map { SearchFilter.Album(it.id, it.name) },
            )
        }
        return combine(names, dao.observeCameras(), dao.observeLenses()) { vocabulary, cameras, lenses ->
            vocabulary.copy(cameras = cameras, lenses = lenses)
        }
    }

    /** The years of the library with their numbers of photos and videos, newest first (the command palette). */
    fun years(account: AccountId, zone: ZoneId = ZoneId.systemDefault()): Flow<List<Pair<Int, Int>>> {
        val newYear = LocalDate.now(zone).withDayOfYear(1).atStartOfDay(zone)
        val offset = newYear.offset.totalSeconds.toLong()
        return databases.get(account).searchDao().observeYears(offset).map { rows -> rows.map { it.year to it.count } }
    }

    fun count(account: AccountId): Flow<Int> = databases.get(account).mediaDao().observeCount()

    private fun MediaItem.toEntry() = TimelineEntry(
        fileId = fileId,
        captureTime = captureTime,
        kind = kind,
        mimeType = mimeType,
        etag = etag,
        width = width,
        height = height,
        favorite = favorite,
        isLivePhoto = isLivePhoto,
        blurHash = blurHash,
        path = path,
        hasPreview = hasPreview,
    )

    private companion object {
        const val SEARCH_LIMIT = 500
        const val QUERY_CHUNK = 900
    }

    private fun TimelineRow.toEntry(zone: ZoneId) =
        toEntry(CaptureTime.resolve(captureTime, localTime, captureOffset, zone))

    private fun TimelineRow.toEntry(capture: Capture) = TimelineEntry(
        fileId = fileId,
        captureTime = capture.instant,
        captureOffset = capture.offset,
        kind = MediaKind.valueOf(kind),
        mimeType = mimeType,
        etag = etag,
        width = width,
        height = height,
        favorite = favorite,
        isLivePhoto = livePhotoPeer != null,
        blurHash = blurHash,
        path = path,
        hasPreview = hasPreview,
        durationMs = durationMs,
        isMotionPhoto = motionLength != null,
        availableOffline = availableOffline,
        offlinePinned = offlinePinned,
    )
}
