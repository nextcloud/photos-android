/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv

import com.nextcloud.photos.tv.browse.TvVideo
import com.nextcloud.photos.tv.home.TvTarget

/** A screen above Home. */
sealed interface TvRoute {
    /** A memory, an album or a shelf as a grid (TV-3). */
    data class Grid(val target: TvTarget) : TvRoute

    /** The viewer among the photos of [target], at [fileId] (TV-4). */
    data class Viewer(val target: TvTarget, val fileId: Long) : TvRoute

    /** A video full screen. */
    class Video(val video: TvVideo) : TvRoute

    /** A video of a Watch Next card, by its file id, from [atMillis]. */
    data class VideoLink(val fileId: Long, val atMillis: Long) : TvRoute

    /** A slideshow of [target]'s photos, from [fileId] or the first (TV-5). */
    data class Slideshow(val target: TvTarget, val fileId: Long? = null) : TvRoute

    /** The family slideshow of the chosen album (TV-6). */
    data object Family : TvRoute
}
