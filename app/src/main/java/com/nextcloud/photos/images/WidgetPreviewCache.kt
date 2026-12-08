/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.images

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.scale
import coil3.request.Options
import com.nextcloud.android.common.ui.image.coil.NextcloudPreviewKeyer
import com.nextcloud.android.common.ui.image.model.NextcloudPreviewRequest
import com.nextcloud.android.common.ui.image.model.PreviewSize
import com.nextcloud.photos.core.domain.widgets.WidgetBitmaps
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.widgets.WidgetPreviews
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The widgets' previews (SPEC §7.22): read straight from the image loader's disk cache under android-common's keys,
 * never from the network. The viewer's 1024 preview first, else the zoomed 4096 one, else the grid's 256 tile.
 */
@Singleton
class CachedWidgetPreviews @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val diskCache: dagger.Lazy<ResizableDiskCache>,
) : WidgetPreviews {
    private val keyer = NextcloudPreviewKeyer()
    private val options by lazy { Options(context) }

    override fun has(account: Account, fileId: Long, etag: String): Boolean =
        keys(account, fileId, etag, WidgetBitmaps.MAX_EDGE).any { key ->
            diskCache.get().openSnapshot(key)?.use { true } ?: false
        }

    override suspend fun load(account: Account, fileId: Long, etag: String, maxEdge: Int): Bitmap? =
        withContext(Dispatchers.IO) {
            keys(account, fileId, etag, maxEdge).firstNotNullOfOrNull { key ->
                diskCache.get().openSnapshot(key)?.use { snapshot -> decode(snapshot.data.toFile(), maxEdge) }
            }
        }

    private fun keys(account: Account, fileId: Long, etag: String, maxEdge: Int): List<String> {
        val sizes = if (maxEdge <= PreviewSize.MEDIUM.pixels) {
            listOf(PreviewSize.MEDIUM, PreviewSize.LARGE, PreviewSize.FULL)
        } else {
            listOf(PreviewSize.LARGE, PreviewSize.FULL, PreviewSize.MEDIUM)
        }
        return sizes.map { size ->
            keyer.key(NextcloudPreviewRequest(account.id.value, account.serverUrl, fileId, etag, size), options)
        }
    }

    /** Decodes [file] to at most [maxEdge] pixels on its longest edge: shrunk while decoding, then scaled. */
    private fun decode(file: File, maxEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val decoded = BitmapFactory.decodeFile(
            file.path,
            BitmapFactory.Options().apply {
                inSampleSize = WidgetBitmaps.sampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
            },
        ) ?: return null
        val longest = max(decoded.width, decoded.height)
        if (longest <= maxEdge) return decoded
        val factor = maxEdge.toFloat() / longest
        return decoded.scale((decoded.width * factor).roundToInt(), (decoded.height * factor).roundToInt())
            .also { if (it !== decoded) decoded.recycle() }
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class WidgetPreviewsModule {
    @Binds
    abstract fun widgetPreviews(impl: CachedWidgetPreviews): WidgetPreviews
}
