/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.images

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import com.nextcloud.android.common.ui.image.NextcloudAccountCallFactory
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.TrashedItem
import com.nextcloud.photos.core.network.trashPreviewPath
import com.nextcloud.photos.feature.library.trash.TrashPreviews
import okhttp3.Request
import okio.Buffer
import okio.FileSystem
import java.io.IOException

/**
 * A preview of a file in the trash bin (SPEC §7.14): `/index.php/apps/files_trashbin/preview`, which the core and
 * Photos preview routes do not serve for trashed files. Kept in Coil's memory cache only: a trashed file is gone
 * after a restore or delete, and its file id comes back with a restore.
 */
data class TrashPreviewRequest(val accountKey: String, val url: String)

/** Loads [TrashPreviewRequest]s with the account's HTTP client (Basic auth or the Files app for SSO). */
class TrashPreviewFetcher(
    private val callFactories: NextcloudAccountCallFactory,
    private val request: TrashPreviewRequest,
) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val call = callFactories.callFactory(request.accountKey).newCall(Request.Builder().url(request.url).build())
        val buffer = call.execute().use { response ->
            if (!response.isSuccessful) throw IOException("Trash preview: HTTP ${response.code}")
            Buffer().apply { writeAll(response.body.source()) }
        }
        return SourceFetchResult(
            source = ImageSource(buffer, FileSystem.SYSTEM),
            mimeType = null,
            dataSource = DataSource.NETWORK,
        )
    }

    class Factory(private val callFactories: NextcloudAccountCallFactory) : Fetcher.Factory<TrashPreviewRequest> {
        override fun create(data: TrashPreviewRequest, options: Options, imageLoader: ImageLoader): Fetcher =
            TrashPreviewFetcher(callFactories, data)
    }

    object Key : Keyer<TrashPreviewRequest> {
        override fun key(data: TrashPreviewRequest, options: Options): String = "trash:${data.accountKey}:${data.url}"
    }
}

/** Square previews of trashed photos and videos for the Recently deleted grid. */
@Composable
fun rememberTrashPreviews(account: Account, imageLoader: ImageLoader) =
    remember(account.id, account.serverUrl, imageLoader) {
        TrashPreviews { item: TrashedItem, modifier ->
            val context = LocalContext.current
            val request = remember(item.fileId) {
                ImageRequest.Builder(context)
                    .data(
                        TrashPreviewRequest(
                            account.id.value,
                            account.serverUrl + trashPreviewPath(item.fileId, PREVIEW_PIXELS),
                        ),
                    )
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                imageLoader = imageLoader,
                contentScale = ContentScale.Crop,
                modifier = modifier,
            )
        }
    }

private const val PREVIEW_PIXELS = 512
