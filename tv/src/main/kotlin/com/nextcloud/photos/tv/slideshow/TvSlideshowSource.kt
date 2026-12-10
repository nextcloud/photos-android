/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.slideshow

import com.nextcloud.photos.core.domain.slideshow.FamilySlideshow
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TimelineEntry

/** What a slideshow plays: [photoAt] gives the photo of each step (the same for the same step), null when none. */
class TvSlideshowSource(
    val title: String?,
    val subtitle: String?,
    val start: Long,
    val photoAt: (Long) -> TimelineEntry?,
)

/** A slideshow of a memory's, an album's or a shelf's photos: in their order, from [start], round and round. */
fun playlist(
    title: String?,
    subtitle: String?,
    photos: List<TimelineEntry>,
    startFileId: Long? = null,
): TvSlideshowSource {
    val stills = photos.filter { it.kind == MediaKind.IMAGE }
    val start = stills.indexOfFirst { it.fileId == startFileId }.coerceAtLeast(0).toLong()
    return TvSlideshowSource(title, subtitle, start) { step ->
        stills.getOrNull((step % stills.size.coerceAtLeast(1)).toInt())
    }
}

/**
 * The family slideshow (SPEC §9, as iOS TV-6): the album's photos shuffled with [seed], every photo once per round,
 * never the same twice in a row, from [start] (where it stopped last time), for as long as it runs.
 */
fun family(title: String?, photos: List<TimelineEntry>, seed: ULong, start: Long): TvSlideshowSource {
    val stills = photos.filter { it.kind == MediaKind.IMAGE }
    val byId = stills.associateBy { it.fileId }
    val ids = stills.map { it.fileId }
    return TvSlideshowSource(title, null, start) { step ->
        FamilySlideshow.photo(ids, seed, step)?.let(byId::get)
    }
}
