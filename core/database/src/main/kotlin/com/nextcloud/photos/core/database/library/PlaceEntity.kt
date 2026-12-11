/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.database.library

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * A place of the server's places list (SPEC §7.8, `/remote.php/dav/photos/<user>/places/`) as last read, so that the
 * places show offline. The server's list replaces it as a whole.
 */
@Entity(tableName = "place")
data class PlaceEntity(
    @PrimaryKey val name: String,
    /** `nc:nbItems`. */
    @ColumnInfo(name = "item_count") val itemCount: Int,
    /** `nc:last-photo`. */
    val cover: Long?,
    /** `nc:place-country` (Photos with the extended API), null when the server does not have it. */
    @ColumnInfo(name = "country_code") val countryCode: String?,
)

/** A place's card: the place and what the index knows about its cover photo. */
data class PlaceRow(
    val name: String,
    @ColumnInfo(name = "item_count") val itemCount: Int,
    val cover: Long?,
    @ColumnInfo(name = "country_code") val countryCode: String?,
    @ColumnInfo(name = "cover_etag") val coverEtag: String?,
    @ColumnInfo(name = "cover_blur_hash") val coverBlurHash: String?,
)

/** A geotagged photo for the map (MP-1): a few columns, cheap for the whole library. */
data class MapPointRow(
    @ColumnInfo(name = "file_id") val fileId: Long,
    val latitude: Double,
    val longitude: Double,
    @ColumnInfo(name = "capture_time") val captureTime: Long,
    val etag: String,
)

/** A geotagged photo as "Then and now" and travel need it (SPEC §7.8, as iOS `LocatedItem`). */
data class LocatedRow(
    @ColumnInfo(name = "file_id") val fileId: Long,
    val latitude: Double,
    val longitude: Double,
    @ColumnInfo(name = "capture_time") val captureTime: Long,
    val place: String?,
    @ColumnInfo(name = "place_country") val placeCountry: String?,
    val favorite: Boolean,
    val etag: String,
)

@Dao
interface PlaceDao {
    /** The server's places with their covers' ETag and BlurHash where the index has the cover. */
    @Query(
        """
        SELECT p.name, p.item_count, p.cover, p.country_code, m.etag AS cover_etag, m.blur_hash AS cover_blur_hash
        FROM place p LEFT JOIN media m ON m.file_id = p.cover
        """,
    )
    fun observeAll(): Flow<List<PlaceRow>>

    @Query("SELECT COUNT(*) FROM place")
    suspend fun count(): Int

    @Upsert
    suspend fun upsert(places: List<PlaceEntity>)

    @Query("DELETE FROM place WHERE name NOT IN (:names)")
    suspend fun deleteOthers(names: List<String>)

    @Query("DELETE FROM place")
    suspend fun deleteAll()

    /** The server's list as it is now. */
    @Transaction
    suspend fun replace(places: List<PlaceEntity>) {
        if (places.isEmpty()) {
            deleteAll()
        } else {
            deleteOthers(places.map { it.name })
            upsert(places)
        }
    }

    /**
     * The places of the library index (servers without the Photos places list, or before it was read): each place
     * name with its country, its count and its newest photo as the cover. Archived photos (SPEC §7.13) are left out.
     */
    @Query(
        """
        SELECT m.place AS name, COUNT(*) AS item_count, m.file_id AS cover, m.place_country AS country_code,
            m.etag AS cover_etag, m.blur_hash AS cover_blur_hash, MAX(m.capture_time) AS newest
        FROM media m
        WHERE m.place IS NOT NULL AND m.place != '' AND m.is_live_photo_video = 0
          AND m.source_root != '$ARCHIVE_ROOT'
        GROUP BY m.place
        """,
    )
    fun observeIndexPlaces(): Flow<List<PlaceRow>>

    /** Every geotagged photo and video of the timeline for the map (MP-1); 0, 0 is "no location", archived ones out. */
    @Query(
        """
        SELECT file_id, latitude, longitude, capture_time, etag FROM media
        WHERE latitude IS NOT NULL AND longitude IS NOT NULL AND NOT (latitude = 0 AND longitude = 0)
          AND is_live_photo_video = 0 AND source_root != '$ARCHIVE_ROOT'
        """,
    )
    fun observeMapPoints(): Flow<List<MapPointRow>>

    /** The map's photos with place, country and favourite ("Then and now", iOS §15.6); still images and videos. */
    @Query(
        """
        SELECT file_id, latitude, longitude, capture_time, place, place_country, favorite, etag FROM media
        WHERE latitude IS NOT NULL AND longitude IS NOT NULL AND NOT (latitude = 0 AND longitude = 0)
          AND is_live_photo_video = 0 AND source_root != '$ARCHIVE_ROOT'
        """,
    )
    fun observeLocated(): Flow<List<LocatedRow>>

    /** One photo as [observeLocated] has it; null when it has no position (the viewer's "Then and now"). */
    @Query(
        """
        SELECT file_id, latitude, longitude, capture_time, place, place_country, favorite, etag FROM media
        WHERE file_id = :fileId AND latitude IS NOT NULL AND longitude IS NOT NULL
          AND NOT (latitude = 0 AND longitude = 0)
        """,
    )
    suspend fun located(fileId: Long): LocatedRow?

