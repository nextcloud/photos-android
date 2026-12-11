/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import kotlinx.serialization.Serializable

/**
 * The app's notification channels (SPEC §7.21). The ids are stable: Android keeps the user's choices per id. Backup
 * and uploads post on their own channels of the same names, created by their modules.
 */
enum class NotificationChannelId(val id: String) {
    /** "You have memories from 3 years ago" (ME-1). */
    ON_THIS_DAY("on_this_day"),

    /** An album was shared with the user, or photos were added to a shared album (SH-9). */
    SHARED_ALBUMS("shared_albums"),

    /** Comments on photos and albums. */
    COMMENTS("comments"),

    /** Backup progress and problems (SPEC §7.18.5). */
    BACKUP("backup"),

    /** The photo of the day, a local notification of the app (SPEC §8, as iOS §15.8.4). */
    PHOTO_OF_THE_DAY("photo_of_the_day"),

    /** The weekly photo prompt's weekend reminder, a local notification of the app (SPEC §8, as iOS §16.7.3). */
    WEEKLY_PROMPT("weekly_prompt"),

    /** A person's birthday from Contacts, at 9:00 on the day, a local notification of the app (§7.9, iOS §22.3). */
    BIRTHDAYS("birthdays"),
}

/**
 * A notification of the server's notifications app (`/ocs/v2.php/apps/notifications/api/v2/notifications/<id>`), or
 * what a push says about one: [subject] is the server's rendered subject, [objectType] and [objectId] what it is about
 * (`onthisday` and the day for the Photos app's On this day notification).
 */
data class ServerNotification(
    val id: Int,
    val app: String,
    val objectType: String,
    val objectId: String,
    val subject: String,
    val message: String = "",
    val link: String = "",
    /** The rich subject's parameters by name (`album`, `user`…), each with its fields (`type`, `id`, `name`…). */
    val parameters: Map<String, Map<String, String>> = emptyMap(),
)

/** How this build receives push (SPEC §7.21): Firebase through the Nextcloud push proxy, or UnifiedPush. */
enum class PushTransportKind {
    /** gplay: Firebase Cloud Messaging through the Nextcloud push proxy. */
    FIREBASE,

    /** generic: a UnifiedPush distributor, with the notifications app's web push (Nextcloud 34+). */
    UNIFIED_PUSH,
}

/** Whether this device can receive push at all, before any account is asked. */
sealed interface PushAvailability {
    /** Push works; [provider] names it where there is a choice (the UnifiedPush distributor's app name). */
    data class Ready(val provider: String? = null) : PushAvailability

    /** This build has no push configuration (no Firebase project, or no push proxy). */
    data object NotConfigured : PushAvailability

    /** Google Play services are missing or too old (gplay). */
    data object NoPlayServices : PushAvailability

    /** No UnifiedPush distributor app is installed (generic); [installed] when one is but none was chosen. */
    data class NoDistributor(val installed: Boolean = false) : PushAvailability
}

/** Where an account's push registration stands (Settings › Notifications). */
@Serializable
enum class PushRegistrationState {
    /** Not registered yet, or being registered. */
    PENDING,

    /** The server pushes to this device. */
    REGISTERED,

    /** Web push: registered, waiting for the server's activation push. */
    ACTIVATING,

    /** The server cannot push to this app (no notifications app; for UnifiedPush: no web push, Nextcloud 34+). */
    SERVER_UNSUPPORTED,

    /** Signed in through the Files app: its app password belongs to the Files app, whose push it would take over. */
    FILES_APP_ACCOUNT,

    /** The last attempt failed; tried again at the next app start or token change. */
    FAILED,
}
