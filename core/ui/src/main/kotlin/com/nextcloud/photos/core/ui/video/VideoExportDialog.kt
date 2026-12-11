/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui.video

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.ui.R

/**
 * A video export (as iOS's export sheets): [details] (what it is made of), progress with Cancel, then Share…, Save to
 * device, Save to Nextcloud and Done; nothing while idle.
 */
@Composable
fun VideoExportDialog(
    state: VideoExportState,
    onShare: () -> Unit,
    onSave: () -> Unit,
    onSaveToNextcloud: () -> Unit,
    onClose: () -> Unit,
    details: String? = null,
) {
    if (state == VideoExportState.Idle) return
    AlertDialog(
        onDismissRequest = { if (state !is VideoExportState.Running) onClose() },
        title = { Text(stringResource(R.string.video_export_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                details?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                when (state) {
                    is VideoExportState.Running -> {
                        Text(stringResource(R.string.video_export_running))
                        LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
                    }

                    is VideoExportState.Done -> {
                        val done = if (state.saved) R.string.video_export_saved else R.string.video_export_done
                        Text(stringResource(done))
                        state.uploadingTo?.let { Text(stringResource(R.string.video_export_uploading, it)) }
                    }

                    VideoExportState.Failed -> Text(stringResource(R.string.video_export_failed))

                    VideoExportState.Idle -> Unit
                }
            }
        },
        confirmButton = {
            if (state is VideoExportState.Done) {
                TextButton(onClick = onShare) { Text(stringResource(R.string.video_export_share)) }
            }
        },
        dismissButton = {
            when (state) {
                is VideoExportState.Running ->
                    TextButton(onClick = onClose) { Text(stringResource(R.string.video_export_cancel)) }

                is VideoExportState.Done -> DoneButtons(state, onSave, onSaveToNextcloud, onClose)

                else -> TextButton(onClick = onClose) { Text(stringResource(R.string.video_export_close)) }
            }
        },
    )
}

/** Save to device, Save to Nextcloud (until it is being uploaded) and Done. */
@Composable
private fun DoneButtons(
    state: VideoExportState.Done,
    onSave: () -> Unit,
    onSaveToNextcloud: () -> Unit,
    onClose: () -> Unit,
) {
    if (!state.saved) {
        TextButton(onClick = onSave) { Text(stringResource(R.string.video_export_save)) }
    }
    if (state.uploadingTo == null) {
        TextButton(onClick = onSaveToNextcloud) { Text(stringResource(R.string.video_export_save_to_nextcloud)) }
    }
    TextButton(onClick = onClose) { Text(stringResource(R.string.video_export_close)) }
}

/** [VideoExportDialog] for [viewModel]'s export, with the share sheet. */
@Composable
fun VideoExportDialog(viewModel: VideoExportViewModel, details: String? = null) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val share = stringResource(R.string.video_export_share)
    VideoExportDialog(
        state = state,
        onShare = {
            (state as? VideoExportState.Done)?.let { done ->
                context.startActivity(viewModel.shareIntent(done.file, share))
            }
        },
        onSave = viewModel::save,
        onSaveToNextcloud = viewModel::saveToNextcloud,
        onClose = viewModel::close,
        details = details,
    )
}
