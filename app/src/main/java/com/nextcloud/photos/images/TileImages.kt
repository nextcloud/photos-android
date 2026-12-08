/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.images

import android.widget.ImageView
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.util.CoilUtils
import com.nextcloud.android.common.ui.image.compose.NextcloudAvatar
import com.nextcloud.android.common.ui.image.compose.NextcloudPreviewImage
import com.nextcloud.android.common.ui.image.model.AvatarSize
import com.nextcloud.android.common.ui.image.model.NextcloudAvatarRequest
import com.nextcloud.android.common.ui.image.model.NextcloudPreviewRequest
import com.nextcloud.android.common.ui.image.model.PreviewCrop
import com.nextcloud.android.common.ui.image.model.PreviewSize
import com.nextcloud.android.common.ui.image.view.loadNextcloudPreview
import com.nextcloud.android.common.ui.map.NextcloudStaticMap
import com.nextcloud.photos.R
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AlbumCover
import com.nextcloud.photos.core.model.DeviceMediaIds
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.feature.albums.AlbumCovers
import com.nextcloud.photos.feature.discover.folders.FolderImages
import com.nextcloud.photos.feature.discover.memories.MemoryCovers
import com.nextcloud.photos.feature.discover.people.PersonCovers
import com.nextcloud.photos.feature.discover.places.PlaceCovers
import com.nextcloud.photos.feature.library.grid.LazyGridTiles
import com.nextcloud.photos.feature.library.grid.TileImageLoader
import com.nextcloud.photos.feature.viewer.LocationMap
import com.nextcloud.photos.feature.viewer.ViewerImage
import java.io.File

/** Grid tiles: square previews in the bucket that fits the tile, BlurHash while loading (SPEC §5.4, §6.4). */
@Composable
fun rememberTileImageLoader(account: Account, imageLoader: ImageLoader): TileImageLoader =
    remember(account.id, account.serverUrl, imageLoader) {
        object : TileImageLoader {
            override fun load(view: ImageView, entry: TimelineEntry, sizePx: Int) {
                // A device photo that is not backed up yet (SPEC §7.18.7): MediaStore's thumbnail.
                val device = DeviceMediaIds.mediaStoreId(entry.fileId)
                if (device != null) {
                    view.loadDeviceThumbnail(
                        DeviceThumbnailRequest(device, entry.kind == MediaKind.VIDEO, sizePx),
                        imageLoader,
                    )
                    return
                }
                view.loadNextcloudPreview(tileRequest(account, entry, sizePx), imageLoader, blurHash = entry.blurHash)
            }

            override fun clear(view: ImageView) {
                CoilUtils.dispose(view)
                view.setImageDrawable(null)
            }
        }
    }

/**
 * Album covers (AL-1): square previews sized for a card, BlurHash while loading; and the avatars of the people an album
 * is shared with or by (SH-1, SH-3).
 */
@Composable
fun rememberAlbumCovers(account: Account, imageLoader: ImageLoader): AlbumCovers =
    remember(account.id, account.serverUrl, imageLoader) { AccountAlbumCovers(account, imageLoader) }

