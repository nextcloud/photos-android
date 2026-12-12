/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.images

import android.content.Context
import coil3.ImageLoader
import com.nextcloud.android.common.ui.image.NextcloudAccountCallFactory
import com.nextcloud.android.common.ui.image.coil.NextcloudImageLoader
import com.nextcloud.android.common.ui.image.coil.NextcloudImageLoader.addNextcloudComponents
import com.nextcloud.photos.BuildConfig
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.media.AccountHttp
import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.data.storage.PreviewCache
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.isDemo
import com.nextcloud.photos.core.network.PublicAlbumService
import com.nextcloud.photos.demo.DemoPreviews
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The HTTP transport of each account for Coil (SPEC §5.4): Basic auth for own logins, the Files app for SSO accounts.
 * Clients are kept per account; [forget] drops them when accounts change (new app password, removed account).
 */
@Singleton
class AccountCallFactories @Inject constructor(
    private val accounts: AccountRepository,
    private val http: AccountHttp,
) : NextcloudAccountCallFactory {
    private val clients = ConcurrentHashMap<String, OkHttpClient>()

    // Coil calls this on its own IO threads, so a short blocking lookup is fine.
    override fun callFactory(accountKey: String): Call.Factory = clients.getOrPut(accountKey) {
        runBlocking {
            accounts.get(AccountId(accountKey))?.let { account ->
                // The benchmarks' synthetic library draws its previews on the device (SPEC §13).
                if (BuildConfig.DEMO_MODE && account.isDemo) DemoPreviews.client else http.client(account)
            }
        } ?: NO_ACCOUNT
    }

    fun forget() = clients.clear()

    private companion object {
        /** A removed account: requests fail instead of going out without credentials. */
        val NO_ACCOUNT: OkHttpClient = OkHttpClient.Builder()
            .addInterceptor { throw java.io.IOException("Account no longer exists") }
            .build()
    }
}

@Module
@InstallIn(SingletonComponent::class)
object ImageModule {
    /** Previews, avatars and BlurHash placeholders (SPEC §5.4). */
    @Provides
    @Singleton
    fun imageLoader(
        @ApplicationContext context: Context,
        callFactories: AccountCallFactories,
        previews: ResizableDiskCache,
        publicAlbums: PublicAlbumService,
    ): ImageLoader = NextcloudImageLoader.create(context, callFactories, File(context.cacheDir, PREVIEW_CACHE)) {
        diskCache { previews }
        // "Tap → viewer shows the preview" for the benchmarks and Perfetto traces (SPEC §13).
        eventListener(ViewerOpenTrace.listener)
        // The registry is built anew here: the Nextcloud components again, and the device's thumbnails (§7.18.7).
        components {
            addNextcloudComponents(callFactories)
            add(DeviceThumbnailFetcher.Factory(context))
            add(DeviceThumbnailFetcher.Key)
            add(TrashPreviewFetcher.Factory(callFactories))
            add(TrashPreviewFetcher.Key)
            add(PublicPreviewFetcher.Factory(publicAlbums))
            add(PublicPreviewFetcher.Key)
        }
    }

    /** The preview cache with the limit of Settings › Storage (default 2 GB, SPEC §5.4). */
    @Provides
    @Singleton
    fun previewDiskCache(@ApplicationContext context: Context, settings: SettingsRepository): ResizableDiskCache {
        // Read once when the first image loads; later changes resize it (PhotosApplication).
        val limit = runBlocking { settings.settings.first().previewCacheLimit }
        return ResizableDiskCache(File(context.cacheDir, PREVIEW_CACHE).toOkioPath(), limit)
    }

    private const val PREVIEW_CACHE = "previews"
}

@Module
@InstallIn(SingletonComponent::class)
abstract class PreviewCacheModule {
    @Binds
    abstract fun previewCache(impl: CoilPreviewCache): PreviewCache
}
