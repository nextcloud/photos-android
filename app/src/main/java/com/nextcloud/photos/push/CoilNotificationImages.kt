/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.push

import android.content.Context
import android.graphics.Bitmap
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.nextcloud.android.common.ui.image.model.NextcloudPreviewRequest
import com.nextcloud.android.common.ui.image.model.PreviewSize
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.notifications.daily.NotificationImages
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/**
 * The photo of the day's picture (SPEC §8, as iOS: the 1024 px preview): from the app's image cache when the photo
 * was seen, else from the server.
 */
class CoilNotificationImages @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val imageLoader: dagger.Lazy<ImageLoader>,
) : NotificationImages {
    override suspend fun bitmap(account: Account, fileId: Long, etag: String): Bitmap? {
        val request = ImageRequest.Builder(context)
            .data(
                NextcloudPreviewRequest(
                    accountKey = account.id.value,
                    serverUrl = account.serverUrl,
                    fileId = fileId,
                    etag = etag,
                    size = PreviewSize.MEDIUM,
                    mimeFallback = false,
                ),
            )
            .size(PreviewSize.MEDIUM.pixels)
            .allowHardware(false)
            .build()
        return (imageLoader.get().execute(request) as? SuccessResult)?.image?.toBitmap()
    }
}