private class AccountAlbumCovers(private val account: Account, private val imageLoader: ImageLoader) : AlbumCovers {
    @Composable
    override fun Cover(cover: AlbumCover, modifier: Modifier) {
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

    @Composable
    override fun Avatar(userId: String, displayName: String, modifier: Modifier) {
        NextcloudAvatar(
            request = NextcloudAvatarRequest(account.id.value, account.serverUrl, userId, AvatarSize.SMALL),
            displayName = displayName,
            contentDescription = null,
            modifier = modifier,
            imageLoader = imageLoader,
        )
    }
}

/** The photos of folder mosaics (FS-1, FS-2): square previews of the grid's size. */
@Composable
fun rememberFolderImages(account: Account, imageLoader: ImageLoader): FolderImages =
    remember(account.id, account.serverUrl, imageLoader) {
        FolderImages { preview, modifier ->
            NextcloudPreviewImage(
                request = NextcloudPreviewRequest(
                    accountKey = account.id.value,
                    serverUrl = account.serverUrl,
                    fileId = preview.fileId,
                    etag = preview.etag,
                    size = PreviewSize.forPixels(MOSAIC_PIXELS, PreviewCrop.SQUARE),
                    crop = PreviewCrop.SQUARE,
                    mimeFallback = true,
                ),
                contentDescription = null,
                imageLoader = imageLoader,
                modifier = modifier,
            )
        }
    }

/** The same tiles for the experimental Compose grid of the benchmark builds (SPEC §13). */
@Composable
fun rememberLazyGridTiles(account: Account, imageLoader: ImageLoader): LazyGridTiles =
    remember(account.id, account.serverUrl, imageLoader) {
        LazyGridTiles { entry, sizePx, modifier ->
            NextcloudPreviewImage(
                request = tileRequest(account, entry, sizePx),
                contentDescription = null,
                blurHash = entry.blurHash,
                imageLoader = imageLoader,
                modifier = modifier,
            )
        }
    }

/** Memory cards and the memory's header (SPEC §7.12): the cover cropped to the card, BlurHash first. */
@Composable
fun rememberMemoryCovers(account: Account, imageLoader: ImageLoader): MemoryCovers =
    remember(account.id, account.serverUrl, imageLoader) {
        MemoryCovers { memory, _, modifier ->
            NextcloudPreviewImage(
                request = NextcloudPreviewRequest(
                    accountKey = account.id.value,
                    serverUrl = account.serverUrl,
                    fileId = memory.cover,
                    etag = memory.coverEtag,
                    size = PreviewSize.LARGE,
                    mimeFallback = true,
                ),
                contentDescription = null,
                blurHash = memory.coverBlurHash,
                contentScale = ContentScale.Crop,
                imageLoader = imageLoader,
                modifier = modifier,
            )
        }
    }

/** Place cards and map markers (SPEC §7.8): square previews sized for a card, BlurHash while loading. */
@Composable
fun rememberPlaceCovers(account: Account, imageLoader: ImageLoader): PlaceCovers =
    remember(account.id, account.serverUrl, imageLoader) {
        PlaceCovers { fileId, etag, blurHash, modifier ->
            NextcloudPreviewImage(
                request = NextcloudPreviewRequest(
                    accountKey = account.id.value,
                    serverUrl = account.serverUrl,
                    fileId = fileId,
                    etag = etag,
                    size = PreviewSize.forPixels(MOSAIC_PIXELS, PreviewCrop.SQUARE),
                    crop = PreviewCrop.SQUARE,
                    mimeFallback = true,
                ),
                contentDescription = null,
                blurHash = blurHash,
                contentScale = ContentScale.Crop,
                imageLoader = imageLoader,
                modifier = modifier,
            )
        }
    }

/**
 * The info pane's map (SPEC §7.4): android-common's map that does not move, with a pin at the photo's location; a tap
 * calls [onOpen] (the map there, MP-2).
 */
fun locationMap(onOpen: (latitude: Double, longitude: Double) -> Unit) = LocationMap { latitude, longitude, modifier ->
    val label = stringResource(R.string.info_location_map)
    Box(modifier) {
        NextcloudStaticMap(latitude, longitude, Modifier.fillMaxSize())
        // Over the map, which takes no input: the whole map is the button.
        Box(
            Modifier.matchParentSize().clickable(onClickLabel = label, role = Role.Button) {
                onOpen(latitude, longitude)
            }
                .semantics { contentDescription = label },
        )
    }
}

/**
 * People's face covers (PE-2): the whole photo at 1024 px (drawn to the bounds [FaceCover] gives, so that the face
 * fills the circle), or a square preview while the photo's size is not known.
 */
@Composable
fun rememberPersonCovers(account: Account, imageLoader: ImageLoader): PersonCovers =
    remember(account.id, account.serverUrl, imageLoader) {
        PersonCovers { cover, whole, modifier ->
            val crop = if (whole) PreviewCrop.NONE else PreviewCrop.SQUARE
            NextcloudPreviewImage(
                request = NextcloudPreviewRequest(
                    accountKey = account.id.value,
                    serverUrl = account.serverUrl,
                    fileId = cover.fileId,
                    etag = cover.etag,
                    size = if (whole) PreviewSize.LARGE else PreviewSize.forPixels(COVER_PIXELS, crop),
                    crop = crop,
                    mimeFallback = true,
                ),
                contentDescription = null,
                contentScale = if (whole) ContentScale.FillBounds else ContentScale.Crop,
                imageLoader = imageLoader,
                modifier = modifier,
            )
        }
    }

private const val COVER_PIXELS = 512
private const val MOSAIC_PIXELS = 256

/** A square preview in the bucket that fits the tile. */
private fun tileRequest(account: Account, entry: TimelineEntry, sizePx: Int) = NextcloudPreviewRequest(
    accountKey = account.id.value,
    serverUrl = account.serverUrl,
    fileId = entry.fileId,
    etag = entry.etag,
    size = PreviewSize.forPixels(sizePx, PreviewCrop.SQUARE),
    crop = PreviewCrop.SQUARE,
    mimeFallback = true,
)

/**
 * Viewer photos, progressive (SPEC §5.4): BlurHash, then the 1024 preview, then the 4096 preview on top once zoomed.
 * Originals beyond 4096 come with the subsampled decoder. A copy kept offline (SPEC §7.19) is drawn over the 1024
 * preview, at the screen's size and, once zoomed, at up to 4096 px, instead of the server's 4096 preview.
 */
@Composable
fun rememberViewerImage(account: Account, imageLoader: ImageLoader): ViewerImage =
    remember(account.id, account.serverUrl, imageLoader) {
        ViewerImage { item, zoomed, local, modifier ->
            Box(modifier) {
                NextcloudPreviewImage(
                    request = item.request(account, PreviewSize.LARGE),
                    contentDescription = null,
                    blurHash = item.blurHash,
                    imageLoader = imageLoader,
                    modifier = Modifier.matchParentSize(),
                )
                if (local != null) {
                    LocalImage(local, zoomed = false, imageLoader)
                    if (zoomed) LocalImage(local, zoomed = true, imageLoader)
                } else if (zoomed) {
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

/** A file on the device: decoded for the screen, or at most as large as the 4096 preview when [zoomed]. */
@Composable
private fun BoxScope.LocalImage(file: File, zoomed: Boolean, imageLoader: ImageLoader) {
    val context = LocalPlatformContext.current
    val request = remember(file, zoomed) {
        ImageRequest.Builder(context)
            .data(file)
            .apply { if (zoomed) size(PreviewSize.FULL.pixels) }
            .build()
    }
    // Tagged once drawn, so the emulator test sees the photo came from the device.
    var loaded by remember(file) { mutableStateOf(false) }
    AsyncImage(
        model = request,
        contentDescription = null,
        imageLoader = imageLoader,
        contentScale = ContentScale.Fit,
        onSuccess = { loaded = true },
        modifier = Modifier.matchParentSize().then(if (loaded) Modifier.testTag(LOCAL_IMAGE_TAG) else Modifier),
    )
}

/** Test tag of a viewer photo drawn from a copy kept offline (emulator test, SPEC §7.19). */
const val LOCAL_IMAGE_TAG = "viewer-offline-image"

private fun MediaItem.request(account: Account, size: PreviewSize) = NextcloudPreviewRequest(
    accountKey = account.id.value,
    serverUrl = account.serverUrl,
    fileId = fileId,
    etag = etag,
    size = size,
    mimeFallback = true,
)
