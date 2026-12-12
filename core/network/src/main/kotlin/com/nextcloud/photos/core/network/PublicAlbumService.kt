/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import com.nextcloud.android.lib.resources.photos.albums.GetPublicPhotoAlbumRemoteOperation
import com.nextcloud.android.lib.resources.photos.albums.PhotoAlbumItem
import com.nextcloud.android.lib.resources.photos.albums.PublicPhotoAlbum
import com.nextcloud.photos.core.model.PublicAlbum
import com.nextcloud.photos.core.model.PublicPhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Public albums (SH-6, as photos-apple `PublicAlbumAPI`): read anonymously over `/remote.php/dav/photospublic/<token>`
 * with Basic auth `<token>:`, as the web app does; previews from `publicPreview`.
 */
interface PublicAlbumService {
    /** The album and its photos; [NetworkException] with HTTP 404 when the link is unknown or was removed. */
    suspend fun album(serverUrl: String, token: String): PublicAlbum

    /** An HTTP client that sends the album's credentials to its server (previews and originals). */
    fun client(serverUrl: String, token: String): OkHttpClient

    /** A preview of [fileId] at most [size] pixels wide and high. */
    fun previewUrl(serverUrl: String, token: String, fileId: Long, size: Int): String =
        PublicPhotoAlbum.previewUri(serverUrl, token, fileId, size)

    /** The original file of [childName]; needs [client]. */
    fun originalUrl(serverUrl: String, token: String, childName: String): String =
        PublicPhotoAlbum.originalUri(serverUrl, token, childName)
}

@Singleton
class LibraryPublicAlbumService @Inject constructor(
    private val clients: NextcloudClientFactory,
    private val authenticated: AuthenticatedHttpClients,
    private val certificates: CertificateTrust,
) : PublicAlbumService {
    override suspend fun album(serverUrl: String, token: String): PublicAlbum = certificates.retrying {
        withContext(Dispatchers.IO) {
            val album = GetPublicPhotoAlbumRemoteOperation(token)
                .execute(clients.nextcloudClient(credentials(serverUrl, token)))
                .dataOrThrow()
            PublicAlbum(
                title = album.album.title,
                description = album.album.description?.takeIf { it.isNotBlank() },
                location = album.album.location?.takeIf { it.isNotBlank() },
                photos = album.items.filterNot { it.hidden == true }.map { it.toPublicPhoto() }
                    .sortedByDescending { it.captureTime },
            )
        }
    }

    override fun client(serverUrl: String, token: String): OkHttpClient =
        authenticated.client(credentials(serverUrl, token))

    /** The token is the user and there is no password (`PublicPhotoAlbum.credentials`). */
    private fun credentials(serverUrl: String, token: String) =
        ClientCredentials.Basic(serverUrl.trimEnd('/'), userId = token, loginName = token, appPassword = "")

    private fun PhotoAlbumItem.toPublicPhoto() = PublicPhoto(
        fileId = fileId,
        childName = childName,
        name = name,
        mimeType = mimeType ?: DEFAULT_MIME_TYPE,
        captureTime = originalDateTime ?: lastModified ?: 0,
        width = width,
        height = height,
        blurhash = blurhash,
    )

    private companion object {
        const val DEFAULT_MIME_TYPE = "application/octet-stream"
    }
}
