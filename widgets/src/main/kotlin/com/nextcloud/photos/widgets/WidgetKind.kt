/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.widgets

import android.graphics.Bitmap
import com.nextcloud.photos.core.model.WidgetSource

/** The widgets of SPEC §7.22. */
enum class WidgetKind(
    /** The widget shows photos (and so nothing while app lock is on). */
    val photos: Boolean,
    /** Where its photos may come from; empty when they can't be chosen. */
    val sources: Set<SourceChoice>,
    /** Its photo changes as often as the user chooses, in an order that can be shuffled (else every hour). */
    val timing: Boolean,
) {
    /** A photo frame: the photo fills the widget and changes during the day. */
    PHOTO_FRAME(
        photos = true,
        sources = setOf(
            SourceChoice.FAVORITES,
            SourceChoice.MEMORIES,
            SourceChoice.ALBUM,
            SourceChoice.PERSON,
            SourceChoice.LIBRARY,
        ),
        timing = true,
    ),

    /** On this day: a photo from today's date in past years, "3 years ago". */
    ON_THIS_DAY(photos = true, sources = emptySet(), timing = false),

    /** The favourites, an album or a person, with its name. */
    ALBUM(
        photos = true,
        sources = setOf(SourceChoice.FAVORITES, SourceChoice.ALBUM, SourceChoice.PERSON),
        timing = false,
    ),

    /** The backup's status (SPEC §7.18.5); exists only while the backup engine runs, as the Quick Settings tiles. */
    BACKUP(photos = false, sources = emptySet(), timing = false),
}

/** The kinds of [WidgetSource] a widget's configuration offers. */
enum class SourceChoice { FAVORITES, MEMORIES, ALBUM, PERSON, LIBRARY }

/** What a widget shows, before it is laid out for its size. */
sealed interface WidgetContent {
    /**
     * A photo ([image] null when its preview could not be read), with [title] and [subtitle] on it; a tap opens
     * [link] (SPEC §4.6) in the app.
     */
    data class Photo(val image: Bitmap?, val title: String, val subtitle: String?, val link: String) : WidgetContent

    /** No photo: app lock is on, no account, or the source has none; [title] names the widget's photos. */
    data class Message(val reason: Reason, val title: String) : WidgetContent

    /** The backup's [status] line (SPEC §7.18.5); [active] while it checks or uploads. */
    data class Backup(val status: String, val active: Boolean) : WidgetContent

    enum class Reason { LOCKED, SIGNED_OUT, EMPTY }
}
