/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.images

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.nextcloud.android.common.ui.image.model.NextcloudPreviewRequest
import com.nextcloud.android.common.ui.image.model.PreviewSize
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.ui.video.PreviewBitmaps
import com.nextcloud.photos.feature.viewer.film.FilmPictures

/**
 * The pictures of memory films (SPEC §8): the server's previews through the app's image cache (the 1024 preview, or
 * the 4096 one for larger pictures), software bitmaps so the film can find faces in them and draw them on any canvas.
 */
@Composable
fun rememberFilmImages(account: Account, imageLoader: ImageLoader): FilmPictures {
    val context = LocalContext.current.applicationContext
    return remember(account.id, account.serverUrl, imageLoader) {
        FilmPictures { item, maxPixels ->
            val request = ImageRequest.Builder(context)
                .data(
                    NextcloudPreviewRequest(
                        accountKey = account.id.value,
                        serverUrl = account.serverUrl,
                        fileId = item.fileId,
                        etag = item.etag,
                        size = if (maxPixels > PreviewSize.LARGE.pixels) PreviewSize.FULL else PreviewSize.LARGE,
                        mimeFallback = false,
                    ),
                )
                .size(maxPixels)
                .allowHardware(false)
                .build()
            (imageLoader.execute(request) as? SuccessResult)?.image?.toBitmap()
        }
    }
}

/**
 * Previews as software bitmaps for videos drawn on a canvas (the time-lapse of "Then and now", the year in review's
 * cards): the 1024 preview, or the 4096 one for larger pictures, through the app's image cache.
 */
@Composable
fun rememberPreviewBitmaps(account: Account, imageLoader: ImageLoader): PreviewBitmaps {
    val context = LocalContext.current.applicationContext
    return remember(account.id, account.serverUrl, imageLoader) {
        PreviewBitmaps { fileId, etag, maxPixels ->
            val request = ImageRequest.Builder(context)
                .data(
                    NextcloudPreviewRequest(
                        accountKey = account.id.value,
                        serverUrl = account.serverUrl,
                        fileId = fileId,
                        etag = etag,
                        size = if (maxPixels > PreviewSize.LARGE.pixels) PreviewSize.FULL else PreviewSize.LARGE,
                        mimeFallback = false,
                    ),
                )
                .size(maxPixels)
                .allowHardware(false)
                .build()
            (imageLoader.execute(request) as? SuccessResult)?.image?.toBitmap()
        }
    }
}
