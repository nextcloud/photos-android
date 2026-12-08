/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.widgets

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import androidx.glance.GlanceId
import androidx.glance.GlanceTheme
import androidx.glance.action.Action
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import com.nextcloud.photos.core.backup.BackupIntents
import com.nextcloud.photos.core.domain.widgets.WidgetBitmaps
import com.nextcloud.photos.core.model.WidgetConfig
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlin.math.roundToInt

/** What the widgets get from the app's object graph; Glance creates them itself. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    // Names of their own: the app's component implements all entry points' getters at once.
    fun widgetContentLoader(): WidgetContentLoader

    fun widgetConfigStore(): WidgetConfigStore
}

internal fun Context.widgetEntryPoint(): WidgetEntryPoint =
    EntryPointAccessors.fromApplication(applicationContext, WidgetEntryPoint::class.java)

/**
 * A widget of SPEC §7.22 drawn with Glance: what it shows is read once per update ([WidgetContentLoader]), then laid
 * out for each size the launcher asks for, with the same photo.
 */
abstract class PhotoWidget(val kind: WidgetKind) : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val entryPoint = context.widgetEntryPoint()
        val content = if (kind == WidgetKind.BACKUP) {
            entryPoint.widgetContentLoader().backup()
        } else {
            val widgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
            val config = entryPoint.widgetConfigStore().get(widgetId) ?: WidgetConfig()
            entryPoint.widgetContentLoader().photo(kind, config, maxEdge(context, id))
        }
        val onClick = tapAction(context, content)
        provideContent {
            GlanceTheme { WidgetLayout(content, onClick) }
        }
    }

    /** The largest size the launcher shows the widget at, in pixels, within the system's bitmap limit. */
    private suspend fun maxEdge(context: Context, id: GlanceId): Int {
        val metrics = context.resources.displayMetrics
        val sizes = GlanceAppWidgetManager(context).getAppWidgetSizes(id)
        val width = sizes.maxOfOrNull { it.width.value } ?: DEFAULT_DP
        val height = sizes.maxOfOrNull { it.height.value } ?: DEFAULT_DP
        return WidgetBitmaps.maxEdge(
            (width * metrics.density).roundToInt(),
            (height * metrics.density).roundToInt(),
            metrics.widthPixels,
            metrics.heightPixels,
        )
    }

    private companion object {
        /** A 2×2 widget, when the launcher has not told its size yet. */
        const val DEFAULT_DP = 180f
    }
}

/** A tap opens the photo, album or memory (SPEC §4.6), the backup screen, or else the app. */
internal fun tapAction(context: Context, content: WidgetContent): Action? {
    val intent = when (content) {
        is WidgetContent.Photo -> appIntent(context)?.setAction(Intent.ACTION_VIEW)?.setData(content.link.toUri())
        is WidgetContent.Backup -> BackupIntents.openBackup(context)
        is WidgetContent.Message -> appIntent(context)
    } ?: return null
    return actionStartActivity(intent)
}

/** The app's own activity, so a widget's link never goes to another app. */
private fun appIntent(context: Context): Intent? = context.packageManager.getLaunchIntentForPackage(context.packageName)
    ?.apply { categories?.toList()?.forEach(::removeCategory) }
    ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

class PhotoFrameWidget : PhotoWidget(WidgetKind.PHOTO_FRAME)

class OnThisDayWidget : PhotoWidget(WidgetKind.ON_THIS_DAY)

class AlbumWidget : PhotoWidget(WidgetKind.ALBUM)

class BackupWidget : PhotoWidget(WidgetKind.BACKUP)

/**
 * The receivers the launcher talks to. When widgets are added or removed, the refresh work is planned again and the
 * settings of removed ones are forgotten ([WidgetScheduler]).
 */
abstract class PhotoWidgetReceiver : GlanceAppWidgetReceiver() {
    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetScheduler.maintain(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        WidgetScheduler.maintain(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetScheduler.maintain(context)
    }
}

class PhotoFrameWidgetReceiver : PhotoWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PhotoFrameWidget()
}

class OnThisDayWidgetReceiver : PhotoWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = OnThisDayWidget()
}

class AlbumWidgetReceiver : PhotoWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AlbumWidget()
}

class BackupWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BackupWidget()
}
