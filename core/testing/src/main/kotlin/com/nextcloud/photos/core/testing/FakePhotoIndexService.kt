/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.testing

import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.index.IndexCursor
import com.nextcloud.photos.core.network.index.IndexPage
import com.nextcloud.photos.core.network.index.IndexQuery
import com.nextcloud.photos.core.network.index.PhotoIndexService
import com.nextcloud.photos.core.network.index.RemotePhoto

/**
 * An in-memory server for the sync engine (SPEC §14 FakeDavServer): folders with photos and an ETag that changes
 * whenever a photo is added, changed or removed, but not when the favourite flag changes, as on Nextcloud.
 */
class FakePhotoIndexService : PhotoIndexService {
    private val photos = linkedMapOf<Long, RemotePhoto>()
    private var etagCounter = 0
    val requests = mutableListOf<IndexQuery>()

    /** When set, every request fails with it (server unreachable, maintenance, …). */
    var failure: NetworkException? = null

    var folderEtag: String = "etag-0"
        private set

    fun put(vararg items: RemotePhoto) {
        items.forEach { photos[it.fileId] = it }
        folderEtag = "etag-${++etagCounter}"
    }

    fun remove(vararg fileIds: Long) {
        fileIds.forEach { photos.remove(it) }
        folderEtag = "etag-${++etagCounter}"
    }

    fun setFavorite(fileId: Long, favorite: Boolean) {
        photos[fileId] = photos.getValue(fileId).copy(favorite = favorite)
    }

    override suspend fun folderEtag(credentials: ClientCredentials, folder: String): String {
        failure?.let { throw it }
        return folderEtag
    }

    override suspend fun page(
        credentials: ClientCredentials,
        folder: String,
        mimeTypes: List<String>,
        query: IndexQuery,
        after: IndexCursor?,
        limit: Int,
    ): IndexPage {
        failure?.let { throw it }
        requests += query
        val matching = photos.values
            .filter { it.path.startsWith(folder.trimEnd('/') + "/") && it.mimeType in mimeTypes }
            .filter {
                when (query) {
                    IndexQuery.All -> true
                    IndexQuery.Favorites -> it.favorite
                    is IndexQuery.ChangedSince -> it.modifiedTime > query.since || (it.uploadTime ?: 0) > query.since
                }
            }
            .sortedWith(compareByDescending<RemotePhoto> { it.time() }.thenByDescending { it.fileId })
            // As on Nextcloud: date <= cursor time, minus the ids already returned at that time.
            .filter {
                after == null || it.time() < after.time ||
                    (it.time() == after.time && it.fileId !in after.fileIdsAtTime)
            }
        val page = matching.take(limit)
        if (page.size < limit || page.isEmpty()) return IndexPage(page, null)
        val lastTime = page.last().time()
        val previous = if (after?.time == lastTime) after.fileIdsAtTime else emptyList()
        return IndexPage(
            page,
            IndexCursor(
                lastTime,
                previous + page.filter {
                    it.time() == lastTime
                }.map { it.fileId },
            ),
        )
    }

    private fun RemotePhoto.time() = originalDateTime ?: modifiedTime
}

/** 14 November 2023, the capture time of test photo 0. */
private const val BASE_TIME = 1_700_000_000L

/** A photo in /Photos for tests. */
fun remotePhoto(
    fileId: Long,
    time: Long = BASE_TIME + fileId,
    path: String = "/Photos/IMG_$fileId.jpg",
    mimeType: String = "image/jpeg",
    favorite: Boolean = false,
    hidden: Boolean = false,
    livePhotoPeer: Long? = null,
) = RemotePhoto(
    fileId = fileId,
    path = path,
    name = path.substringAfterLast('/'),
    mimeType = mimeType,
    size = 1000,
    etag = "e$fileId",
    modifiedTime = time,
    uploadTime = time,
    originalDateTime = time,
    width = 4000,
    height = 3000,
    latitude = null,
    longitude = null,
    place = null,
    placeCountry = null,
    favorite = favorite,
    permissions = "RGDNVW",
    mountType = null,
    ownerId = "alice",
    hasPreview = true,
    hidden = hidden,
    blurHash = null,
    livePhotoPeer = livePhotoPeer,
    caption = null,
)
