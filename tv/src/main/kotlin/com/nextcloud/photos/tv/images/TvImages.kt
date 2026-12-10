/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.images

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import coil3.ImageLoader
import com.nextcloud.android.common.ui.image.NextcloudAccountCallFactory
import com.nextcloud.android.common.ui.image.coil.NextcloudImageLoader
import com.nextcloud.android.common.ui.image.compose.NextcloudPreviewImage
import com.nextcloud.android.common.ui.image.model.NextcloudPreviewRequest
import com.nextcloud.android.common.ui.image.model.PreviewCrop
import com.nextcloud.android.common.ui.image.model.PreviewSize
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.media.AccountHttp
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** The HTTP transport of each account for the previews (SPEC §5.4), as in the phone app. */
@Singleton
class TvCallFactories @Inject constructor(private val accounts: AccountRepository, private val http: AccountHttp) :
    NextcloudAccountCallFactory {
    private val clients = ConcurrentHashMap<String, OkHttpClient>()

    // Coil calls this on its own IO threads, so a short blocking lookup is fine.
    override fun callFactory(accountKey: String): Call.Factory = clients.getOrPut(accountKey) {
        runBlocking { accounts.get(AccountId(accountKey))?.let { http.client(it) } } ?: NO_ACCOUNT
    }

    fun forget() = clients.clear()

    private companion object {
        val NO_ACCOUNT: OkHttpClient = OkHttpClient.Builder()
            .addInterceptor { throw IOException("Account no longer exists") }
            .build()
    }
}

@Module
@InstallIn(SingletonComponent::class)
object TvImageModule {
    @Provides
    @Singleton
    fun imageLoader(@ApplicationContext context: Context, callFactories: TvCallFactories): ImageLoader =
        NextcloudImageLoader.create(context, callFactories, File(context.cacheDir, PREVIEW_CACHE))

    private const val PREVIEW_CACHE = "previews"
}

/** A photo of the account's library on the TV: a server preview, or a stand-in in tests and previews. */
fun interface TvImages {
    @Composable
    fun Preview(fileId: Long, etag: String, blurHash: String?, pixels: Int, scale: ContentScale, modifier: Modifier)
}

/** Previews from the server through the app's image loader (cached on the TV). */
fun accountImages(account: Account, imageLoader: ImageLoader) =
    TvImages { fileId, etag, blurHash, pixels, scale, modifier ->
        NextcloudPreviewImage(
            request = NextcloudPreviewRequest(
                accountKey = account.id.value,
                serverUrl = account.serverUrl,
                fileId = fileId,
                etag = etag,
                size = PreviewSize.forPixels(pixels, PreviewCrop.NONE),
                mimeFallback = true,
            ),
            contentDescription = null,
            blurHash = blurHash,
            contentScale = scale,
            imageLoader = imageLoader,
            modifier = modifier,
        )
    }

/** The images of the screens below; a grey box until an account's are provided. */
val LocalTvImages = staticCompositionLocalOf {
    TvImages { _, _, _, _, _, modifier -> Box(modifier.background(Color.DarkGray)) }
}
