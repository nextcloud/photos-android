/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.nextcloud.photos.core.model.MediaItem

/**
 * "Then and now" for the photo shown (as iOS `ThenAndNowMenuItem`): offered once the index has photos within 100 m of
 * it from two years or more; the lookup runs for each photo the viewer settles on.
 */
@Composable
internal fun thenAndNowAction(
    onThenAndNow: ((Long) -> Unit)?,
    fileId: Long?,
    viewModel: ViewerViewModel,
): ((MediaItem) -> (() -> Unit)?)? {
    if (onThenAndNow == null) return null
    val offered by produceState<Long?>(null, fileId) {
        value = fileId?.takeIf { viewModel.hasThenAndNow(it) }
    }
    return { item -> if (item.fileId == offered) ({ onThenAndNow(item.fileId) }) else null }
}
