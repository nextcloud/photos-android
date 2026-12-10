/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui

import android.Manifest
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Share, save, export, "Open with" and offline for a screen: call them with file ids; progress and results are shown
 * here (SPEC §7.3, §7.19, §7.24). Without [canShare] (external sharing turned off by the device's management, SPEC
 * §5.1) Share, "Open with" and dragging photos out to other apps are hidden.
 */
class MediaActions internal constructor(
    private val viewModel: MediaActionsViewModel,
    val canShare: Boolean,
    private val saveWithPermission: (List<Long>) -> Unit,
    private val chooseFolder: (List<Long>) -> Unit,
) {
    fun share(fileIds: List<Long>) = viewModel.share(fileIds)

    fun save(fileIds: List<Long>) = saveWithPermission(fileIds)

    /** Asks for a folder (system folder picker), then copies the originals into it. */
    fun export(fileIds: List<Long>) = chooseFolder(fileIds)

    fun openWith(fileId: Long) = viewModel.openWith(fileId)

    /** "Use as…": wallpaper, contact photo (VW-7A). */
    fun useAs(fileId: Long) = viewModel.useAs(fileId)

    fun makeOffline(fileIds: List<Long>) = viewModel.makeOffline(fileIds)

    fun removeOffline(fileIds: List<Long>) = viewModel.removeOffline(fileIds)
}

/** "3 items saved …", "3 items exported", "3 items will be available offline", or null. */
@Composable
private fun resultText(state: MediaActionsState): String? {
    state.saved?.let { return pluralStringResource(R.plurals.media_saved, it, it) }
    state.exported?.let { return pluralStringResource(R.plurals.media_exported, it, it) }
    val count = state.offline ?: return null
    return if (count > 0) {
        pluralStringResource(R.plurals.media_offline_added, count, count)
    } else {
        pluralStringResource(R.plurals.media_offline_removed, -count, -count)
    }
}

/**
 * The intent for "Open with" (SPEC §7.24): `ACTION_VIEW` of the original with read access, in a chooser without this
 * app's own viewer for local files. Null when no other app can open it.
 */
fun openWithIntent(context: Context, request: OpenRequest, title: String): Intent? {
    val view = Intent(Intent.ACTION_VIEW)
        .setDataAndType(request.uri, request.mimeType)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    view.clipData = ClipData.newRawUri(null, request.uri)
    @Suppress("DEPRECATION") // the flags overload needs API 33
    val handlers = context.packageManager.queryIntentActivities(view, PackageManager.MATCH_DEFAULT_ONLY)
    val (own, others) = handlers.partition { it.activityInfo.packageName == context.packageName }
    if (others.isEmpty()) return null
    val excluded = own.map { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
    return Intent.createChooser(view, title).apply {
        if (excluded.isNotEmpty()) putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, excluded.toTypedArray())
    }
}

/**
 * The intent for "Use as" (VW-7A): `ACTION_ATTACH_DATA` of the original with read access, in a chooser (the system's
 * wallpaper picker, contacts, launchers). Null when no app takes it.
 */
fun useAsIntent(context: Context, request: OpenRequest, title: String): Intent? {
    val attach = Intent(Intent.ACTION_ATTACH_DATA)
        .setDataAndType(request.uri, request.mimeType)
        .putExtra(EXTRA_MIME_TYPE, request.mimeType)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    attach.clipData = ClipData.newRawUri(null, request.uri)
    @Suppress("DEPRECATION") // the flags overload needs API 33
    val handlers = context.packageManager.queryIntentActivities(attach, PackageManager.MATCH_DEFAULT_ONLY)
    if (handlers.none { it.activityInfo.packageName != context.packageName }) return null
    return Intent.createChooser(attach, title)
}

/** What the system gallery adds for "Use as" (some wallpaper pickers read it). */
private const val EXTRA_MIME_TYPE = "mimeType"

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
    // "Export to folder": the folder first, then the downloads.
    var pendingExport by rememberSaveable { mutableStateOf<ArrayList<Long>?>(null) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val ids = pendingExport
        pendingExport = null
        if (tree != null && ids != null) viewModel.export(tree, ids)
    }
    MediaHandOffs(state, viewModel, onMessage)
    state.preparing?.let { PreparingDialog(it, onCancel = viewModel::cancel) }
    val chooseFolder: (List<Long>) -> Unit = { ids ->
        pendingExport = ArrayList(ids)
        folder.launch(null)
    }
    val saveWithPermission: (List<Long>) -> Unit = { ids ->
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
    return MediaActions(viewModel, state.shareAllowed, saveWithPermission, chooseFolder)
}

/** Hands shared and opened originals to other apps, and tells what save and export did. */
@Composable
private fun MediaHandOffs(state: MediaActionsState, viewModel: MediaActionsViewModel, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val shareTitle = stringResource(R.string.media_share_title)
    val openTitle = stringResource(R.string.media_open_with)
    val noAppText = stringResource(R.string.media_no_app)
    val failedText = stringResource(R.string.media_failed)
    val savedText = resultText(state)
    LaunchedEffect(state.share) {
        val request = state.share ?: return@LaunchedEffect
        context.startActivity(Intent.createChooser(shareIntent(request), shareTitle))
        viewModel.consumed()
    }
    val useTitle = stringResource(R.string.media_use_as)
    LaunchedEffect(state.use) {
        val request = state.use ?: return@LaunchedEffect
        val intent = useAsIntent(context, request, useTitle)
        if (intent == null) onMessage(noAppText) else context.startActivity(intent)
        viewModel.consumed()
    }
    LaunchedEffect(state.open) {
        val request = state.open ?: return@LaunchedEffect
        val intent = openWithIntent(context, request, openTitle)
        if (intent == null) onMessage(noAppText) else context.startActivity(intent)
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
}

private fun shareIntent(request: ShareRequest): Intent {
    val intent = if (request.uris.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, request.uris.first())
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(request.uris))
    }
    intent.type = request.mimeType
    intent.clipData = ClipData.newRawUri(null, request.uris.first()).apply {
        request.uris.drop(1).forEach { addItem(ClipData.Item(it)) }
    }
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    return intent
}

/** While originals download: progress and Cancel. */
@Composable
private fun PreparingDialog(preparing: Preparing, onCancel: () -> Unit) {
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
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.media_cancel)) } },
    )
}
