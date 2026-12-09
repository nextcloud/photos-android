/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.slideshow

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.nextcloud.photos.core.data.cast.CastState
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.feature.viewer.cast.CastControl
import com.nextcloud.photos.feature.viewer.cast.CastDevicePicker
import com.nextcloud.photos.feature.viewer.cast.CastDiscovery

/**
 * "Show on TV" (SPEC §7.12, Chromecast in gplay): looks for devices while the slideshow is shown; started with
 * [showOnTv] (the memory's menu) the device picker opens right away.
 */
@Composable
internal fun slideshowCast(viewModel: SlideshowViewModel, state: CastState, showOnTv: Boolean): CastControl {
    var picking by rememberSaveable { mutableStateOf(showOnTv && state !is CastState.Connected) }
    CastDiscovery(viewModel::startCastDiscovery)
    if (picking) {
        CastDevicePicker(
            state = state,
            onConnect = viewModel::connectCast,
            onDisconnect = viewModel::disconnectCast,
            onDismiss = { picking = false },
        )
    }
    return CastControl(state) { picking = true }
}

/** What the TV shows for [slide]: its photo or video, the cover for the title card. */
internal fun tvItem(items: List<MediaItem>, slide: Int, memory: Memory?): MediaItem? =
    items.getOrNull(slide - 1) ?: items.firstOrNull { it.fileId == memory?.cover } ?: items.firstOrNull()

internal fun silentVideos(musicPlays: Boolean, cast: CastState) = musicPlays || cast is CastState.Connected
