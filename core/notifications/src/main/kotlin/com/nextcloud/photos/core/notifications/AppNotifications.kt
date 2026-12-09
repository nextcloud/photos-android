/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.notifications

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.nextcloud.photos.core.domain.links.DeepLinks
import com.nextcloud.photos.core.domain.push.PhotoNotification
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.NotificationChannelId
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The notification channels of the server's notifications and what posts on them (SPEC §7.21). Each push
 * notification is tagged with its account and has the server's notification id, so a "read elsewhere" push removes
 * it again.
 */
@Singleton
class AppNotifications @Inject constructor(@param:ApplicationContext private val context: Context) {

    private val manager = NotificationManagerCompat.from(context)

    /** Creates the channels, so they show in the system settings before the first notification. */
    fun createChannels() {
        CHANNELS.forEach { (channel, texts) ->
            manager.createNotificationChannel(
                NotificationChannelCompat.Builder(channel.id, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                    .setName(context.getString(texts.first))
                    .setDescription(context.getString(texts.second))
                    .build(),
            )
        }
    }

    /** True when the app may post notifications (Android 13+ asks; the user can also turn them off). */
    fun allowed(): Boolean {
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        return granted && manager.areNotificationsEnabled()
    }

    /** Shows [notification] (server id [id]) of [account]; [showAccount] names the account when there are several. */
    fun show(account: Account, id: Int, notification: PhotoNotification, showAccount: Boolean) {
        if (!allowed()) return
        createChannels()
        val open = openIntent(DeepLinks.url(notification.link, account), id)
        val builder = NotificationCompat.Builder(context, notification.channel.id)
            .setSmallIcon(R.drawable.ic_notification_photos)
            .setContentTitle(notification.title)
            .setAutoCancel(true)
            .setShowWhen(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                NotificationCompat.Builder(context, notification.channel.id)
                    .setSmallIcon(R.drawable.ic_notification_photos)
                    .setContentTitle(context.getString(R.string.notification_hidden))
                    .build(),
            )
            .setContentIntent(open)
        if (notification.text.isNotEmpty()) {
            builder.setContentText(notification.text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(notification.text))
        }
        if (showAccount) builder.setSubText(account.label)
        @Suppress("MissingPermission") // allowed() checked it
        manager.notify(tag(account.id), id, builder.build())
    }

    /** Removes the notifications [ids] of [account], read or removed on another device. */
    fun cancel(account: AccountId, ids: List<Int>) = ids.forEach { manager.cancel(tag(account), it) }

    /** Removes all of [account]'s server notifications (all removed elsewhere, or the account is removed). */
    fun cancelAll(account: AccountId) {
        val system = context.getSystemService(NotificationManager::class.java) ?: return
        system.activeNotifications.filter { it.tag == tag(account) }.forEach { manager.cancel(it.tag, it.id) }
    }

    private fun openIntent(link: String, requestCode: Int): PendingIntent? {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        intent.action = Intent.ACTION_VIEW
        intent.data = link.toUri()
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    companion object {
        /** Tag of an account's server notifications. */
        fun tag(account: AccountId) = "push:${account.value}"

        /** The channels made here with their name and description; backup and uploads make their own. */
        internal val CHANNELS = listOf(
            NotificationChannelId.ON_THIS_DAY to
                (R.string.notification_channel_on_this_day to R.string.notification_channel_on_this_day_description),
            NotificationChannelId.SHARED_ALBUMS to
                (
                    R.string.notification_channel_shared_albums to
                        R.string.notification_channel_shared_albums_description
                    ),
            NotificationChannelId.COMMENTS to
                (R.string.notification_channel_comments to R.string.notification_channel_comments_description),
        )
    }
}
