/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.index

import com.nextcloud.android.lib.resources.files.GetEtagRemoteOperation
import com.nextcloud.android.lib.resources.photos.SearchPhotosRemoteOperation
import com.nextcloud.android.lib.resources.photos.model.PhotoEntry
import com.nextcloud.android.lib.resources.photos.model.PhotoPropertySet
import com.nextcloud.android.lib.resources.photos.model.PhotoSearchCursor
import com.nextcloud.android.lib.resources.photos.model.PhotoSearchQuery
import com.nextcloud.photos.core.network.CertificateTrust
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NextcloudClientFactory
import com.nextcloud.photos.core.network.dataOrThrow
import com.owncloud.android.lib.common.operations.RemoteOperationResult.ResultCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** [PhotoIndexService] with android-library's timeline SEARCH and folder ETag (android-library#2228). */
@Singleton
class LibraryPhotoIndexService @Inject constructor(
    private val clients: NextcloudClientFactory,
    private val certificates: CertificateTrust,
) : PhotoIndexService {

    override suspend fun folderEtag(credentials: ClientCredentials, folder: String): String? = certificates.retrying {
        withContext(Dispatchers.IO) {
            @Suppress("DEPRECATION")
            val result = GetEtagRemoteOperation(folder).execute(clients.nextcloudClient(credentials))
            if (result.code == ResultCode.FILE_NOT_FOUND) null else result.dataOrThrow()
        }
    }

    override suspend fun page(
        credentials: ClientCredentials,
        folder: String,
        mimeTypes: List<String>,
        query: IndexQuery,
        after: IndexCursor?,
        limit: Int,
    ): IndexPage = certificates.retrying {
        withContext(Dispatchers.IO) {
            val search = PhotoSearchQuery(
                folders = listOf(folder),
                mimeTypes = mimeTypes,
                propertySet = if (query == IndexQuery.Favorites) PhotoPropertySet.MINIMAL else PhotoPropertySet.FULL,
                favoritesOnly = query == IndexQuery.Favorites,
                changedSince = (query as? IndexQuery.ChangedSince)?.since,
                pageSize = limit,
                cursor = after?.let { PhotoSearchCursor(it.time, it.fileIdsAtTime) },
            )

            @Suppress("DEPRECATION")
            val result = SearchPhotosRemoteOperation(search).execute(clients.nextcloudClient(credentials))
            // A timeline folder that does not exist (yet) is simply empty.
            if (result.code == ResultCode.FILE_NOT_FOUND) return@withContext IndexPage(emptyList(), null)
            val page = result.dataOrThrow()
            IndexPage(
                items = page.entries.map { it.toRemotePhoto() },
                next = page.nextCursor?.let { IndexCursor(it.originalDateTime, it.fileIdsAtDateTime) },
            )
        }
    }

    private fun PhotoEntry.toRemotePhoto() = RemotePhoto(
        fileId = fileId,
        path = remotePath,
        name = name,
        mimeType = mimeType ?: DEFAULT_MIME,
        size = size ?: 0,
        etag = etag.orEmpty(),
        modifiedTime = lastModified ?: originalDateTime ?: 0,
        uploadTime = uploadTime,
        originalDateTime = originalDateTime,
        width = width,
        height = height,
        latitude = latitude,
        longitude = longitude,
        place = place,
        placeCountry = placeCountry,
        favorite = favorite == true,
        permissions = permissions,
        mountType = mountType?.takeIf { it.isNotEmpty() },
        ownerId = ownerId,
        hasPreview = hasPreview != false,
        hidden = hidden == true,
        blurHash = blurhash,
        livePhotoPeer = livePhotoPeerFileId,
        caption = caption,
    )

    private companion object {
        const val DEFAULT_MIME = "application/octet-stream"
    }
}