    /**
     * The photos of [observeLocated] in a box: [west] to [east] (west > east across the antimeridian), [south] to
     * [north] (the viewer's "Then and now", as iOS `thenAndNowSpot(around:)`).
     */
    @Query(
        """
        SELECT file_id, latitude, longitude, capture_time, place, place_country, favorite, etag FROM media
        WHERE latitude BETWEEN :south AND :north
          AND ((:west <= :east AND longitude BETWEEN :west AND :east)
            OR (:west > :east AND (longitude >= :west OR longitude <= :east)))
          AND NOT (latitude = 0 AND longitude = 0)
          AND is_live_photo_video = 0 AND source_root != '$ARCHIVE_ROOT'
        """,
    )
    suspend fun locatedIn(west: Double, south: Double, east: Double, north: Double): List<LocatedRow>

    /** A place's photos in the timeline's order (MP-2); the index has the same place names as the server. */
    @Query(
        """
        SELECT m.file_id, m.capture_time, m.kind, m.mime_type, m.etag, m.width, m.height, m.favorite,
            m.live_photo_peer, m.blur_hash, m.path, m.has_preview, p.duration_ms, p.motion_length,
            c.local_time, c.capture_offset,
            EXISTS(SELECT 1 FROM offline_file o WHERE o.file_id = m.file_id) AS available_offline,
            EXISTS(SELECT 1 FROM offline_pin op WHERE op.kind = 'FILE' AND op.target_id = m.file_id)
                AS offline_pinned
        FROM media m LEFT JOIN media_probe p ON p.file_id = m.file_id AND p.etag = m.etag
            LEFT JOIN media_capture c ON c.file_id = m.file_id AND c.etag = m.etag
        WHERE m.is_live_photo_video = 0 AND m.source_root != '$ARCHIVE_ROOT' AND m.place = :place
        ORDER BY m.capture_time DESC, m.file_id DESC
        """,
    )
    fun observePlaceTimeline(place: String): Flow<List<TimelineRow>>

    /**
     * The photos taken in a country (TG-3): the server's country of the photo, else the country of its place; taken
     * from [from] to before [to].
     */
    @Query(
        """
        SELECT m.file_id, m.capture_time, m.kind, m.mime_type, m.etag, m.width, m.height, m.favorite,
            m.live_photo_peer, m.blur_hash, m.path, m.has_preview, p.duration_ms, p.motion_length,
            c.local_time, c.capture_offset,
            EXISTS(SELECT 1 FROM offline_file o WHERE o.file_id = m.file_id) AS available_offline,
            EXISTS(SELECT 1 FROM offline_pin op WHERE op.kind = 'FILE' AND op.target_id = m.file_id)
                AS offline_pinned
        FROM media m LEFT JOIN media_probe p ON p.file_id = m.file_id AND p.etag = m.etag
            LEFT JOIN media_capture c ON c.file_id = m.file_id AND c.etag = m.etag
        WHERE m.is_live_photo_video = 0 AND m.source_root != '$ARCHIVE_ROOT'
          AND (m.place_country = :code OR ((m.place_country IS NULL OR m.place_country = '')
            AND m.place IN (SELECT name FROM place WHERE country_code = :code)))
          AND m.capture_time >= :from AND m.capture_time < :to
        ORDER BY m.capture_time DESC, m.file_id DESC
        """,
    )
    fun observeCountryTimeline(code: String, from: Long, to: Long): Flow<List<TimelineRow>>

    /**
     * The geotagged photos of an area of the map (MP-1, "Photos in this area"): from [west] to [east] (both within
     * ±180°; west > east across the antimeridian) and [south] to [north], taken from [from] to before [to].
     */
    @Query(
        """
        SELECT m.file_id, m.capture_time, m.kind, m.mime_type, m.etag, m.width, m.height, m.favorite,
            m.live_photo_peer, m.blur_hash, m.path, m.has_preview, p.duration_ms, p.motion_length,
            c.local_time, c.capture_offset,
            EXISTS(SELECT 1 FROM offline_file o WHERE o.file_id = m.file_id) AS available_offline,
            EXISTS(SELECT 1 FROM offline_pin op WHERE op.kind = 'FILE' AND op.target_id = m.file_id)
                AS offline_pinned
        FROM media m LEFT JOIN media_probe p ON p.file_id = m.file_id AND p.etag = m.etag
            LEFT JOIN media_capture c ON c.file_id = m.file_id AND c.etag = m.etag
        WHERE m.is_live_photo_video = 0 AND m.source_root != '$ARCHIVE_ROOT'
          AND m.latitude BETWEEN :south AND :north
          AND ((:west <= :east AND m.longitude BETWEEN :west AND :east)
            OR (:west > :east AND (m.longitude >= :west OR m.longitude <= :east)))
          AND NOT (m.latitude = 0 AND m.longitude = 0)
          AND m.capture_time >= :from AND m.capture_time < :to
        ORDER BY m.capture_time DESC, m.file_id DESC
        """,
    )
    fun observeAreaTimeline(
        west: Double,
        south: Double,
        east: Double,
        north: Double,
        from: Long,
        to: Long,
    ): Flow<List<TimelineRow>>
}
