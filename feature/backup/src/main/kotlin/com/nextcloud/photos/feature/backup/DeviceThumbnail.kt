/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.backup

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.nextcloud.photos.core.model.BackupLedgerItem

/**
 * Draws the picture of a device photo (the app's image loader: MediaStore's thumbnail). Previews and tests draw
 * nothing.
 */
fun interface DeviceThumbnail {
    @Composable
    fun Draw(item: BackupLedgerItem, modifier: Modifier)
}
