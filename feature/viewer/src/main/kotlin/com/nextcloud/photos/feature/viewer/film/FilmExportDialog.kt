/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.film

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.feature.viewer.R

/**
 * The video export of a film (as iOS's export sheet): what it is made of (1080p, the style and the music), progress
 * with Cancel, then Share…, Save to device and Done.
 */
@Composable
internal fun FilmExportDialog(
    state: FilmExportState,
    details: String,
    onShare: () -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
) {
    if (state == FilmExportState.Idle) return
    AlertDialog(
        onDismissRequest = { if (state !is FilmExportState.Running) onClose() },
        title = { Text(stringResource(R.string.film_export_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(details, style = MaterialTheme.typography.bodyMedium)
                when (state) {
                    is FilmExportState.Running -> {
                        Text(stringResource(R.string.film_export_running))
                        LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
                    }

                    is FilmExportState.Done ->
                        Text(stringResource(if (state.saved) R.string.film_export_saved else R.string.film_export_done))

                    FilmExportState.Failed -> Text(stringResource(R.string.film_export_failed))

                    FilmExportState.Idle -> Unit
                }
            }
        },
        confirmButton = {
            if (state is FilmExportState.Done) {
                TextButton(onClick = onShare) { Text(stringResource(R.string.film_export_share)) }
            }
        },
        dismissButton = {
            when (state) {
                is FilmExportState.Running ->
                    TextButton(onClick = onClose) { Text(stringResource(R.string.film_export_cancel)) }

                is FilmExportState.Done -> {
                    if (!state.saved) {
                        TextButton(onClick = onSave) { Text(stringResource(R.string.film_export_save)) }
                    }
                    TextButton(onClick = onClose) { Text(stringResource(R.string.film_export_close)) }
                }

                else -> TextButton(onClick = onClose) { Text(stringResource(R.string.film_export_close)) }
            }
        },
    )
}
