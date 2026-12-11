/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.upload

import android.text.format.Formatter
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.designsystem.ThemePreviews
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.Upload
import com.nextcloud.photos.core.model.UploadError
import com.nextcloud.photos.core.model.UploadState

/** The transfers view (SPEC §7.17): uploads with their progress, cancel and try again. */
@Composable
fun UploadsRoute(onBack: () -> Unit, modifier: Modifier = Modifier, viewModel: UploadViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    UploadsScreen(
        uploads = state.uploads,
        onBack = onBack,
        actions = UploadsActions(
            onCancel = viewModel::cancel,
            onRetry = viewModel::retry,
            onRetryFailed = viewModel::retryFailed,
            onCancelAll = viewModel::cancelAll,
            onClearFinished = viewModel::clearFinished,
        ),
        modifier = modifier,
    )
}

data class UploadsActions(
    val onCancel: (Long) -> Unit = {},
    val onRetry: (Long) -> Unit = {},
    val onRetryFailed: () -> Unit = {},
    val onCancelAll: () -> Unit = {},
    val onClearFinished: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UploadsScreen(uploads: List<Upload>, onBack: () -> Unit, actions: UploadsActions, modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.uploads_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.uploads_back),
                        )
                    }
                },
                actions = { UploadsMenu(uploads, actions) },
            )
        },
    ) { padding ->
        if (uploads.isEmpty()) {
            StateMessage(
                icon = Icons.Outlined.CloudUpload,
                title = stringResource(R.string.uploads_empty),
                message = stringResource(R.string.uploads_empty_message),
                modifier = Modifier.padding(padding).fillMaxSize(),
            )
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.padding(padding)) {
                items(uploads, key = { it.id }) { upload -> UploadRow(upload, actions) }
            }
        }
    }
}

@Composable
private fun UploadsMenu(uploads: List<Upload>, actions: UploadsActions) {
    var open by remember { mutableStateOf(false) }
    val anyFinished = uploads.any { it.state.finished }
    val anyFailed = uploads.any { it.state == UploadState.FAILED }
    val anyActive = uploads.any { !it.state.finished }
    if (!anyFinished && !anyActive) return
    IconButton(onClick = { open = true }) {
        Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.uploads_more))
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        if (anyFailed) {
            DropdownMenuItem(text = { Text(stringResource(R.string.uploads_retry_failed)) }, onClick = {
                open = false
                actions.onRetryFailed()
            })
        }
        if (anyActive) {
            DropdownMenuItem(text = { Text(stringResource(R.string.uploads_cancel_all)) }, onClick = {
                open = false
                actions.onCancelAll()
            })
        }
        if (anyFinished) {
            DropdownMenuItem(text = { Text(stringResource(R.string.uploads_clear_finished)) }, onClick = {
                open = false
                actions.onClearFinished()
            })
        }
    }
}

@Composable
private fun UploadRow(upload: Upload, actions: UploadsActions) {
    ListItem(
        headlineContent = { Text(upload.name, maxLines = 1) },
        supportingContent = {
            Column {
                Text(
                    statusText(upload),
                    color = if (upload.state == UploadState.FAILED) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                if (upload.state == UploadState.RUNNING) UploadProgress(upload.progress)
            }
        },
        leadingContent = { StateIcon(upload) },
        trailingContent = { RowAction(upload, actions) },
    )
}

@Composable
private fun statusText(upload: Upload): String {
    val context = LocalContext.current
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    return when (upload.state) {
        UploadState.QUEUED -> stringResource(R.string.uploads_waiting, size(upload.size))
        UploadState.RUNNING -> stringResource(R.string.uploads_progress, size(upload.uploadedBytes), size(upload.size))
        UploadState.DONE -> stringResource(R.string.uploads_done, upload.folder)
        UploadState.CANCELLED -> stringResource(R.string.uploads_cancelled)
        UploadState.FAILED -> stringResource(errorText(upload.error))
    }
}

@Composable
private fun UploadProgress(progress: Float?) {
    val modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
    if (progress != null) {
        LinearProgressIndicator(progress = { progress }, modifier = modifier)
    } else {
        LinearProgressIndicator(modifier)
    }
}

@Composable
private fun StateIcon(upload: Upload) {
    Icon(
        when (upload.state) {
            UploadState.DONE -> Icons.Outlined.CheckCircle
            UploadState.FAILED -> Icons.Outlined.ErrorOutline
            else -> if (upload.isVideo) Icons.Outlined.Videocam else Icons.Outlined.Image
        },
        contentDescription = null,
        tint = when (upload.state) {
            UploadState.DONE -> MaterialTheme.colorScheme.primary
            UploadState.FAILED -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
    )
}

@Composable
private fun RowAction(upload: Upload, actions: UploadsActions) {
    when (upload.state) {
        UploadState.QUEUED, UploadState.RUNNING -> IconButton(onClick = { actions.onCancel(upload.id) }) {
            Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.uploads_cancel))
        }

        UploadState.FAILED -> IconButton(onClick = { actions.onRetry(upload.id) }) {
            Icon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.uploads_retry))
        }

        else -> Unit
    }
}

private fun errorText(error: UploadError?): Int = when (error) {
    UploadError.SOURCE_UNREADABLE -> R.string.uploads_error_source
    UploadError.UNAUTHORIZED -> R.string.uploads_error_unauthorized
    UploadError.QUOTA -> R.string.uploads_error_quota
    UploadError.REJECTED -> R.string.uploads_error_rejected
    UploadError.OTHER, null -> R.string.uploads_error_other
}

private const val MB = 1024L * 1024L

internal val previewUploads = listOf(
    previewUpload(1, "VID_20261205_101500.mp4", 84 * MB, 31 * MB, UploadState.RUNNING),
    previewUpload(2, "IMG_20261205_101200.jpg", 4 * MB, 0, UploadState.QUEUED),
    previewUpload(3, "IMG_20261204_181000.jpg", 3 * MB, 0, UploadState.FAILED, error = UploadError.QUOTA),
    previewUpload(4, "IMG_20261204_180900 (2).jpg", 3 * MB, 3 * MB, UploadState.DONE),
    previewUpload(5, "PXL_20261201_090000.jpg", 2 * MB, 0, UploadState.CANCELLED),
)

@Suppress("LongParameterList")
private fun previewUpload(
    id: Long,
    name: String,
    size: Long,
    uploaded: Long,
    state: UploadState,
    error: UploadError? = null,
) = Upload(
    id = id,
    accountId = AccountId("1"),
    name = name,
    mimeType = if (name.endsWith(".mp4")) "video/mp4" else "image/jpeg",
    size = size,
    uploadedBytes = uploaded,
    state = state,
    folder = "/Photos",
    remotePath = if (state == UploadState.DONE) "/Photos/$name" else null,
    error = error,
    createdAt = id,
)

@ThemePreviews
@Composable
private fun UploadsScreenPreview() {
    PhotosTheme { UploadsScreen(previewUploads, onBack = {}, actions = UploadsActions()) }
}
