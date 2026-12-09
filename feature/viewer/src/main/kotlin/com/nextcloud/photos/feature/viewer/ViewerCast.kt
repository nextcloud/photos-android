/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.data.cast.CastState
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.feature.viewer.cast.CastControl
import com.nextcloud.photos.feature.viewer.cast.CastDevicePicker
import com.nextcloud.photos.feature.viewer.cast.CastDiscovery

/**
 * Chromecast in the viewer (SPEC §7.2, gplay only): looks for devices while the viewer is shown, shows the photo or
 * video of the current page on the TV and follows the paging; the button opens the device picker.
 */
@Composable
internal fun viewerCast(current: MediaItem?, viewModel: ViewerViewModel): CastControl {
    val state by viewModel.castState.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf(false) }
    CastDiscovery(viewModel::startCastDiscovery)
    val session = (state as? CastState.Connected)?.session
    LaunchedEffect(current?.fileId, current?.etag, session) {
        if (session != null) current?.let { viewModel.showOnTv(it) }
    }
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
