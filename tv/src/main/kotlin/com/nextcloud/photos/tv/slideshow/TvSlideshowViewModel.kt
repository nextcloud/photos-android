/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.slideshow

import androidx.lifecycle.ViewModel
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.tv.browse.TvVideo
import com.nextcloud.photos.tv.channel.TvContinue
import com.nextcloud.photos.tv.channel.TvLink
import com.nextcloud.photos.tv.channel.TvWatchNext
import com.nextcloud.photos.tv.home.TvTarget
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/** The slideshows' settings and the family slideshow (SPEC §9). */
@HiltViewModel
class TvSlideshowViewModel @Inject constructor(
    private val store: TvSettingsStore,
    private val playlists: TvPlaylists,
    private val watchNext: TvWatchNext,
) : ViewModel() {
    val settings: StateFlow<TvSlideshowSettings> = store.settings

    suspend fun family(account: Account, albumId: Long): TvSlideshowSource? = playlists.family(account, albumId)

    /** The family slideshow goes on here after a restart. */
    fun saveStep(step: Long) {
        store.familyPosition = step
    }

    /**
     * A memory's or album's slideshow closed at [step] of [photos] (its stills): a Watch Next card that continues
     * there, or the card goes once it reached the last photo. Other slideshows (shelves, searches) get none.
     */
    fun slideshowStopped(
        target: TvTarget,
        title: String,
        description: String,
        photos: List<TimelineEntry>,
        step: Long,
    ) {
        val photo = photos.getOrNull((step % photos.size.coerceAtLeast(1)).toInt()) ?: return
        val (key, link) = when (target) {
            is TvTarget.Memory -> "memory:${target.id}" to TvLink.Memory(target.id, play = true, from = photo.fileId)
            is TvTarget.Album -> "album:${target.id}" to TvLink.Album(target.id, from = photo.fileId)
            else -> return
        }
        val interval = store.settings.value.intervalSeconds * MILLIS
        watchNext.slideshowStopped(
            TvContinue(
                key,
                link,
                title,
                description,
                photo.fileId,
                photo.etag,
                step * interval,
                photos.size * interval,
            ),
            step,
            photos.size,
        )
    }

    /** A video closed at [positionMillis]: a Watch Next card that continues there, or its card goes at the end. */
    fun videoStopped(video: TvVideo, title: String, description: String, positionMillis: Long, durationMillis: Long) {
        watchNext.videoStopped(
            TvContinue(
                "video:${video.fileId}",
                TvLink.Video(video.fileId, positionMillis),
                title,
                description,
                video.fileId,
                video.etag,
                positionMillis,
                durationMillis,
            ),
        )
    }

    private companion object {
        const val MILLIS = 1_000L
    }
}
