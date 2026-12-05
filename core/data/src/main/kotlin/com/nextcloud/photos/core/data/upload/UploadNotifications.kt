/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.upload

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.nextcloud.photos.core.data.R
import com.nextcloud.photos.core.model.UploadSummary
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/** The upload notifications (SPEC §7.17): progress with "Cancel" while uploading, then what happened. */
@Singleton
class UploadNotifications @Inject constructor(@param:ApplicationContext private val context: Context) {

    private val manager = NotificationManagerCompat.from(context)

    private fun ensureChannel() {
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(context.getString(R.string.upload_channel))
                .build(),
        )
    }

    fun progress(summary: UploadSummary): Notification {
        ensureChannel()
        val percent = summary.progress?.let { (it * PERCENT).roundToInt() }
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(
                context.resources.getQuantityString(R.plurals.upload_progress_title, summary.active, summary.active),
            )
            .setProgress(PERCENT, percent ?: 0, percent == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openApp())
            .addAction(0, context.getString(R.string.upload_cancel_all), cancelAll())
            .build()
    }

    /** After a run: how many went up and how many failed, if any did. */
    fun finished(before: UploadSummary, after: UploadSummary) {
        val uploaded = (after.done - before.done).coerceAtLeast(0)
        val failed = after.failed
        if (uploaded == 0 && failed == 0) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED &&
            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU
        ) {
            return
        }
        ensureChannel()
        val resources = context.resources
        val title = if (failed > 0) {
            resources.getQuantityString(R.plurals.upload_failed_title, failed, failed)
        } else {
            resources.getQuantityString(R.plurals.upload_done_title, uploaded, uploaded)
        }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle(title)
            .setAutoCancel(true)
            .setContentIntent(openApp())
            .build()
        @Suppress("MissingPermission") // checked above
        manager.notify(RESULT_ID, notification)
    }

    private fun openApp(): PendingIntent? = context.packageManager.getLaunchIntentForPackage(context.packageName)
        ?.let { PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE) }

    private fun cancelAll(): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, UploadCancelReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val PROGRESS_ID = 3001
        private const val RESULT_ID = 3002
        private const val CHANNEL = "uploads"
        private const val PERCENT = 100
    }
}

/** "Cancel" in the upload notification: cancels all queued and running uploads. */
@AndroidEntryPoint
class UploadCancelReceiver : BroadcastReceiver() {
    @Inject
    lateinit var queue: UploadQueue

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        @OptIn(DelicateCoroutinesApi::class)
        GlobalScope.launch {
            try {
                queue.cancelAll()
            } finally {
                pending.finish()
            }
        }
    }
}
