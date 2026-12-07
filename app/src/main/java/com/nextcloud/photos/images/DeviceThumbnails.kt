/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.images

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import android.widget.ImageView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.ImageLoader
import coil3.asImage
import coil3.compose.AsyncImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.request.ImageRequest
import coil3.request.Options
import coil3.request.target
import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.feature.backup.DeviceThumbnail

/**
 * The thumbnail of a photo or video on this device (SPEC §7.18.7): MediaStore's own, from the system's thumbnail cache.
 * Kept in Coil's memory cache only, never in the preview cache of the server's previews.
 *
 * @param id MediaStore `_ID`
 */
data class DeviceThumbnailRequest(val id: Long, val video: Boolean, val sizePx: Int) {
    /** The content URI on the "external" volume, which holds every external volume's files. */
    val uri: Uri
        get() = ContentUris.withAppendedId(
            if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            id,
        )
}

/** Loads [DeviceThumbnailRequest]s for Coil. */
class DeviceThumbnailFetcher(private val context: Context, private val request: DeviceThumbnailRequest) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val bitmap = thumbnail() ?: error("No thumbnail for ${request.uri}")
        return ImageFetchResult(image = bitmap.asImage(), isSampled = true, dataSource = DataSource.DISK)
    }

    private fun thumbnail(): Bitmap? {
        val resolver = context.contentResolver
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            resolver.loadThumbnail(request.uri, Size(request.sizePx, request.sizePx), null)
        } else if (request.video) {
            @Suppress("DEPRECATION")
            MediaStore.Video.Thumbnails.getThumbnail(resolver, request.id, MediaStore.Video.Thumbnails.MINI_KIND, null)
        } else {
            @Suppress("DEPRECATION")
            MediaStore.Images.Thumbnails.getThumbnail(
                resolver,
                request.id,
                MediaStore.Images.Thumbnails.MINI_KIND,
                null,
            )
        }
    }

    class Factory(private val context: Context) : Fetcher.Factory<DeviceThumbnailRequest> {
        override fun create(data: DeviceThumbnailRequest, options: Options, imageLoader: ImageLoader): Fetcher =
            DeviceThumbnailFetcher(context, data)
    }

    /** Memory cache key: the file and the size. */
    object Key : Keyer<DeviceThumbnailRequest> {
        override fun key(data: DeviceThumbnailRequest, options: Options): String =
            "device:${data.video}:${data.id}:${data.sizePx}"
    }
}

/** Loads a device photo's thumbnail into a grid tile. */
fun ImageView.loadDeviceThumbnail(request: DeviceThumbnailRequest, imageLoader: ImageLoader) {
    imageLoader.enqueue(ImageRequest.Builder(context).data(request).target(this).build())
}

/** The thumbnails of "Not backed up yet" (SPEC §7.18.6). */
fun deviceThumbnail(imageLoader: ImageLoader): DeviceThumbnail = DeviceThumbnail { item: BackupLedgerItem, modifier ->
    DeviceThumbnailImage(item, imageLoader, modifier)
}

@Composable
private fun DeviceThumbnailImage(item: BackupLedgerItem, imageLoader: ImageLoader, modifier: Modifier) {
    val id = item.mediaStoreId ?: return
    AsyncImage(
        model = ImageRequest.Builder(LocalContext.current)
            .data(DeviceThumbnailRequest(id, item.video, GRID_THUMBNAIL_PX))
            .build(),
        contentDescription = null,
        imageLoader = imageLoader,
        contentScale = ContentScale.Crop,
        modifier = modifier,
    )
}

private const val GRID_THUMBNAIL_PX = 320
