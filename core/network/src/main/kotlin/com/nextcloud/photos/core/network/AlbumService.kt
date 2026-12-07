/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import com.nextcloud.android.lib.resources.photos.albums.AddToPhotoAlbumRemoteOperation
import com.nextcloud.android.lib.resources.photos.albums.CreatePhotoAlbumRemoteOperation
import com.nextcloud.android.lib.resources.photos.albums.DeletePhotoAlbumRemoteOperation
import com.nextcloud.android.lib.resources.photos.albums.GetPhotoAlbumItemsRemoteOperation
import com.nextcloud.android.lib.resources.photos.albums.GetPhotoAlbumRemoteOperation
import com.nextcloud.android.lib.resources.photos.albums.GetPhotoAlbumsRemoteOperation
import com.nextcloud.android.lib.resources.photos.albums.PhotoAlbum
import com.nextcloud.android.lib.resources.photos.albums.PhotoAlbumCollaborator
import com.nextcloud.android.lib.resources.photos.albums.PhotoAlbumItem
import com.nextcloud.android.lib.resources.photos.albums.RemoveFromPhotoAlbumRemoteOperation
import com.nextcloud.android.lib.resources.photos.albums.RenamePhotoAlbumRemoteOperation
import com.nextcloud.android.lib.resources.photos.albums.SearchPhotoAlbumShareesRemoteOperation
import com.nextcloud.android.lib.resources.photos.albums.UpdatePhotoAlbumRemoteOperation
import com.nextcloud.photos.core.model.AlbumCollaborator
import com.owncloud.android.lib.common.operations.RemoteOperationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** An own album as the server lists it (photos-apple photos-server-api.md §6.1). */
data class RemoteAlbum(
    /** Its name in the DAV tree, which addresses it. */
    val name: String,
    val location: String?,
    val itemCount: Int?,
    /** `nc:last-photo`: the cover the server picks; null for an empty album. */
    val lastPhotoFileId: Long?,
    val dateStart: Long?,
    val dateEnd: Long?,
    /** `nc:cover`: the cover the owner chose (Photos with the extended API); null when none or not supported. */
    val coverFileId: Long? = null,
    /** `nc:description` (Photos with the extended API), null when not supported. */
    val description: String? = null,
    /** `d:getlastmodified` in epoch seconds, only on Photos with the extended API. */
    val lastModified: Long? = null,
    /** Users, groups and the public link it is shared with (SH-1, SH-2). */
    val collaborators: List<AlbumCollaborator> = emptyList(),
)

/** A photo or video of an album (photos-server-api.md §6.2); times are epoch seconds. */
data class RemoteAlbumItem(
    val fileId: Long,
    /** `<fileid>-<filename>`, which removes it from the album. */
    val childName: String,
    val name: String,
    /** Below the user's files root; null when the user does not own the file. */
    val ownerPath: String?,
    /** "user", or "filters" for photos a smart filter pulled in (they cannot be removed). */
    val origin: String?,
    val mimeType: String,
    val size: Long,
    val etag: String,
    val modifiedTime: Long,
    val originalDateTime: Long?,
    val width: Int?,
    val height: Int?,
    val latitude: Double?,
    val longitude: Double?,
    val place: String?,
    val favorite: Boolean,
    val permissions: String?,
    val hasPreview: Boolean,
    val hidden: Boolean,
    val blurHash: String?,
    val livePhotoPeer: Long?,
)

/**
 * The user's own albums in the Photos DAV tree (SPEC §7.5, AL-1…AL-5), through android-library's album operations
 * (android-library#2230), so they also work for SSO accounts. Failures are [NetworkException]s with the HTTP status.
 */
interface AlbumService {
    suspend fun albums(credentials: ClientCredentials): List<RemoteAlbum>

    suspend fun items(credentials: ClientCredentials, album: String): List<RemoteAlbumItem>

    /**
     * Creates an empty album; 405 when one with this name exists. With [location] or [description] (Photos with the
     * extended API), sets them afterwards.
     */
    suspend fun create(credentials: ClientCredentials, album: String, location: String?, description: String? = null)

    /**
     * Sets the album's [location], [description] (≤ 2000 characters) and [cover] (a file in the album, -1 for none);
     * null leaves one as it is. Description and cover need Photos with the extended API (AL-3, AL-7).
     */
    suspend fun update(
        credentials: ClientCredentials,
        album: String,
        location: String? = null,
        description: String? = null,
        cover: Long? = null,
    )

    /** 412 when another album has [newName]. */
    suspend fun rename(credentials: ClientCredentials, album: String, newName: String)

    suspend fun delete(credentials: ClientCredentials, album: String)

    /** Adds the user's own file at [path]; 409 when it is in the album already (or the album is gone). */
    suspend fun add(credentials: ClientCredentials, album: String, path: String)

    suspend fun remove(credentials: ClientCredentials, album: String, childName: String)

    /** One own album with its collaborators, read now (Depth 0); 404 when it is gone. */
    suspend fun album(credentials: ClientCredentials, album: String): RemoteAlbum

    /**
     * Shares the album with exactly [collaborators] (SH-1, SH-2): users and groups left out lose it, with the photos
     * they added; a link entry with an empty id makes a new public link. Fails for unknown users or groups.
     */
    suspend fun setCollaborators(credentials: ClientCredentials, album: String, collaborators: List<AlbumCollaborator>)

    /** Users and groups whose name or id matches [query] (the server's autocomplete), without the user. */
    suspend fun searchSharees(credentials: ClientCredentials, query: String): List<AlbumCollaborator>
}

