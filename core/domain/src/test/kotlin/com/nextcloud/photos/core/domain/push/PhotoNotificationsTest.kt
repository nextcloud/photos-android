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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** Which notifications show, on which channel, and what a tap opens (SPEC §7.21). */
class PhotoNotificationsTest {
    private fun notification(
        app: String = "photos",
        type: String,
        id: String = "",
        parameters: Map<String, Map<String, String>> = emptyMap(),
    ) = ServerNotification(1, app, type, id, "Subject", "Message", parameters = parameters)

    @Test
    fun onThisDayOpensThatDay() {
        assertEquals(
            PhotoNotification(
                NotificationChannelId.ON_THIS_DAY,
                "Subject",
                "Message",
                DeepLink.OnThisDay(LocalDate.of(2026, 12, 8)),
            ),
            PhotoNotifications.route(notification(type = "onthisday", id = "2026-12-08"), "alice"),
        )
        assertEquals(
            DeepLink.OnThisDay(),
            PhotoNotifications.route(notification(type = "onthisday", id = "today"), "alice")?.link,
        )
    }

    @Test
    fun albumsGoToSharedAlbums() {
        val own = notification(type = "album", id = "7", parameters = mapOf("album" to mapOf("name" to "Lisbon")))
        val shared = notification(
            type = "album",
            id = "8",
            parameters = mapOf("album" to mapOf("name" to "Porto", "owner" to "bob")),
        )
        val unnamed = notification(type = "album", id = "9")

        assertEquals(NotificationChannelId.SHARED_ALBUMS, PhotoNotifications.route(own, "alice")?.channel)
        assertEquals(DeepLink.Album("Lisbon"), PhotoNotifications.route(own, "alice")?.link)
        assertEquals(DeepLink.Album("Porto", shared = true), PhotoNotifications.route(shared, "alice")?.link)
        assertEquals(DeepLink.Library, PhotoNotifications.route(unnamed, "alice")?.link)
    }

    @Test
    fun commentsGoToComments() {
        val onAlbum = notification(
            type = "album",
            parameters = mapOf("album" to mapOf("name" to "Lisbon"), "comment" to mapOf("id" to "3")),
        )

        assertEquals(NotificationChannelId.COMMENTS, PhotoNotifications.route(onAlbum, "alice")?.channel)
        assertEquals(DeepLink.Album("Lisbon"), PhotoNotifications.route(onAlbum, "alice")?.link)
        assertEquals(
            NotificationChannelId.COMMENTS,
            PhotoNotifications.route(notification(type = "comment"), "alice")?.channel,
        )
    }

    @Test
    fun otherAppsAndUnknownTypesAreDropped() {
        assertNull(PhotoNotifications.route(notification(app = "files_sharing", type = "share"), "alice"))
        assertNull(PhotoNotifications.route(notification(app = "spreed", type = "chat"), "alice"))
        assertNull(PhotoNotifications.route(notification(app = "admin_notifications", type = "onthisday"), "alice"))
        assertNull(PhotoNotifications.route(notification(type = "something_new"), "alice"))
    }
}
