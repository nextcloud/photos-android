/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import androidx.work.WorkManager
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.library.LibrarySyncWorker
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.tv.channel.TvChannel
import com.nextcloud.photos.tv.channel.TvWatchNext
import com.nextcloud.photos.tv.images.TvCallFactories
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/** The TV app (SPEC §9): the same accounts, sync and image loading as the phone app, nothing of backup or upload. */
@HiltAndroidApp
class TvApplication :
    Application(),
    Configuration.Provider,
    SingletonImageLoader.Factory {

    @Inject
    lateinit var imageLoader: dagger.Lazy<ImageLoader>

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var accounts: AccountRepository

    @Inject
    lateinit var callFactories: TvCallFactories

    @Inject
    lateinit var channel: TvChannel

    @Inject
    lateinit var watchNext: TvWatchNext

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun newImageLoader(context: PlatformContext): ImageLoader = imageLoader.get()

    override fun onCreate() {
        super.onCreate()
        PhotosLog.init(File(filesDir, "logs"))
        PhotosLog.i("TvApp", "Started ${BuildConfig.VERSION_NAME} (${BuildConfig.FLAVOR})")
        // The library is synced as on the phone (SPEC §4.4), so the shelves follow the server.
        LibrarySyncWorker.schedule(WorkManager.getInstance(this))
        // A new app password or a removed account needs new HTTP clients for images.
        @OptIn(DelicateCoroutinesApi::class)
        GlobalScope.launch { accounts.accounts.collect { callFactories.forget() } }
        // The home screen's channel of the newest memories (SPEC §9).
        @OptIn(DelicateCoroutinesApi::class)
        channel.start(GlobalScope)
        // The Watch Next row's cards belong to the account shown (SPEC §9).
        @OptIn(DelicateCoroutinesApi::class)
        watchNext.start(GlobalScope)
    }
}
