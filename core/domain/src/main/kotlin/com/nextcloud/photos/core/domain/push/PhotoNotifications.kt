/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.push

import com.nextcloud.photos.core.domain.links.DeepLink
import com.nextcloud.photos.core.model.NotificationChannelId
import com.nextcloud.photos.core.model.ServerNotification
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** A server notification as this app shows it: its channel, text and the screen a tap opens. */
data class PhotoNotification(
    val channel: NotificationChannelId,
    val title: String,
    val text: String,
    val link: DeepLink,
)

/**
 * Which server notifications this app shows, and how (SPEC §7.21, iOS §7.21): only the Photos app's (`app ==
 * "photos"`); everything else (Files, Talk, …) is the other apps' and is dropped. The server pushes all of them to a
 * device it does not know as Talk (the notifications app tells devices apart only by user agent), so the filter is
 * here; with web push the server is asked for `photos` only.
 *
 * - On this day (`onthisday`, the day as object id; the Photos app's daily notification) → On this day channel, opens
 *   On this day of that day.
 * - Albums (`album`, the album shares and new photos of companion §S5) → Shared albums, comments on them (object type
 *   `comment`, or a `comment` parameter) → Comments; both open the album when the notification names it.
 * - Other Photos notifications are dropped until the app knows them.
 */
object PhotoNotifications {
    const val APP = "photos"

    /** The app types asked for from web push (`appTypes`). */
    const val WEB_PUSH_APP_TYPES = APP

    private const val ON_THIS_DAY = "onthisday"
    private const val ALBUM = "album"
    private const val COMMENT = "comment"
    private const val ALBUM_COMMENT = "album_comment"
    private const val NAME = "name"
    private const val OWNER = "owner"

    /** How [notification] shows for user [userId], or null when this app does not show it. */
    fun route(notification: ServerNotification, userId: String): PhotoNotification? {
        if (notification.app != APP) return null
        val channel = channel(notification) ?: return null
        val link = when (channel) {
            NotificationChannelId.ON_THIS_DAY -> DeepLink.OnThisDay(day(notification.objectId))
            else -> album(notification, userId) ?: DeepLink.Library
        }
        return PhotoNotification(channel, notification.subject, notification.message, link)
    }

    private fun channel(notification: ServerNotification): NotificationChannelId? = when {
        notification.objectType == ON_THIS_DAY -> NotificationChannelId.ON_THIS_DAY

        notification.objectType == COMMENT || notification.objectType == ALBUM_COMMENT ||
            (notification.objectType == ALBUM && COMMENT in notification.parameters) -> NotificationChannelId.COMMENTS

        notification.objectType == ALBUM -> NotificationChannelId.SHARED_ALBUMS

        else -> null
    }

    /** `2026-12-08`; anything else (or nothing) is today's On this day. */
    private fun day(objectId: String): LocalDate? = try {
        LocalDate.parse(objectId)
    } catch (_: DateTimeParseException) {
        null
    }

    /** The album the notification's `album` parameter names; another user's album is opened as a shared one. */
    private fun album(notification: ServerNotification, userId: String): DeepLink.Album? {
        val album = notification.parameters[ALBUM] ?: return null
        val name = album[NAME]?.takeIf { it.isNotEmpty() } ?: return null
        val owner = album[OWNER]
        return DeepLink.Album(name, shared = owner != null && owner != userId)
    }
}
