/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.upload

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.SdCard
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.model.UploadSummary

/**
 * The upload entry points for a top bar (SPEC §7.17): the transfers indicator while uploads run or some failed, and the
 * Upload menu (photo picker, or the system file picker for files the picker does not show).
 */
@Composable
fun UploadActions(
    onOpenUploads: () -> Unit,
    viewModel: UploadViewModel = hiltViewModel(),
    cardImport: CardImportViewModel = hiltViewModel(),
    libraryImport: LibraryImportViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resolver = context.contentResolver
    val open: (List<Uri>) -> Unit = { uris ->
        viewModel.open(uris.map(Uri::toString), uris.map { resolver.getType(it) }, copy = false)
    }
    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(), open)
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), open)
    // A camera (MTP/PTP), memory card or USB drive: the system's folder picker shows them (SPEC §7.18.9).
    val pickCard = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        tree?.let { cardImport.open(it.toString()) }
    }
    UploadEvents(viewModel)

    TransfersIndicator(state.summary, onClick = onOpenUploads)
    UploadMenuButton(
        onPhotos = {
            pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
        },
        onFiles = { pickFiles.launch(arrayOf(IMAGES, VIDEOS)) },
        onCard = { pickCard.launch(null) },
        onServices = libraryImport::show,
    )
    UploadSheetHost(viewModel)
    CardImportHost(cardImport)
    LibraryImportHost(libraryImport)
}

/** The upload sheet of [viewModel] while it is open (SPEC §7.17). */
@Composable
fun UploadSheetHost(viewModel: UploadViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    state.sheet?.let { sheet ->
        UploadSheet(
            sheet,
            sheetActions(viewModel) {
                // The progress notification needs the permission on Android 13+ (asked once, when it is first used).
                if (needsNotificationPermission(
                        context,
                    )
                ) {
                    askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            },
        )
    }
}

/**
 * "Add from this device" in an album (AL-4): the system photo picker, then the upload sheet with the album chosen;
 * once uploaded, the files are added to it. Returns what starts it for an album id. The sheet shows in
 * [UploadSheetHost] of the same [viewModel].
 */
@Composable
fun rememberAddFromDevice(viewModel: UploadViewModel): (albumId: Long) -> Unit {
    val resolver = LocalContext.current.contentResolver
    var albumId by rememberSaveable { mutableStateOf<Long?>(null) }
    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        val album = albumId
        albumId = null
        viewModel.open(uris.map(Uri::toString), uris.map { resolver.getType(it) }, copy = false, albumId = album)
    }
    return { id ->
        albumId = id
        pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
    }
}

/**
 * "Upload to this folder" in the Folders views (FS-1, SPEC §7.17): the system photo picker, then the upload sheet with
 * the folder chosen. Returns what starts it for a folder path. The sheet shows in [UploadSheetHost] of the same
 * [viewModel].
 */
@Composable
fun rememberUploadToFolder(viewModel: UploadViewModel): (folder: String) -> Unit {
    val resolver = LocalContext.current.contentResolver
    var folder by rememberSaveable { mutableStateOf<String?>(null) }
    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        val target = folder
        folder = null
        viewModel.open(uris.map(Uri::toString), uris.map { resolver.getType(it) }, copy = false, folder = target)
    }
    return { path ->
        folder = path
        pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
    }
}

/** The sheet's callbacks on [viewModel]; [beforeUpload] runs when the user taps Upload. */
fun sheetActions(viewModel: UploadViewModel, beforeUpload: () -> Unit = {}) = UploadSheetActions(
    onAccount = viewModel::chooseAccount,
    onChangeFolder = viewModel::openBrowser,
    onBrowse = viewModel::browse,
    onBrowseUp = viewModel::browseUp,
    onUseFolder = viewModel::useBrowsed,
    onCloseBrowser = viewModel::closeBrowser,
    onChangeAlbum = viewModel::openAlbums,
    onAlbum = viewModel::chooseAlbum,
    onNewAlbum = viewModel::newAlbum,
    onCloseAlbums = viewModel::closeAlbums,
    albumNameError = viewModel::albumNameError,
    onUpload = {
        beforeUpload()
        viewModel.confirm()
    },
    onDismiss = viewModel::dismiss,
)

/** Shows what the queue did with the files as a toast (the sheet is gone by then). */
@Composable
fun UploadEvents(viewModel: UploadViewModel, onEvent: (UploadEvent) -> Unit = {}) {
    val context = LocalContext.current
    val resources = LocalResources.current
    LaunchedEffect(viewModel) {
        viewModel.event.collect { event ->
            val text = when (event) {
                is UploadEvent.Queued -> resources.getQuantityString(R.plurals.upload_queued, event.count, event.count)
                UploadEvent.NothingReadable -> resources.getString(R.string.upload_nothing_readable)
                UploadEvent.NoAccount -> resources.getString(R.string.share_no_account)
            }
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
            onEvent(event)
        }
    }
}

@Composable
fun UploadMenuButton(
    onPhotos: () -> Unit,
    onFiles: () -> Unit,
    modifier: Modifier = Modifier,
    onCard: (() -> Unit)? = null,
    onServices: (() -> Unit)? = null,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box(modifier) {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Outlined.Upload, contentDescription = stringResource(R.string.upload))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.upload_from_photos)) },
                leadingIcon = { Icon(Icons.Outlined.PhotoLibrary, contentDescription = null) },
                onClick = {
                    open = false
                    onPhotos()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.upload_from_files)) },
                leadingIcon = { Icon(Icons.Outlined.FolderOpen, contentDescription = null) },
                onClick = {
                    open = false
                    onFiles()
                },
            )
            onCard?.let { card ->
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.upload_from_card)) },
                    leadingIcon = { Icon(Icons.Outlined.SdCard, contentDescription = null) },
                    onClick = {
                        open = false
                        card()
                    },
                )
            }
            onServices?.let { services ->
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.upload_from_services)) },
                    leadingIcon = { Icon(Icons.Outlined.Download, contentDescription = null) },
                    onClick = {
                        open = false
                        services()
                    },
                )
            }
        }
    }
}

/** Shown only while uploads run (with their progress) or when some failed (as iOS TransfersIndicatorState). */
@Composable
fun TransfersIndicator(summary: UploadSummary, onClick: () -> Unit, modifier: Modifier = Modifier) {
    if (!summary.visible) return
    val description = stringResource(R.string.uploads_indicator, summary.active, summary.failed)
    IconButton(onClick = onClick, modifier = modifier.semantics { contentDescription = description }) {
        Box(contentAlignment = Alignment.Center) {
            if (summary.active > 0) {
                val progress = summary.progress
                if (progress != null) {
                    CircularProgressIndicator(progress = { progress }, modifier = Modifier.size(INDICATOR.dp))
                } else {
                    CircularProgressIndicator(Modifier.size(INDICATOR.dp))
                }
                Icon(Icons.Outlined.CloudUpload, contentDescription = null, modifier = Modifier.size(ICON.dp))
            } else {
                Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}

private fun needsNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED

private const val IMAGES = "image/*"
private const val VIDEOS = "video/*"
private const val INDICATOR = 28
private const val ICON = 16
