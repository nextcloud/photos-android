/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Where a photo widget's photos come from (SPEC §7.22, as iOS `AmbientSource`). */
@Serializable
sealed interface WidgetSource {
    /** A stable text for the source, the seed of its shuffled order. */
    val key: String

    /** The favourites. */
    @Serializable
    @SerialName("favorites")
    data object Favorites : WidgetSource {
        override val key: String get() = "favorites"
    }

    /** On this day; on a day without, the year in review, then the newest trip (ME-1…ME-3). */
    @Serializable
    @SerialName("memories")
    data object Memories : WidgetSource {
        override val key: String get() = "memories"
    }

    /** The whole library, newest first. */
    @Serializable
    @SerialName("library")
    data object Library : WidgetSource {
        override val key: String get() = "library"
    }

    /** An album by its local id; [name] names it while it is not loaded and makes its link (SPEC §4.6). */
    @Serializable
    @SerialName("album")
    data class Album(val id: Long, val name: String, val shared: Boolean = false) : WidgetSource {
        override val key: String get() = "album:$id"
    }

    /**
     * A person of the Recognize app (PE-3) by Recognize's cluster id; [name] names them while they are not loaded and
     * makes their link (SPEC §4.6).
     */
    @Serializable
    @SerialName("person")
    data class Person(val id: Long, val name: String) : WidgetSource {
        override val key: String get() = "person:$id"
    }

    /** Whether the source belongs to one account (an album, a person): the widget then keeps that account. */
    val ofAccount: Boolean get() = this is Album || this is Person
}

/** How often a photo frame changes its photo (as iOS: every 15 minutes, hour, 3 hours, day). */
@Serializable
enum class WidgetInterval(val millis: Long) {
    FIFTEEN_MINUTES(FIFTEEN * MINUTE),
    HOUR(HOUR_MILLIS),
    THREE_HOURS(THREE * HOUR_MILLIS),
    DAY(DAY_HOURS * HOUR_MILLIS),
}

private const val MINUTE = 60_000L
private const val FIFTEEN = 15
private const val HOUR_MILLIS = 60 * MINUTE
private const val THREE = 3
private const val DAY_HOURS = 24

/**
 * The settings of one widget on the home screen (SPEC §7.22).
 *
 * @param account the account it shows; null follows the account shown in the app
 * @param source where its photos come from (photo frame and album widget)
 * @param interval how often the photo changes (photo frame; the others change every hour)
 * @param shuffle the photos come in a shuffled order instead of the source's
 */
@Serializable
data class WidgetConfig(
    val account: String? = null,
    val source: WidgetSource = WidgetSource.Favorites,
    val interval: WidgetInterval = WidgetInterval.HOUR,
    val shuffle: Boolean = true,
)
