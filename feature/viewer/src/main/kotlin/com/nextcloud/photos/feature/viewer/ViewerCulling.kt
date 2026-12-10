/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.model.CullingCommand
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.ui.CullingProblemDialog
import com.nextcloud.photos.core.ui.CullingUiState
import com.nextcloud.photos.core.ui.CullingViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Ratings and flags of the photo shown (SPEC §7.8, as iOS `ViewerCulling`): keys, the menu's Flag and Rating, the
 * mark in a corner and the confirmation. A stack is rated with all its copies, as in the grid.
 */
internal class ViewerCulling(
    val state: CullingUiState,
    val onCommand: (MediaItem, CullingCommand) -> Unit,
    val onUndo: () -> Boolean,
    val onFeedbackDone: (Long) -> Unit,
    val onAutoAdvance: (Boolean) -> Unit,
) {
    /** Own server photos can be rated; others' shared photos only looked at (SH-3). */
    fun rates(item: MediaItem): Boolean = state.available && item.isInOwnFiles
}

/**
 * The viewer's [ViewerCulling], or null where the server keeps no ratings. With auto-advance the next photo shows a
 * moment after a command ([advance]), so the confirmation is seen on the photo it is about (as iOS).
 */
@Composable
internal fun viewerCulling(
    model: CullingViewModel?,
    viewModel: ViewerViewModel,
    leaderId: Long?,
    advance: () -> Unit,
): ViewerCulling? {
    model ?: return null
    val state by model.state.collectAsStateWithLifecycle()
    CullingProblemDialog(state.problem, model::dismissProblem)
    if (!state.available) return null
    val scope = rememberCoroutineScope()
    val currentAdvance by rememberUpdatedState(advance)
    return ViewerCulling(
        state = state,
        onCommand = { item, command ->
            model.apply(command, viewModel.filesOf(leaderId ?: item.fileId))
            if (state.autoAdvance) {
                scope.launch {
                    delay(ADVANCE_DELAY_MS)
                    currentAdvance()
                }
            }
        },
        onUndo = model::undo,
        onFeedbackDone = model::clearFeedback,
        onAutoAdvance = model::setAutoAdvance,
    )
}

/** The confirmation shows on the rated photo first (as iOS). */
private const val ADVANCE_DELAY_MS = 250L
