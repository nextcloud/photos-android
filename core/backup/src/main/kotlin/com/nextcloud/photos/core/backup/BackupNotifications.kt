/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.BackupPhase
import com.nextcloud.photos.core.model.BackupStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/**
 * The backup notifications (SPEC §7.18.5): the progress of a run with "Pause" and "Cancel" (on Android 16 and newer a
 * Live Update: a promoted, progress-centric notification, the counterpart of the iOS Live Activity), "Backup paused"
 * with "Resume", and what the user has to fix (server full, login, failed files). One set per account.
 */
@Singleton
class BackupNotifications @Inject constructor(@param:ApplicationContext private val context: Context) {

    private val manager = NotificationManagerCompat.from(context)

    private fun ensureChannel() {
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(context.getString(R.string.backup_channel))
                .build(),
        )
    }

    /**
     * The notification of a running backup.
     *
     * @param accountName shown with the file when more than one account backs up, else null
     */
    fun progress(account: AccountId, accountName: String?, status: BackupStatus): Notification {
        ensureChannel()
        val resources = context.resources
        val uploading = status.phase == BackupPhase.UPLOADING && status.total > 0
        val title = if (uploading) {
            resources.getQuantityString(
                R.plurals.backup_progress_title,
                status.total,
                BackupStatusText.current(status),
                status.total,
            )
        } else {
            BackupStatusText.of(resources, status).takeIf { status.phase != BackupPhase.CHECKING }
                ?: resources.getString(R.string.backup_checking)
        }
        val text = listOfNotNull(accountName, status.current)
            .takeIf { it.isNotEmpty() }
            ?.let { parts ->
                parts.singleOrNull() ?: resources.getString(R.string.backup_account_and_file, parts[0], parts[1])
            }
        val percent = status.progress?.takeIf { uploading }?.let { (it * PERCENT).roundToInt() }
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_backup_tile)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openApp())
            .addAction(0, resources.getString(R.string.backup_pause), action(BackupActionReceiver.PAUSE, account))
            .addAction(0, resources.getString(R.string.backup_cancel), action(BackupActionReceiver.CANCEL, account))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            // Live Update (Android 16): a progress-centric notification the system may promote to the status bar
            // chip and the lock screen.
            builder.setStyle(
                NotificationCompat.ProgressStyle()
                    .setProgressSegments(listOf(NotificationCompat.ProgressStyle.Segment(PERCENT)))
                    .setProgress(percent ?: 0)
                    .setProgressIndeterminate(percent == null),
            )
                .setRequestPromotedOngoing(true)
            if (uploading) {
                builder.setShortCriticalText(
                    resources.getString(R.string.backup_progress_short, BackupStatusText.current(status), status.total),
                )
            }
        } else {
            builder.setProgress(PERCENT, percent ?: 0, percent == null)
        }
        return builder.build()
    }

    /** After the user paused backup: "Backup paused" with "Resume". */
    fun paused(account: AccountId) {
        if (!allowed()) return
        ensureChannel()
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_backup_tile)
            .setContentTitle(context.getString(R.string.backup_paused_title))
            .setContentText(context.getString(R.string.backup_paused_text))
            .setSilent(true)
            .setContentIntent(openApp())
            .addAction(0, context.getString(R.string.backup_resume), action(BackupActionReceiver.RESUME, account))
            .build()
        @Suppress("MissingPermission") // checked in allowed()
        manager.notify(id(account, PAUSED_ID), notification)
    }

    /** A run stopped for something only the user can fix, or files failed for good. */
    fun problem(account: AccountId, phase: BackupPhase, failed: Int = 0) {
        if (!allowed()) return
        val resources = context.resources
        val (title, text) = when (phase) {
            BackupPhase.QUOTA -> resources.getString(R.string.backup_quota_title) to
                resources.getString(R.string.backup_quota_text)

            BackupPhase.LOGIN -> resources.getString(R.string.backup_login_title) to
                resources.getString(R.string.backup_login_text)

            else -> if (failed > 0) {
                resources.getQuantityString(R.plurals.backup_failed_title, failed, failed) to
                    resources.getString(R.string.backup_failed_text)
            } else {
                return
            }
        }
        ensureChannel()
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_backup_tile)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(openApp())
            .build()
        @Suppress("MissingPermission") // checked in allowed()
        manager.notify(id(account, PROBLEM_ID), notification)
    }

    fun clear(account: AccountId) {
        manager.cancel(id(account, PAUSED_ID))
        manager.cancel(id(account, PROBLEM_ID))
    }

    fun clearPaused(account: AccountId) = manager.cancel(id(account, PAUSED_ID))

    /** The id of the progress notification of [account] (the run's foreground service). */
    fun progressId(account: AccountId): Int = id(account, PROGRESS_ID)

    private fun allowed(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

    private fun id(account: AccountId, base: Int) = base + (account.value.hashCode() and ACCOUNT_MASK) * KINDS

    /** A tap opens the backup screen (SPEC §7.18.6). */
    private fun openApp(): PendingIntent? = BackupIntents.openBackup(context)
        ?.let { PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE) }

    private fun action(action: String, account: AccountId): PendingIntent = PendingIntent.getBroadcast(
        context,
        (action + account.value).hashCode(),
        Intent(context, BackupActionReceiver::class.java)
            .setAction(action)
            .putExtra(BackupActionReceiver.EXTRA_ACCOUNT, account.value),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val CHANNEL = "backup"
        private const val PROGRESS_ID = 4001
        private const val PAUSED_ID = 4002
        private const val PROBLEM_ID = 4003
        private const val KINDS = 10
        private const val ACCOUNT_MASK = 0xFFFF
        private const val PERCENT = 100
    }
}
