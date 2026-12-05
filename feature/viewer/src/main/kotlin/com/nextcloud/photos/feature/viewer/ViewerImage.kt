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
import java.io.File

/**
 * Draws a photo in the viewer with progressive loading (BlurHash → cached tile → 1024 → 4096 when [zoomed], SPEC §5.4).
 * A copy kept offline ([local], SPEC §7.19: the original or the 4096 preview) is drawn instead of the server's
 * previews, so the photo shows in full without a connection. Provided by the app (Coil 3 with android-common's
 * Nextcloud previews).
 */
fun interface ViewerImage {
    @Composable
    fun Content(item: MediaItem, zoomed: Boolean, local: File?, modifier: Modifier)
}
