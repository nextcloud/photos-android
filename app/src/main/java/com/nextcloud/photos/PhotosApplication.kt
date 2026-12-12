/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import androidx.work.WorkManager
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.nextcloud.photos.core.backup.BackupCoordinator
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.applock.AppLock
import com.nextcloud.photos.core.data.labels.ContentLabeling
import com.nextcloud.photos.core.data.library.LibrarySyncWorker
import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.editing.EditMasks
import com.nextcloud.photos.core.editing.MaskSegmenter
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.notifications.PushCoordinator
import com.nextcloud.photos.core.notifications.albums.SharedAlbumActivityScheduler
import com.nextcloud.photos.core.notifications.daily.PhotoOfTheDayScheduler
import com.nextcloud.photos.core.notifications.onthisday.OnThisDayReminderScheduler
import com.nextcloud.photos.images.AccountCallFactories
import com.nextcloud.photos.images.ResizableDiskCache
import com.nextcloud.photos.shortcuts.SystemSurfaces
import com.nextcloud.photos.watch.WatchUpdates
import com.nextcloud.photos.widgets.WidgetUpdates
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

@HiltAndroidApp
class PhotosApplication :
    Application(),
    Configuration.Provider,
    SingletonImageLoader.Factory {

    @Inject
    lateinit var imageLoader: dagger.Lazy<ImageLoader>

    @Inject
    lateinit var accounts: AccountRepository

    @Inject
    lateinit var callFactories: AccountCallFactories

    @Inject
    lateinit var settings: SettingsRepository

    @Inject
    lateinit var previewCache: dagger.Lazy<ResizableDiskCache>

    @Inject
    lateinit var backup: BackupCoordinator

    @Inject
    lateinit var appLock: AppLock

    @Inject
    lateinit var widgets: WidgetUpdates

    @Inject
    lateinit var watch: WatchUpdates

    @Inject
    lateinit var push: PushCoordinator

    @Inject
    lateinit var photoOfTheDay: PhotoOfTheDayScheduler

    @Inject
    lateinit var onThisDayReminder: OnThisDayReminderScheduler

    @Inject
    lateinit var sharedAlbumActivity: SharedAlbumActivityScheduler

    @Inject
    lateinit var systemSurfaces: SystemSurfaces

    @Inject
    lateinit var maskSegmenter: MaskSegmenter

    @Inject
    lateinit var contentLabeling: ContentLabeling

    /** Coil's app-wide loader is the one with the Nextcloud components (android-common). */
    override fun newImageLoader(context: PlatformContext): ImageLoader = imageLoader.get()

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        PhotosLog.init(File(filesDir, "logs"))
        PhotosLog.i("App", "Started ${BuildConfig.VERSION_NAME} (${BuildConfig.FLAVOR})")
        LibrarySyncWorker.schedule(WorkManager.getInstance(this))
        // The editor's subject and people masks (SPEC §7.16): ML Kit in Google Play builds, none in F-Droid ones.
        EditMasks.segmenter = maskSegmenter
        // Backup passes and runs (SPEC §7.18.3, §7.18.5); nothing is scheduled while the engine is off
        // (BackupEngine.AVAILABLE, or the developer switch of debuggable builds).
        @OptIn(DelicateCoroutinesApi::class)
        backup.start(GlobalScope)
        // App lock (SPEC §7.25): locks the screens only; backup, uploads and sync go on.
        @OptIn(DelicateCoroutinesApi::class)
        appLock.start(this, GlobalScope)
        // Home screen widgets (SPEC §7.22): their refresh, and drawn anew when app lock or the accounts change.
        @OptIn(DelicateCoroutinesApi::class)
        widgets.start(GlobalScope)
        // The Wear OS app's digest (SPEC §10; gplay and qa only, nothing happens without a watch).
        @OptIn(DelicateCoroutinesApi::class)
        watch.start(GlobalScope)
        // Launcher shortcuts and the system's search (SPEC §7.23), hidden while app lock is on.
        @OptIn(DelicateCoroutinesApi::class)
        systemSurfaces.start(GlobalScope)
        // On-device labels and text for search (SR-7): runs while charging and idle, only after the user turned it on.
        @OptIn(DelicateCoroutinesApi::class)
        contentLabeling.start(GlobalScope)
        // Notification channels and push registration of every account (SPEC §7.21).
        @OptIn(DelicateCoroutinesApi::class)
        push.start(GlobalScope)
        // The photo of the day (SPEC §8): planned when it is on and nothing is waiting.
        @OptIn(DelicateCoroutinesApi::class)
        GlobalScope.launch { photoOfTheDay.ensureScheduled() }
        // The app's own On this day notification (ME-1), where the server sends none and the user turned it on.
        @OptIn(DelicateCoroutinesApi::class)
        GlobalScope.launch { onThisDayReminder.ensureScheduled() }
        // New photos in shared albums (SH-9), looked for every 15 minutes.
        sharedAlbumActivity.ensureScheduled()
        // New app passwords and removed accounts need new HTTP clients for images.
        @OptIn(DelicateCoroutinesApi::class)
        GlobalScope.launch { accounts.accounts.collect { callFactories.forget() } }
        // A new preview cache limit (Settings › Storage) applies at once (SPEC §5.4).
        @OptIn(DelicateCoroutinesApi::class)
        GlobalScope.launch(Dispatchers.IO) {
            settings.settings.map { it.previewCacheLimit }.distinctUntilChanged().drop(1).collect {
                previewCache.get().resize(it)
            }
        }
    }
}
