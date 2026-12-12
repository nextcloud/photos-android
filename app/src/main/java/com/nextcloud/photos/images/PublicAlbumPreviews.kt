/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.images

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.request.ImageRequest
import coil3.request.Options
import com.nextcloud.photos.core.network.PublicAlbumService
import com.nextcloud.photos.feature.albums.PublicAlbumImages
import okhttp3.Request
import okio.Buffer
import okio.FileSystem
import java.io.IOException

/**
 * A preview of a public album's photo (SH-6): `publicPreview` with the album's token, no account. Kept in Coil's
 * memory cache only, as nothing of a public album is stored.
 */
data class PublicPreviewRequest(val serverUrl: String, val token: String, val fileId: Long, val size: Int)

/** Loads [PublicPreviewRequest]s with the album's client (certificate trust as for the app's own calls). */
class PublicPreviewFetcher(private val service: PublicAlbumService, private val request: PublicPreviewRequest) :
    Fetcher {
    override suspend fun fetch(): FetchResult {
        val url = service.previewUrl(request.serverUrl, request.token, request.fileId, request.size)
        val call = service.client(request.serverUrl, request.token).newCall(Request.Builder().url(url).build())
        val buffer = call.execute().use { response ->
            if (!response.isSuccessful) throw IOException("Public preview: HTTP ${response.code}")
            Buffer().apply { writeAll(response.body.source()) }
        }
        return SourceFetchResult(
            source = ImageSource(buffer, FileSystem.SYSTEM),
            mimeType = null,
            dataSource = DataSource.NETWORK,
        )
    }

    class Factory(private val service: PublicAlbumService) : Fetcher.Factory<PublicPreviewRequest> {
        override fun create(data: PublicPreviewRequest, options: Options, imageLoader: ImageLoader): Fetcher =
            PublicPreviewFetcher(service, data)
    }

    object Key : Keyer<PublicPreviewRequest> {
        override fun key(data: PublicPreviewRequest, options: Options): String =
            "public:${data.serverUrl}:${data.token}:${data.fileId}:${data.size}"
    }
}

/**
 * The pictures of the public album of [serverUrl] and [token]; a large one shows the tile's preview (cached) under it
 * while it loads, as iOS loads a small preview first.
 */
@Composable
fun rememberPublicAlbumImages(serverUrl: String, token: String, imageLoader: ImageLoader) =
    remember(serverUrl, token, imageLoader) {
        PublicAlbumImages { photo, size, contentScale, modifier ->
            Box(modifier) {
                if (size > TILE_PIXELS) {
                    PublicPreview(
                        PublicPreviewRequest(serverUrl, token, photo.fileId, TILE_PIXELS),
                        imageLoader,
                        contentScale,
                    )
                }
                PublicPreview(PublicPreviewRequest(serverUrl, token, photo.fileId, size), imageLoader, contentScale)
            }
        }
    }

@Composable
private fun PublicPreview(data: PublicPreviewRequest, imageLoader: ImageLoader, contentScale: ContentScale) {
    val context = LocalContext.current
    val request = remember(data) { ImageRequest.Builder(context).data(data).build() }
    AsyncImage(
        model = request,
        contentDescription = null,
        imageLoader = imageLoader,
        contentScale = contentScale,
        modifier = Modifier.fillMaxSize(),
    )
}

private const val TILE_PIXELS = 256
