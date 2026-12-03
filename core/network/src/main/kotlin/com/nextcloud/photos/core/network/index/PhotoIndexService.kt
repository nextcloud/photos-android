/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.index

import com.nextcloud.photos.core.network.ClientCredentials

/** One item of a timeline listing, as the server reports it (photos-apple photos-server-api.md §5.1). */
data class RemotePhoto(
    val fileId: Long,
    /** Below the user's files root, for example "/Photos/IMG_1.jpg". */
    val path: String,
    val name: String,
    val mimeType: String,
    val size: Long,
    val etag: String,
    val modifiedTime: Long,
    val uploadTime: Long?,
    /** nc:metadata-photos-original_date_time (epoch seconds). */
    val originalDateTime: Long?,
    val width: Int?,
    val height: Int?,
    val latitude: Double?,
    val longitude: Double?,
    val place: String?,
    val placeCountry: String?,
    val favorite: Boolean,
    val permissions: String?,
    val mountType: String?,
    val ownerId: String?,
    val hasPreview: Boolean,
    val hidden: Boolean,
    val blurHash: String?,
    val livePhotoPeer: Long?,
    val caption: String?,
)

/**
 * Keyset position: the next page has items at or before [time] except [fileIdsAtTime], the ones already returned at
 * exactly that time (Nextcloud cannot sort or compare by file id). Plain data, so a resumable sync can store it.
 */
data class IndexCursor(val time: Long, val fileIdsAtTime: List<Long>)

/** One page and where the next one starts; [next] is null after the last page. */
data class IndexPage(val items: List<RemotePhoto>, val next: IndexCursor?)

/** What a listing asks for (iOS §5.4.3, §5.4.4). */
sealed interface IndexQuery {
    /** Everything, newest first. */
    data object All : IndexQuery

    /** Modified or uploaded after [since] (epoch seconds). */
    data class ChangedSince(val since: Long) : IndexQuery

    /** Only favourites (the favourite flag does not change the folder ETag). */
    data object Favorites : IndexQuery
}

/** The server side of the library index for one account. */
interface PhotoIndexService {
    /** ETag of a timeline folder; null when the folder does not exist. */
    suspend fun folderEtag(credentials: ClientCredentials, folder: String): String?

    /** One page of media below [folder] with one of [mimeTypes], newest first. */
    suspend fun page(
        credentials: ClientCredentials,
        folder: String,
        mimeTypes: List<String>,
        query: IndexQuery,
        after: IndexCursor?,
        limit: Int,
    ): IndexPage
}
