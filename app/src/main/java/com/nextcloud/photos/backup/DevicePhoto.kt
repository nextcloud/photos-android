/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.backup

import android.content.ContentUris
import android.os.Build
import android.provider.MediaStore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.feature.backup.DevicePhotoViewModel
import com.nextcloud.photos.feature.backup.badgeText
import com.nextcloud.photos.feature.backup.failureReason
import com.nextcloud.photos.feature.viewer.LocalFile
import com.nextcloud.photos.feature.viewer.LocalFileScreen
import com.nextcloud.photos.feature.backup.R as BackupR

/**
 * A device photo that is not backed up yet, opened from the Library or "Not backed up yet" (SPEC §7.18.7): the photo
 * (zoomable) or the video from MediaStore, with its backup state and "Back up now".
 */
@Composable
fun DevicePhotoRoute(mediaStoreId: Long, onClose: () -> Unit, viewModel: DevicePhotoViewModel = hiltViewModel()) {
    LaunchedEffect(mediaStoreId) { viewModel.show(mediaStoreId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val item = state.item
    if (!state.loaded) return
    if (item == null) {
        // The file left the device or its folder is no longer backed up.
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val file = item.localFile()
    val status = if (item.state == BackupState.FAILED) {
        stringResource(BackupR.string.backup_item_failed) + " · " + stringResource(failureReason(item.lastError))
    } else {
        stringResource(badgeText(item))
    }
    LocalFileScreen(
        file = file,
        image = { modifier ->
            AsyncImage(
                model = file.uri,
                contentDescription = file.name,
                contentScale = ContentScale.Fit,
                modifier = modifier,
            )
        },
        onClose = onClose,
        onUpload = viewModel::backUpNow.takeUnless { item.state.isOnServer || item.state == BackupState.UPLOADING },
        subtitle = status,
        uploadLabel = stringResource(BackupR.string.backup_run_now),
    )
}

private fun BackupLedgerItem.localFile(): LocalFile {
    val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    val collection = when {
        modern && video -> MediaStore.Video.Media.getContentUri(volume)
        modern -> MediaStore.Images.Media.getContentUri(volume)
        video -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        else -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    }
    val uri = ContentUris.withAppendedId(collection, requireNotNull(mediaStoreId))
    return LocalFile(uri.toString(), displayName, mimeType ?: if (video) "video/*" else "image/*")
}
