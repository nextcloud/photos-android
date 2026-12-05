/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.images

import android.widget.ImageView
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import coil3.ImageLoader
import coil3.util.CoilUtils
import com.nextcloud.android.common.ui.image.compose.NextcloudPreviewImage
import com.nextcloud.android.common.ui.image.model.NextcloudPreviewRequest
import com.nextcloud.android.common.ui.image.model.PreviewCrop
import com.nextcloud.android.common.ui.image.model.PreviewSize
import com.nextcloud.android.common.ui.image.view.loadNextcloudPreview
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.feature.albums.AlbumCovers
import com.nextcloud.photos.feature.library.grid.TileImageLoader
import com.nextcloud.photos.feature.viewer.ViewerImage

/** Grid tiles: square previews in the bucket that fits the tile, BlurHash while loading (SPEC §5.4, §6.4). */
@Composable
fun rememberTileImageLoader(account: Account, imageLoader: ImageLoader): TileImageLoader =
    remember(account.id, account.serverUrl, imageLoader) {
        object : TileImageLoader {
            override fun load(view: ImageView, entry: TimelineEntry, sizePx: Int) {
                val request = NextcloudPreviewRequest(
                    accountKey = account.id.value,
                    serverUrl = account.serverUrl,
                    fileId = entry.fileId,
                    etag = entry.etag,
                    size = PreviewSize.forPixels(sizePx, PreviewCrop.SQUARE),
                    crop = PreviewCrop.SQUARE,
                    mimeFallback = true,
                )
                view.loadNextcloudPreview(request, imageLoader, blurHash = entry.blurHash)
            }

            override fun clear(view: ImageView) {
                CoilUtils.dispose(view)
                view.setImageDrawable(null)
            }
        }
    }

/** Album covers (AL-1): square previews sized for a card, BlurHash while loading. */
@Composable
fun rememberAlbumCovers(account: Account, imageLoader: ImageLoader): AlbumCovers =
    remember(account.id, account.serverUrl, imageLoader) {
        AlbumCovers { cover, modifier ->
            NextcloudPreviewImage(
                request = NextcloudPreviewRequest(
                    accountKey = account.id.value,
                    serverUrl = account.serverUrl,
                    fileId = cover.fileId,
                    etag = cover.etag,
                    size = PreviewSize.forPixels(COVER_PIXELS, PreviewCrop.SQUARE),
                    crop = PreviewCrop.SQUARE,
                    mimeFallback = true,
                ),
                contentDescription = null,
                blurHash = cover.blurHash,
                imageLoader = imageLoader,
                modifier = modifier,
            )
        }
    }

private const val COVER_PIXELS = 512

/**
 * Viewer photos, progressive (SPEC §5.4): BlurHash, then the 1024 preview, then the 4096 preview on top once zoomed.
 * Originals beyond 4096 come with the subsampled decoder.
 */
@Composable
fun rememberViewerImage(account: Account, imageLoader: ImageLoader): ViewerImage =
    remember(account.id, account.serverUrl, imageLoader) {
        ViewerImage { item, zoomed, modifier ->
            Box(modifier) {
                NextcloudPreviewImage(
                    request = item.request(account, PreviewSize.LARGE),
                    contentDescription = null,
                    blurHash = item.blurHash,
                    imageLoader = imageLoader,
                    modifier = Modifier.matchParentSize(),
                )
                if (zoomed) {
                    NextcloudPreviewImage(
                        request = item.request(account, PreviewSize.FULL),
                        contentDescription = null,
                        imageLoader = imageLoader,
                        modifier = Modifier.matchParentSize(),
                    )
                }
            }
        }
    }

private fun MediaItem.request(account: Account, size: PreviewSize) = NextcloudPreviewRequest(
    accountKey = account.id.value,
    serverUrl = account.serverUrl,
    fileId = fileId,
    etag = etag,
    size = size,
    mimeFallback = true,
)
