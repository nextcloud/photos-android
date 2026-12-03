/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.nextcloud.photos.core.model.MediaItem

/**
 * Draws a photo in the viewer with progressive loading (BlurHash → cached tile → 1024 → 4096 when [zoomed], SPEC §5.4).
 * Provided by the app (Coil 3 with android-common's Nextcloud previews).
 */
fun interface ViewerImage {
    @Composable
    fun Content(item: MediaItem, zoomed: Boolean, modifier: Modifier)
}
