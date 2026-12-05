/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui

import android.Manifest
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Share, save and offline for a screen: call [share], [save], [makeOffline] or [removeOffline] with file ids; progress
 * and results are shown here. Without [canShare] (external sharing turned off by the device's management, SPEC §5.1)
 * share actions and dragging photos out to other apps are hidden.
 */
class MediaActions internal constructor(
    private val viewModel: MediaActionsViewModel,
    val canShare: Boolean,
    private val saveWithPermission: (List<Long>) -> Unit,
) {
    fun share(fileIds: List<Long>) = viewModel.share(fileIds)

    fun save(fileIds: List<Long>) = saveWithPermission(fileIds)

    fun makeOffline(fileIds: List<Long>) = viewModel.makeOffline(fileIds)

    fun removeOffline(fileIds: List<Long>) = viewModel.removeOffline(fileIds)
}

/** "3 items saved …", "3 items will be available offline", or null. */
@Composable
private fun resultText(state: MediaActionsState): String? {
    state.saved?.let { return pluralStringResource(R.plurals.media_saved, it, it) }
    val count = state.offline ?: return null
    return if (count > 0) {
        pluralStringResource(R.plurals.media_offline_added, count, count)
    } else {
        pluralStringResource(R.plurals.media_offline_removed, -count, -count)
    }
}

/**
 * Share sheet and "Save to device" with a progress dialog while originals download.
 * @param onMessage shows a short message (snackbar), for example "3 items saved"
 */
@Composable
fun rememberMediaActions(
    onMessage: (String) -> Unit,
    viewModel: MediaActionsViewModel = hiltViewModel(),
): MediaActions {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Android 9 and older need the storage permission to write to MediaStore.
    var pendingSave by remember { mutableStateOf<List<Long>?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        pendingSave?.let { if (granted) viewModel.save(it) }
        pendingSave = null
    }
    val shareTitle = stringResource(R.string.media_share_title)
    val failedText = stringResource(R.string.media_failed)
    val savedText = resultText(state)
    LaunchedEffect(state.share) {
        val request = state.share ?: return@LaunchedEffect
        val intent = if (request.uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, request.uris.first())
        } else {
            Intent(
                Intent.ACTION_SEND_MULTIPLE,
            ).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(request.uris))
        }
        intent.type = request.mimeType
        intent.clipData = ClipData.newRawUri(null, request.uris.first()).apply {
            request.uris.drop(1).forEach { addItem(ClipData.Item(it)) }
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(intent, shareTitle))
        viewModel.consumed()
    }
    LaunchedEffect(savedText, state.failed) {
        when {
            savedText != null -> onMessage(savedText)
            state.failed -> onMessage(failedText)
            else -> return@LaunchedEffect
        }
        viewModel.consumed()
    }
    state.preparing?.let { preparing ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text(pluralStringResource(R.plurals.media_preparing, preparing.total, preparing.total)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinearProgressIndicator(progress = { preparing.progress })
                    Text(stringResource(R.string.media_progress, preparing.done + 1, preparing.total))
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = viewModel::cancel) { Text(stringResource(R.string.media_cancel)) } },
        )
    }
    return MediaActions(viewModel, state.shareAllowed) { ids ->
        val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            pendingSave = ids
            permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            viewModel.save(ids)
        }
    }
}
