/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.backup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.model.BackupLedgerItem

/**
 * The app's question before "Delete from this phone" of one device photo (as iOS §21.1.1): whether it is on the
 * server, and where it goes. Android asks once more after it.
 *
 * @param trash it goes to the system's trash (Android 11+) instead of being deleted
 */
@Composable
fun DeviceDeleteDialog(
    item: BackupLedgerItem,
    trash: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = modifier,
        title = { Text(stringResource(R.string.device_delete_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(
                        if (item.state.isOnServer) {
                            R.string.device_delete_backed_up
                        } else {
                            R.string.device_delete_not_backed_up
                        },
                    ),
                )
                Text(stringResource(if (trash) R.string.device_delete_trash else R.string.device_delete_permanent))
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.device_delete)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.free_up_cancel)) } },
    )
}
