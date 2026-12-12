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
import android.graphics.Bitmap
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.nextcloud.photos.core.domain.links.DeepLink
import com.nextcloud.photos.core.domain.links.DeepLinks
import com.nextcloud.photos.core.domain.push.PhotoNotification
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AlbumActivity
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

    /**
     * Shows the photo of the day [fileId] of [account] (SPEC §8): [picture] large when expanded, none with app lock
     * on. Tagged with the account, so it goes with the account's other notifications.
     */
    fun showPhotoOfTheDay(account: Account, fileId: Long, title: String, text: String, picture: Bitmap?) {
        if (!allowed()) return
        createChannels()
        val channel = NotificationChannelId.PHOTO_OF_THE_DAY.id
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification_photos)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setShowWhen(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                NotificationCompat.Builder(context, channel)
                    .setSmallIcon(R.drawable.ic_notification_photos)
                    .setContentTitle(title)
                    .setContentText(context.getString(R.string.photo_of_the_day_locked))
                    .build(),
            )
            .setContentIntent(openIntent(DeepLinks.url(DeepLink.Photo(fileId), account), PHOTO_OF_THE_DAY_ID))
        if (picture != null) {
            builder.setLargeIcon(picture)
                .setStyle(NotificationCompat.BigPictureStyle().bigPicture(picture).bigLargeIcon(null as Bitmap?))
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(text))
        }
        @Suppress("MissingPermission") // allowed() checked it
        manager.notify(tag(account.id), PHOTO_OF_THE_DAY_ID, builder.build())
    }

    /**
     * Shows the app's own On this day notification (ME-1, for servers that send none): [picture] large when
     * expanded, none with app lock on. Tapping it opens On this day; it goes with the account's other notifications.
     */
    fun showOnThisDay(account: Account, title: String, text: String, picture: Bitmap?) {
        if (!allowed()) return
        createChannels()
        val channel = NotificationChannelId.ON_THIS_DAY.id
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification_photos)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setShowWhen(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                NotificationCompat.Builder(context, channel)
                    .setSmallIcon(R.drawable.ic_notification_photos)
                    .setContentTitle(title)
                    .setContentText(context.getString(R.string.on_this_day_reminder_locked))
                    .build(),
            )
            .setContentIntent(openIntent(DeepLinks.url(DeepLink.OnThisDay(), account), ON_THIS_DAY_ID))
        if (picture != null) {
            builder.setLargeIcon(picture)
                .setStyle(NotificationCompat.BigPictureStyle().bigPicture(picture).bigLargeIcon(null as Bitmap?))
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(text))
        }
        @Suppress("MissingPermission") // allowed() checked it
        manager.notify(tag(account.id), ON_THIS_DAY_ID, builder.build())
    }

    /**
     * Shows what is new in shared albums (SH-9): a tap opens [single]'s album, or the app when several albums have
     * news; it goes with the account's other notifications and replaces the previous one.
     */
    fun showSharedAlbums(account: Account, single: AlbumActivity?, title: String, text: String) {
        if (!allowed()) return
        createChannels()
        val link = single?.remoteName?.let { DeepLink.Album(it, single.sharedWithMe) } ?: DeepLink.Library
        val builder = NotificationCompat.Builder(context, NotificationChannelId.SHARED_ALBUMS.id)
            .setSmallIcon(R.drawable.ic_notification_photos)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openIntent(DeepLinks.url(link, account), SHARED_ALBUMS_ID))
        @Suppress("MissingPermission") // allowed() checked it
        manager.notify(tag(account.id), SHARED_ALBUMS_ID, builder.build())
    }

    /**
     * Shows the weekly photo prompt's reminder (SPEC §8): the theme and its hint, no photo, so app lock needs no other
     * text (as iOS). Tapping it opens Memories (On this day's list, with the prompt's card); it goes with the
     * account's other notifications.
     */
    fun showWeeklyPrompt(account: Account, title: String, text: String) {
        if (!allowed()) return
        createChannels()
        val channel = NotificationChannelId.WEEKLY_PROMPT.id
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification_photos)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openIntent(DeepLinks.url(DeepLink.OnThisDay(), account), WEEKLY_PROMPT_ID))
        @Suppress("MissingPermission") // allowed() checked it
        manager.notify(tag(account.id), WEEKLY_PROMPT_ID, builder.build())
    }

    /**
     * Shows the birthday reminder of [person] (SPEC §7.9, as iOS §22.3): tapping it opens the person; one per contact
     * ([uid]), with the account's other notifications. With app lock on, [title] says only "A birthday today".
     */
    fun showBirthday(account: Account, uid: String, person: String, title: String, text: String) {
        if (!allowed()) return
        createChannels()
        val id = BIRTHDAY_ID_BASE - Math.floorMod(uid.hashCode(), BIRTHDAY_ID_RANGE)
        val builder = NotificationCompat.Builder(context, NotificationChannelId.BIRTHDAYS.id)
            .setSmallIcon(R.drawable.ic_notification_photos)
            .setContentTitle(title)
            .setAutoCancel(true)
            .setContentIntent(openIntent(DeepLinks.url(DeepLink.Person(person), account), id))
        if (text.isNotEmpty()) {
            builder.setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
        }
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
        /** The photo of the day's id among the account's notifications; the server's ids are positive. */
        const val PHOTO_OF_THE_DAY_ID = -1

        /** The weekly prompt's id among the account's notifications. */
        const val WEEKLY_PROMPT_ID = -2

        /** The shared albums' activity's id among the account's notifications (SH-9). */
        const val SHARED_ALBUMS_ID = -4

        /** The app's own On this day notification's id among the account's notifications. */
        const val ON_THIS_DAY_ID = -3

        /** Birthday reminders take ids from here down, one per contact. */
        private const val BIRTHDAY_ID_BASE = -1000
        private const val BIRTHDAY_ID_RANGE = 1_000_000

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
            NotificationChannelId.PHOTO_OF_THE_DAY to
                (
                    R.string.notification_channel_photo_of_the_day to
                        R.string.notification_channel_photo_of_the_day_description
                    ),
            NotificationChannelId.WEEKLY_PROMPT to
                (
                    R.string.notification_channel_weekly_prompt to
                        R.string.notification_channel_weekly_prompt_description
                    ),
            NotificationChannelId.BIRTHDAYS to
                (R.string.notification_channel_birthdays to R.string.notification_channel_birthdays_description),
        )
    }
}
