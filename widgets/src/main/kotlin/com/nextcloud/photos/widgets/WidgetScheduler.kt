/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.widgets

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.updateAll
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.nextcloud.photos.core.domain.widgets.WidgetRefresh
import com.nextcloud.photos.core.logging.PhotosLog
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps the widgets current (SPEC §7.22): a periodic WorkManager job draws the photo widgets anew, as often as the
 * shortest interval of the frames on the home screen asks for (WorkManager's 15 minutes at least, an hour at most, so
 * On this day follows the day); without photo widgets nothing is scheduled.
 */
@Singleton
class WidgetScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val configs: WidgetConfigStore,
) {
    private val photoWidgets = mapOf<Class<out PhotoWidgetReceiver>, PhotoWidget>(
        PhotoFrameWidgetReceiver::class.java to PhotoFrameWidget(),
        OnThisDayWidgetReceiver::class.java to OnThisDayWidget(),
        AlbumWidgetReceiver::class.java to AlbumWidget(),
    )

    /** The photo widgets on the home screen: app widget id to kind. */
    fun placed(): Map<Int, WidgetKind> {
        val manager = AppWidgetManager.getInstance(context) ?: return emptyMap()
        return photoWidgets.flatMap { (receiver, widget) ->
            manager.getAppWidgetIds(ComponentName(context, receiver)).map { it to widget.kind }
        }.toMap()
    }

    /** Forgets the settings of removed widgets and plans the refresh for the ones there are. */
    suspend fun reschedule() {
        val placed = placed()
        configs.retain(placed.keys)
        val intervals = placed.map { (id, kind) ->
            if (kind.timing) configs.get(id)?.interval ?: WidgetRefresh.DEFAULT else WidgetRefresh.DEFAULT
        }
        val workManager = WorkManager.getInstance(context)
        val period = WidgetRefresh.periodMillis(intervals)
        if (period == null) {
            workManager.cancelUniqueWork(REFRESH)
            return
        }
        val request = PeriodicWorkRequestBuilder<WidgetRefreshWorker>(period, TimeUnit.MILLISECONDS).build()
        workManager.enqueueUniquePeriodicWork(REFRESH, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /** Draws every photo widget anew (a new photo, app lock switched, an account added or removed). */
    suspend fun updatePhotoWidgets() {
        photoWidgets.values.forEach { widget ->
            runCatching { widget.updateAll(context) }.onFailure { PhotosLog.w(TAG, "Widgets not updated", it) }
        }
    }

    /** Draws the backup widgets anew. */
    suspend fun updateBackup() {
        runCatching { BackupWidget().updateAll(context) }.onFailure { PhotosLog.w(TAG, "Widgets not updated", it) }
    }

    /** Draws one widget anew, after its settings changed. */
    suspend fun update(widgetId: Int) {
        val manager = GlanceAppWidgetManager(context)
        val glanceId = runCatching { manager.getGlanceIdBy(widgetId) }.getOrNull() ?: return
        val provider = AppWidgetManager.getInstance(context)?.getAppWidgetInfo(widgetId)?.provider ?: return
        val widget = photoWidgets.entries.firstOrNull { it.key.name == provider.className }?.value ?: return
        widget.update(context, glanceId)
    }

    /** The kind of the widget [widgetId], from its receiver. */
    fun kindOf(widgetId: Int): WidgetKind? {
        val provider = AppWidgetManager.getInstance(context)?.getAppWidgetInfo(widgetId)?.provider ?: return null
        return photoWidgets.entries.firstOrNull { it.key.name == provider.className }
            ?.value?.kind
    }

    companion object {
        private const val TAG = "Widgets"
        private const val REFRESH = "widgets-refresh"
        private const val MAINTAIN = "widgets-maintain"
        internal const val KEY_MAINTAIN = "maintain"

        /** Widgets were added or removed: plans the refresh again, in the background. */
        fun maintain(context: Context) {
            val request = OneTimeWorkRequestBuilder<WidgetRefreshWorker>()
                .setInputData(workDataOf(KEY_MAINTAIN to true))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(MAINTAIN, ExistingWorkPolicy.REPLACE, request)
        }
    }
}

/** Draws the photo widgets anew; after widgets were added or removed, plans the refresh again first. */
@HiltWorker
class WidgetRefreshWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val scheduler: WidgetScheduler,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (inputData.getBoolean(WidgetScheduler.KEY_MAINTAIN, false)) scheduler.reschedule()
        scheduler.updatePhotoWidgets()
        return Result.success()
    }
}
