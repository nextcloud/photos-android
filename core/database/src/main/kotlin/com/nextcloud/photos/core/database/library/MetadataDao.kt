/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.database.library

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction

/**
 * Capture time, position and ETag of a file wherever the index keeps a copy of it (SPEC §7.16 metadata editing): the
 * library and the rows of albums, folders, tags and people.
 */
@Dao
@Suppress("TooManyFunctions") // one statement per table, as Room wants it
interface MetadataDao {
    @Query("UPDATE media SET capture_time = :time WHERE file_id = :fileId")
    suspend fun mediaTime(fileId: Long, time: Long)

    @Query("UPDATE album_item SET capture_time = :time WHERE file_id = :fileId")
    suspend fun albumTime(fileId: Long, time: Long)

    @Query("UPDATE folder_item SET capture_time = :time WHERE file_id = :fileId")
    suspend fun folderTime(fileId: Long, time: Long)

    @Query("UPDATE tag_item SET capture_time = :time WHERE file_id = :fileId")
    suspend fun tagTime(fileId: Long, time: Long)

    @Query("UPDATE person_item SET capture_time = :time WHERE file_id = :fileId")
    suspend fun personTime(fileId: Long, time: Long)

    @Query(
        """UPDATE media SET latitude = :latitude, longitude = :longitude, place = :place,
            place_country = :country WHERE file_id = :fileId""",
    )
    suspend fun mediaPosition(fileId: Long, latitude: Double?, longitude: Double?, place: String?, country: String?)

    @Query("UPDATE album_item SET latitude = :latitude, longitude = :longitude, place = :place WHERE file_id = :fileId")
    suspend fun albumPosition(fileId: Long, latitude: Double?, longitude: Double?, place: String?)

    @Query(
        """UPDATE folder_item SET latitude = :latitude, longitude = :longitude, place = :place,
            place_country = :country WHERE file_id = :fileId""",
    )
    suspend fun folderPosition(fileId: Long, latitude: Double?, longitude: Double?, place: String?, country: String?)

    @Query(
        """UPDATE tag_item SET latitude = :latitude, longitude = :longitude, place = :place,
            place_country = :country WHERE file_id = :fileId""",
    )
    suspend fun tagPosition(fileId: Long, latitude: Double?, longitude: Double?, place: String?, country: String?)

    @Query(
        """UPDATE person_item SET latitude = :latitude, longitude = :longitude, place = :place,
            place_country = :country WHERE file_id = :fileId""",
    )
    suspend fun personPosition(fileId: Long, latitude: Double?, longitude: Double?, place: String?, country: String?)

    @Query("UPDATE media SET etag = :etag WHERE file_id = :fileId")
    suspend fun mediaEtag(fileId: Long, etag: String)

    @Query("UPDATE album_item SET etag = :etag WHERE file_id = :fileId")
    suspend fun albumEtag(fileId: Long, etag: String)

    @Query("UPDATE folder_item SET etag = :etag WHERE file_id = :fileId")
    suspend fun folderEtag(fileId: Long, etag: String)

    @Query("UPDATE tag_item SET etag = :etag WHERE file_id = :fileId")
    suspend fun tagEtag(fileId: Long, etag: String)

    @Query("UPDATE person_item SET etag = :etag WHERE file_id = :fileId")
    suspend fun personEtag(fileId: Long, etag: String)

    /** The capture time (the server's `original_date_time`) of the file everywhere. */
    @Transaction
    suspend fun setCaptureTime(fileId: Long, time: Long) {
        mediaTime(fileId, time)
        albumTime(fileId, time)
        folderTime(fileId, time)
        tagTime(fileId, time)
        personTime(fileId, time)
    }

    /** The position and place of the file everywhere; null for none (the server names the new place later). */
    @Transaction
    suspend fun setPosition(fileId: Long, latitude: Double?, longitude: Double?, place: String?, country: String?) {
        mediaPosition(fileId, latitude, longitude, place, country)
        albumPosition(fileId, latitude, longitude, place)
        folderPosition(fileId, latitude, longitude, place, country)
        tagPosition(fileId, latitude, longitude, place, country)
        personPosition(fileId, latitude, longitude, place, country)
    }

    /** A new version of the file (its metadata was written into it). */
    @Transaction
    suspend fun setEtag(fileId: Long, etag: String) {
        mediaEtag(fileId, etag)
        albumEtag(fileId, etag)
        folderEtag(fileId, etag)
        tagEtag(fileId, etag)
        personEtag(fileId, etag)
    }
}
