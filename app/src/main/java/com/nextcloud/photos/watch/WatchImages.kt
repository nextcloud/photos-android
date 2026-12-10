/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.watch

import android.content.Context
import android.graphics.Bitmap
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.nextcloud.android.common.ui.image.model.NextcloudPreviewRequest
import com.nextcloud.android.common.ui.image.model.PreviewSize
import com.nextcloud.photos.core.domain.companion.WatchCandidate
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.WatchDigest
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject

/** The watch's photos (SPEC §10): JPEGs of at most [WatchDigest.PHOTO_PIXELS] pixels. */
fun interface WatchImages {
    suspend fun jpeg(account: Account, photo: WatchCandidate): ByteArray?
}

/**
 * The server's 1024 preview through the app's image loader (from its cache when the photo was seen, else from the
 * server, as iOS's image pipeline), scaled to [WatchDigest.PHOTO_PIXELS].
 */
class CoilWatchImages @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val imageLoader: dagger.Lazy<ImageLoader>,
) : WatchImages {
    override suspend fun jpeg(account: Account, photo: WatchCandidate): ByteArray? {
        val request = ImageRequest.Builder(context)
            .data(
                NextcloudPreviewRequest(
                    accountKey = account.id.value,
                    serverUrl = account.serverUrl,
                    fileId = photo.fileId,
                    etag = photo.etag,
                    size = PreviewSize.MEDIUM,
                    mimeFallback = false,
                ),
            )
            .size(WatchDigest.PHOTO_PIXELS)
            .allowHardware(false)
            .build()
        val bitmap = (imageLoader.get().execute(request) as? SuccessResult)?.image?.toBitmap() ?: return null
        return withContext(Dispatchers.Default) {
            ByteArrayOutputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                out.toByteArray()
            }
        }
    }

    private companion object {
        const val JPEG_QUALITY = 80
    }
}
