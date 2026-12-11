/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.wallpaper

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.nextcloud.android.common.ui.image.model.NextcloudPreviewRequest
import com.nextcloud.android.common.ui.image.model.PreviewSize
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.wallpaper.WallpaperRotationConfig
import com.nextcloud.photos.core.data.wallpaper.WallpaperRotationScheduler
import com.nextcloud.photos.core.data.wallpaper.WallpaperRotationStore
import com.nextcloud.photos.core.data.wallpaper.WallpaperTarget
import com.nextcloud.photos.core.domain.extras.WallpaperRotation
import com.nextcloud.photos.core.domain.widgets.WidgetPhotos
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.TimelineEntry
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.io.IOException
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Plans the daily wallpaper (SPEC §7.22): a periodic WorkManager job a few times a day (it changes the picture once the
 * day changed), and one at once when the rotation is started or changed. Nothing runs while it is off.
 */
@Singleton
class WorkManagerWallpaperScheduler @Inject constructor(@param:ApplicationContext private val context: Context) :
    WallpaperRotationScheduler {
    override fun changed() {
        val workManager = WorkManager.getInstance(context)
        workManager.enqueueUniqueWork(
            NOW,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<WallpaperWorker>().build(),
        )
        val periodic = PeriodicWorkRequestBuilder<WallpaperWorker>(CHECK_HOURS, TimeUnit.HOURS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_MINUTES, TimeUnit.MINUTES)
            .build()
        workManager.enqueueUniquePeriodicWork(DAILY, ExistingPeriodicWorkPolicy.KEEP, periodic)
    }

    /** The rotation was stopped: nothing more is planned (the worker cancels this itself when it finds it off). */
    fun cancel() {
        WorkManager.getInstance(context).cancelUniqueWork(DAILY)
    }

    private companion object {
        const val NOW = "wallpaper-now"
        const val DAILY = "wallpaper-daily"

        /** Checked every few hours, so the new day's picture comes soon after midnight without an exact alarm. */
        const val CHECK_HOURS = 4L
        const val BACKOFF_MINUTES = 30L
    }
}

/**
 * Sets the day's photo of the album as the wallpaper (SPEC §7.22): the album's still images (no videos, nothing
 * archived), at most [WallpaperRotation.LIMIT], each day the next of a shuffled order. The 2048 px preview (as iOS's
 * Lock Screen album) through the app's image cache. Stops when the rotation is off, its account is gone or the
 * album is gone.
 */
@HiltWorker
class WallpaperWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val store: WallpaperRotationStore,
    private val accounts: AccountRepository,
    private val albums: AlbumRepository,
    private val library: LibraryRepository,
    private val imageLoader: dagger.Lazy<ImageLoader>,
    private val scheduler: WorkManagerWallpaperScheduler,
    private val clock: Clock,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val config = store.current()
        val account = config?.let { accounts.accounts.first().find { it.id == config.account } }
        val today = clock.instant().atZone(ZoneId.systemDefault()).toLocalDate()
        return when {
            config == null || account == null -> {
                scheduler.cancel()
                Result.success()
            }

            config.lastDay == today.toEpochDay() -> Result.success()

            albums.album(account.id, config.albumId).first() == null -> {
                PhotosLog.i(TAG, "The wallpaper album is gone")
                store.stop()
                scheduler.cancel()
                Result.success()
            }

            else -> change(account, config, today)
        }
    }

    /** Sets the day's photo; tried again later when none can be loaded. */
    private suspend fun change(account: Account, config: WallpaperRotationConfig, today: LocalDate): Result {
        val photos = library.albumTimeline(account.id, config.albumId).first().filter(WidgetPhotos::isEligible)
        var picture: Bitmap? = null
        val photo = WallpaperRotation.candidates(photos, config.albumId, today).firstOrNull { entry ->
            picture = load(account, entry)
            picture != null
        }
        val loaded = picture
        return when {
            photos.isEmpty() -> Result.success()

            photo == null || loaded == null -> Result.retry()

            else -> try {
                set(loaded, config.target)
                store.shown(today.toEpochDay(), photo.fileId)
                Result.success()
            } catch (e: IOException) {
                PhotosLog.w(TAG, "The wallpaper could not be set", e)
                Result.retry()
            } catch (e: SecurityException) {
                PhotosLog.w(TAG, "The wallpaper may not be set", e)
                Result.failure()
            }
        }
    }

    private suspend fun load(account: Account, entry: TimelineEntry): Bitmap? {
        val request = ImageRequest.Builder(applicationContext)
            .data(
                NextcloudPreviewRequest(
                    accountKey = account.id.value,
                    serverUrl = account.serverUrl,
                    fileId = entry.fileId,
                    etag = entry.etag,
                    size = PreviewSize.LARGE,
                    mimeFallback = false,
                ),
            )
            .size(PreviewSize.LARGE.pixels)
            .allowHardware(false)
            .build()
        return (imageLoader.get().execute(request) as? SuccessResult)?.image?.toBitmap()
    }

    private fun set(bitmap: Bitmap, target: WallpaperTarget) {
        val manager = WallpaperManager.getInstance(applicationContext)
        val which = when (target) {
            WallpaperTarget.HOME -> WallpaperManager.FLAG_SYSTEM
            WallpaperTarget.LOCK -> WallpaperManager.FLAG_LOCK
            WallpaperTarget.BOTH -> WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK
        }
        manager.setBitmap(bitmap, null, true, which)
    }

    private companion object {
        const val TAG = "Wallpaper"
    }
}