@Suppress("TooManyFunctions") // one per album request of the Photos app
@Singleton
class LibraryAlbumService @Inject constructor(
    private val clients: NextcloudClientFactory,
    private val certificates: CertificateTrust,
) : AlbumService {

    override suspend fun albums(credentials: ClientCredentials): List<RemoteAlbum> = call(credentials) {
        GetPhotoAlbumsRemoteOperation().execute(it)
    }.map { it.toRemote() }

    override suspend fun items(credentials: ClientCredentials, album: String): List<RemoteAlbumItem> =
        call(credentials) { GetPhotoAlbumItemsRemoteOperation(album).execute(it) }.map { it.toRemote() }

    override suspend fun create(
        credentials: ClientCredentials,
        album: String,
        location: String?,
        description: String?,
    ) {
        write(credentials) { CreatePhotoAlbumRemoteOperation(album).execute(it) }
        update(credentials, album, location?.ifEmpty { null }, description?.ifEmpty { null })
    }

    override suspend fun update(
        credentials: ClientCredentials,
        album: String,
        location: String?,
        description: String?,
        cover: Long?,
    ) {
        if (location == null && description == null && cover == null) return
        write(credentials) {
            UpdatePhotoAlbumRemoteOperation(album, location = location, description = description, coverFileId = cover)
                .execute(it)
        }
    }

    override suspend fun rename(credentials: ClientCredentials, album: String, newName: String) =
        write(credentials) { RenamePhotoAlbumRemoteOperation(album, newName).execute(it) }

    override suspend fun delete(credentials: ClientCredentials, album: String) =
        write(credentials) { DeletePhotoAlbumRemoteOperation(album).execute(it) }

    override suspend fun add(credentials: ClientCredentials, album: String, path: String) =
        write(credentials) { AddToPhotoAlbumRemoteOperation(album, path).execute(it) }

    override suspend fun remove(credentials: ClientCredentials, album: String, childName: String) =
        write(credentials) { RemoveFromPhotoAlbumRemoteOperation(album, childName).execute(it) }

    override suspend fun album(credentials: ClientCredentials, album: String): RemoteAlbum =
        call(credentials) { GetPhotoAlbumRemoteOperation(album).execute(it) }.toRemote()

    override suspend fun setCollaborators(
        credentials: ClientCredentials,
        album: String,
        collaborators: List<AlbumCollaborator>,
    ) = write(credentials) {
        UpdatePhotoAlbumRemoteOperation(album, collaborators = collaborators.map { c -> c.toLibrary() }).execute(it)
    }

    override suspend fun searchSharees(credentials: ClientCredentials, query: String): List<AlbumCollaborator> =
        call(credentials) { SearchPhotoAlbumShareesRemoteOperation(query).execute(it) }.mapNotNull { it.toModel() }

    private suspend fun <T : Any> call(
        credentials: ClientCredentials,
        operation: (com.nextcloud.common.NextcloudClient) -> RemoteOperationResult<T>,
    ): T = certificates.retrying {
        withContext(Dispatchers.IO) { operation(clients.nextcloudClient(credentials)).dataOrThrow() }
    }

    private suspend fun write(
        credentials: ClientCredentials,
        operation: (com.nextcloud.common.NextcloudClient) -> RemoteOperationResult<Unit>,
    ) = certificates.retrying {
        withContext(Dispatchers.IO) {
            val result = operation(clients.nextcloudClient(credentials))
            if (!result.isSuccess) throw result.toNetworkException()
        }
    }

    private fun PhotoAlbum.toRemote() = RemoteAlbum(
        name = name,
        location = location,
        itemCount = itemCount,
        lastPhotoFileId = lastPhotoFileId,
        dateStart = dateRangeStart,
        dateEnd = dateRangeEnd,
        coverFileId = coverFileId,
        description = description,
        lastModified = lastModified,
        collaborators = collaborators.mapNotNull { it.toModel() },
    )

    private fun PhotoAlbumItem.toRemote() = RemoteAlbumItem(
        fileId = fileId,
        childName = childName,
        name = name,
        ownerPath = ownerPath,
        origin = origin,
        mimeType = mimeType ?: DEFAULT_MIME,
        size = size ?: 0,
        etag = etag.orEmpty(),
        modifiedTime = lastModified ?: originalDateTime ?: 0,
        originalDateTime = originalDateTime,
        width = width,
        height = height,
        latitude = latitude,
        longitude = longitude,
        place = place,
        favorite = favorite == true,
        permissions = permissions,
        hasPreview = hasPreview != false,
        hidden = hidden == true,
        blurHash = blurhash,
        livePhotoPeer = livePhotoPeerFileId,
    )

    private companion object {
        const val DEFAULT_MIME = "application/octet-stream"
    }
}

private fun PhotoAlbumCollaborator.toModel(): AlbumCollaborator? = when (type) {
    PhotoAlbumCollaborator.TYPE_USER -> AlbumCollaborator(id, label, AlbumCollaborator.Type.USER)
    PhotoAlbumCollaborator.TYPE_GROUP -> AlbumCollaborator(id, label, AlbumCollaborator.Type.GROUP)
    PhotoAlbumCollaborator.TYPE_LINK -> AlbumCollaborator(id, label, AlbumCollaborator.Type.LINK)
    else -> null
}

private fun AlbumCollaborator.toLibrary() = PhotoAlbumCollaborator(
    id = id,
    label = label,
    type = when (type) {
        AlbumCollaborator.Type.USER -> PhotoAlbumCollaborator.TYPE_USER
        AlbumCollaborator.Type.GROUP -> PhotoAlbumCollaborator.TYPE_GROUP
        AlbumCollaborator.Type.LINK -> PhotoAlbumCollaborator.TYPE_LINK
    },
)
