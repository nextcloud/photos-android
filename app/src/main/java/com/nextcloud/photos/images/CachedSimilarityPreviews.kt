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
import coil3.ImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.Options
import com.nextcloud.android.common.ui.image.coil.NextcloudPreviewKeyer
import com.nextcloud.android.common.ui.image.model.NextcloudPreviewRequest
import com.nextcloud.android.common.ui.image.model.PreviewSize
import com.nextcloud.photos.core.data.cleanup.SimilarityPreviews
import com.nextcloud.photos.core.data.labels.LabelPreviews
import com.nextcloud.photos.core.domain.cleanup.GreyPicture
import com.nextcloud.photos.core.domain.widgets.WidgetBitmaps
import com.nextcloud.photos.core.model.Account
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
 * The previews "Similar shots" measures (SPEC §7.15) and the on-device recognition looks at (SR-7): read from the
 * image loader's disk cache under android-common's keys, the bucket that fits first (256 px for the hashes, 1024 px
 * for the best shot). When asked to, a preview that is not cached is loaded through the image loader (the grid's
 * preview endpoint) into that cache first. Nothing is sent anywhere but the preview request. The recognition only
 * takes what is cached, the larger bucket first.
 */
@Singleton
class CachedSimilarityPreviews @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val diskCache: dagger.Lazy<ResizableDiskCache>,
    private val imageLoader: dagger.Lazy<ImageLoader>,
) : SimilarityPreviews,
    LabelPreviews {
    private val keyer = NextcloudPreviewKeyer()
    private val options by lazy { Options(context) }

    override suspend fun grey(
        account: Account,
        fileId: Long,
        etag: String,
        longEdge: Int,
        fetch: Boolean,
    ): GreyPicture? {
        val sizes = buckets(longEdge)
        cached(account, fileId, etag, sizes, longEdge)?.let { return it }
        if (!fetch) return null
        val request = ImageRequest.Builder(context)
            .data(NextcloudPreviewRequest(account.id.value, account.serverUrl, fileId, etag, sizes.first()))
            .memoryCachePolicy(CachePolicy.DISABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .build()
        imageLoader.get().execute(request)
        return cached(account, fileId, etag, sizes, longEdge)
    }

    override suspend fun cached(account: Account, fileId: Long, etag: String): Bitmap? =
        cachedBitmap(account, fileId, etag, listOf(PreviewSize.LARGE, PreviewSize.MEDIUM), PreviewSize.LARGE.pixels)

    /** The bucket asked for first, then larger ones; the 256 px tiles are too small for the best shot. */
    private fun buckets(longEdge: Int): List<PreviewSize> = if (longEdge <= PreviewSize.MEDIUM.pixels) {
        listOf(PreviewSize.MEDIUM, PreviewSize.LARGE, PreviewSize.FULL)
    } else {
        listOf(PreviewSize.LARGE, PreviewSize.FULL)
    }

    private suspend fun cached(
        account: Account,
        fileId: Long,
        etag: String,
        sizes: List<PreviewSize>,
        longEdge: Int,
    ): GreyPicture? = cachedBitmap(account, fileId, etag, sizes, longEdge)?.let { bitmap ->
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        GreyPicture.fromArgb(bitmap.width, bitmap.height, pixels).also { bitmap.recycle() }
    }

    /** The first of [sizes] in the disk cache, decoded to at most [longEdge] pixels. */
    private suspend fun cachedBitmap(
        account: Account,
        fileId: Long,
        etag: String,
        sizes: List<PreviewSize>,
        longEdge: Int,
    ): Bitmap? = withContext(Dispatchers.IO) {
        sizes.firstNotNullOfOrNull { size ->
            val key = keyer.key(
                NextcloudPreviewRequest(account.id.value, account.serverUrl, fileId, etag, size),
                options,
            )
            diskCache.get().openSnapshot(key)?.use { snapshot -> decode(snapshot.data.toFile(), longEdge) }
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
                inPreferredConfig = Bitmap.Config.ARGB_8888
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
abstract class SimilarityPreviewsModule {
    @Binds
    abstract fun similarityPreviews(impl: CachedSimilarityPreviews): SimilarityPreviews

    @Binds
    abstract fun labelPreviews(impl: CachedSimilarityPreviews): LabelPreviews
}
