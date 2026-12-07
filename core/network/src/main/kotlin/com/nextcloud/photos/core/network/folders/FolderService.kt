/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.folders

import com.nextcloud.android.lib.resources.photos.folders.GetPhotoFolderContentRemoteOperation
import com.nextcloud.android.lib.resources.photos.folders.PhotoFolder
import com.nextcloud.android.lib.resources.photos.folders.PhotoFolderContent
import com.nextcloud.android.lib.resources.photos.folders.PhotoFolderListing
import com.nextcloud.android.lib.resources.photos.folders.PhotoFolderNode
import com.nextcloud.android.lib.resources.photos.folders.ReadPhotoFolderRemoteOperation
import com.nextcloud.android.lib.resources.photos.model.PhotoEntry
import com.nextcloud.photos.core.network.CertificateTrust
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NextcloudClientFactory
import com.nextcloud.photos.core.network.dataOrThrow
import com.nextcloud.photos.core.network.index.RemotePhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** A subfolder in the Folders or "Shared with you" view (FS-1, FS-2). */
data class RemoteFolder(
    val fileId: Long,
    /** Below the user's files root, for example "/Photos/2025". */
    val path: String,
    val name: String,
    val etag: String?,
    /** `nc:mount-type`: null for own storage, "shared" for a received share, "group" for a group folder. */
    val mountType: String?,
    val ownerId: String?,
    val ownerName: String?,
    val permissions: String?,
    /** Up to four photos for the folder's mosaic, where the server names them (Photos with the extended API). */
    val previews: List<RemotePreview>,
)

/** A photo of a folder's mosaic. */
data class RemotePreview(val fileId: Long, val etag: String)

/** What a folder shows: its own entry, the subfolders that hold photos or videos, and its photos and videos. */
data class RemoteFolderContent(
    val folder: RemoteFolder,
    val subfolders: List<RemoteFolder>,
    val photos: List<RemotePhoto>,
)

/**
 * The folders of the user's files with photos and videos, as the Photos web app's Folders and "Shared with you" views
 * show them (SPEC §7.11, photos-apple `photos-server-api.md` §8).
 */
interface FolderService {
    /**
     * The folder [path] in the Folders view, or with [shared] in "Shared with you" (received shares and group
     * folders): only subfolders with photos or videos within four levels and no `.nomedia`, and its photos and videos.
     * Fails with 404 when the folder is gone.
     */
    suspend fun content(credentials: ClientCredentials, path: String, shared: Boolean): RemoteFolderContent
}

/**
 * [FolderService] with android-library (android-library#2236): the Photos app's listing names what to show (it knows
 * which subfolders hold media and which are shared), a PROPFIND of the folder adds what the grid needs (capture times,
 * sizes, places, who shared a folder). Both run at the same time.
 */
@Singleton
class LibraryFolderService @Inject constructor(
    private val clients: NextcloudClientFactory,
    private val certificates: CertificateTrust,
) : FolderService {

    override suspend fun content(credentials: ClientCredentials, path: String, shared: Boolean) =
        certificates.retrying {
            withContext(Dispatchers.IO) {
                val client = clients.nextcloudClient(credentials)
                coroutineScope {
                    val photosListing = async {
                        GetPhotoFolderContentRemoteOperation(path, shared).execute(client).dataOrThrow()
                    }
                    val davListing = async { ReadPhotoFolderRemoteOperation(path).execute(client).dataOrThrow() }
                    FolderContentMerge.merge(photosListing.await(), davListing.await())
                }
            }
        }
}

/** Joins the Photos app's listing (what to show) with the folder's PROPFIND (the details). */
internal object FolderContentMerge {
    fun merge(photos: PhotoFolderContent, dav: PhotoFolderListing): RemoteFolderContent {
        val davFolders = dav.subfolders.associateBy { it.fileId }
        val davFiles = dav.files.associateBy { it.fileId }
        val (folders, files) = photos.children.partition { it.isFolder }
        return RemoteFolderContent(
            folder = dav.folder.toRemote(previews = emptyList()),
            subfolders = folders.map { node -> davFolders[node.fileId]?.toRemote(node.previews()) ?: node.toRemote() },
            // The listing names the photos and videos of this view; the PROPFIND has their details.
            photos = files.mapNotNull { node -> davFiles[node.fileId]?.toRemotePhoto() },
        )
    }

    private fun PhotoFolderNode.previews() = previews.map { RemotePreview(it.fileId, it.etag.orEmpty()) }

    private fun PhotoFolder.toRemote(previews: List<RemotePreview>) = RemoteFolder(
        fileId = fileId,
        path = remotePath,
        name = name,
        etag = etag,
        mountType = mountType?.takeIf { it.isNotEmpty() },
        ownerId = ownerId,
        ownerName = ownerDisplayName,
        permissions = permissions,
        previews = previews,
    )

    private fun PhotoFolderNode.toRemote() = RemoteFolder(
        fileId = fileId,
        path = remotePath,
        name = name,
        etag = etag,
        mountType = null,
        ownerId = ownerId,
        ownerName = null,
        permissions = permissions,
        previews = previews(),
    )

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

    private const val DEFAULT_MIME = "application/octet-stream"
}
