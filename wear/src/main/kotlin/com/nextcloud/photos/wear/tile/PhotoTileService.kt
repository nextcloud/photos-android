/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.wear.tile

import android.graphics.Bitmap
import androidx.concurrent.futures.SuspendToFutureAdapter
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import com.nextcloud.photos.wear.DigestStore
import com.nextcloud.photos.wear.WatchContent
import kotlinx.coroutines.Dispatchers
import java.io.ByteArrayOutputStream
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * The "Photo of the day" tile (SPEC §10, as iOS's watch complication): the photo of the day filling the tile, "3 years
 * ago" or "Photo of the day" and the place on it; a lock while app lock is on; a tap opens the app. Drawn anew when a
 * digest arrives and after midnight.
 */
class PhotoTileService : TileService() {
    private val clock: Clock = Clock.systemDefaultZone()

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> =
        SuspendToFutureAdapter.launchFuture(Dispatchers.IO) {
            val content = content()
            val now = ZonedDateTime.now(clock)
            TileBuilders.Tile.Builder()
                .setResourcesVersion(resourcesVersion(content))
                .setTileTimeline(
                    TimelineBuilders.Timeline.fromLayoutElement(
                        PhotoTileLayout.layout(this@PhotoTileService, content),
                    ),
                )
                // The photo of the day changes at midnight.
                .setFreshnessIntervalMillis(
                    Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay(now.zone)).toMillis(),
                )
                .build()
        }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest,
    ): ListenableFuture<ResourceBuilders.Resources> = SuspendToFutureAdapter.launchFuture(Dispatchers.IO) {
        val content = content()
        val builder = ResourceBuilders.Resources.Builder().setVersion(resourcesVersion(content))
        if (content is WatchContent.Photo) {
            DigestStore.get(this@PhotoTileService).bitmap(content.photo.file, PhotoTileLayout.PHOTO_PIXELS)
                ?.let { builder.addIdToImageMapping(PhotoTileLayout.PHOTO_ID, image(it)) }
        }
        builder.build()
    }

    private fun content(): WatchContent {
        val store = DigestStore.get(this)
        store.reload()
        return WatchContent.of(store.digest.value, LocalDate.now(clock), clock.zone, resources)
    }

    private fun resourcesVersion(content: WatchContent) = (content as? WatchContent.Photo)?.photo?.file ?: NO_PHOTO

    private fun image(bitmap: Bitmap): ResourceBuilders.ImageResource {
        val jpeg = ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            out.toByteArray()
        }
        return ResourceBuilders.ImageResource.Builder()
            .setInlineResource(
                ResourceBuilders.InlineImageResource.Builder()
                    .setData(jpeg)
                    .setWidthPx(bitmap.width)
                    .setHeightPx(bitmap.height)
                    .setFormat(ResourceBuilders.IMAGE_FORMAT_UNDEFINED)
                    .build(),
            )
            .build()
    }

    private companion object {
        const val NO_PHOTO = "none"
        const val JPEG_QUALITY = 85
    }
}
