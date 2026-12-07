/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.testing

import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.folders.FolderService
import com.nextcloud.photos.core.network.folders.RemoteFolder
import com.nextcloud.photos.core.network.folders.RemoteFolderContent
import com.nextcloud.photos.core.network.folders.RemotePreview
import com.nextcloud.photos.core.network.index.RemotePhoto

/** Folders in memory (FS-1, FS-2): the content of each path per view, or [failure] for every request. */
class FakeFolderService : FolderService {
    private val folders = mutableMapOf<Pair<Boolean, String>, RemoteFolderContent>()

    /** Every request as (path, shared). */
    val requests = mutableListOf<Pair<String, Boolean>>()

    var failure: NetworkFailure? = null

    fun put(
        path: String,
        shared: Boolean = false,
        subfolders: List<RemoteFolder> = emptyList(),
        photos: List<RemotePhoto> = emptyList(),
    ) {
        folders[shared to path] = RemoteFolderContent(remoteFolder(path), subfolders, photos)
    }

    override suspend fun content(credentials: ClientCredentials, path: String, shared: Boolean): RemoteFolderContent {
        requests += path to shared
        failure?.let { throw NetworkException(it) }
        return folders[shared to path]
            ?: throw NetworkException(NetworkFailure.OTHER, "Not found", httpStatus = NOT_FOUND)
    }

    private companion object {
        const val NOT_FOUND = 404
    }
}

/** A folder as the server lists it; [ownerName] makes it a received share. */
fun remoteFolder(
    path: String,
    fileId: Long = path.hashCode().toLong(),
    etag: String = "e$path",
    ownerName: String? = null,
    permissions: String = "RGDNVCK",
    previews: List<Long> = emptyList(),
) = RemoteFolder(
    fileId = fileId,
    path = path,
    name = path.substringAfterLast('/'),
    etag = etag,
    mountType = if (ownerName != null) "shared" else null,
    ownerId = ownerName?.lowercase(),
    ownerName = ownerName,
    permissions = permissions,
    previews = previews.map { RemotePreview(it, "p$it") },
)
