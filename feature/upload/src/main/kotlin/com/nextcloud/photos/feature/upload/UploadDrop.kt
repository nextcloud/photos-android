/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.upload

import android.app.Activity
import android.content.Context
import android.view.DragEvent
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.DriveFolderUpload
import androidx.compose.material.icons.outlined.LibraryAdd
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.nextcloud.photos.core.model.AccountId

/**
 * Handles a drop (SPEC §6.6, §7.24): read access to the dropped URIs for this window, then photos and videos of other
 * apps are uploaded (into [albumId] when dropped onto an album), and this app's own photos are given to [onOwnPhotos]
 * (an album adds them; elsewhere they are left alone, they are on the server already).
 *
 * @param permissions asks for read access to the drop's URIs (`Activity.requestDragAndDropPermissions`); the result
 *   gives it back
 * @param ownFromThisWindow this app's photos dragged in this window are taken too (an album card in the list: dragged
 *   from the album open next to it, AL-4); elsewhere only drags from other windows
 */
class DropHandler(
    private val context: Context,
    private val permissions: (DragEvent) -> (() -> Unit),
    private val account: () -> AccountId?,
    private val albumId: Long?,
    private val onOwnPhotos: ((List<Long>) -> Unit)?,
    private val upload: (uris: List<String>, albumId: Long?, onRead: () -> Unit) -> Unit,
    private val ownFromThisWindow: Boolean = false,
) {
    /** Whether to take a drag that starts, and so show the drop highlight. */
    fun accepts(event: DragEvent): Boolean = DropIntake.accepts(
        event.clipDescription,
        ownAccepted = onOwnPhotos != null,
        // A drag's local state reaches only the activity it started in.
        fromThisWindow = !ownFromThisWindow && event.localState != null,
    )

    /** Returns whether the drop was taken. */
    fun drop(event: DragEvent): Boolean {
        val clip = event.clipData ?: return false
        val release = permissions(event)
        val dropped = DropIntake.read(context, clip, account()) { context.contentResolver.getType(it) }
        val own = dropped.own.takeIf { onOwnPhotos != null }.orEmpty()
        if (own.isNotEmpty()) onOwnPhotos?.invoke(own)
        if (dropped.files.isEmpty()) {
            release()
            return own.isNotEmpty()
        }
        upload(dropped.files, albumId, release)
        return true
    }

    companion object {
        /** Read access for this activity, until given back or the activity ends. */
        fun permissionsOf(activity: Activity?): (DragEvent) -> (() -> Unit) = { event ->
            val granted = activity?.requestDragAndDropPermissions(event)
            ({ granted?.release() })
        }
    }
}

/**
 * The app window, the Library or an album as a place to drop photos and videos from other apps and windows (SPEC
 * §6.6, §7.24): highlighted while a drag it takes is over it; a drop uploads (and, onto an album, adds).
 *
 * @param albumId files dropped here are uploaded into this album; this app's own photos are added to it with
 *   [onOwnPhotos]
 * @param folder files dropped here are uploaded into this folder (FS-1) instead of the upload folder
 */
@Composable
fun UploadDropTarget(
    modifier: Modifier = Modifier,
    albumId: Long? = null,
    onOwnPhotos: ((List<Long>) -> Unit)? = null,
    folder: String? = null,
    viewModel: UploadViewModel = hiltViewModel(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val ownPhotos by rememberUpdatedState(onOwnPhotos)
    val handler = remember(viewModel, albumId, folder, activity, onOwnPhotos != null) {
        DropHandler(
            context = context,
            permissions = DropHandler.permissionsOf(activity),
            account = { viewModel.account.value },
            albumId = albumId,
            onOwnPhotos = if (onOwnPhotos != null) ({ ids -> ownPhotos?.invoke(ids) }) else null,
            upload = { uris, album, onRead -> viewModel.uploadDropped(uris, album, onRead, folder) },
        )
    }
    UploadDropZone(
        accepts = handler::accepts,
        onDrop = handler::drop,
        hint = when {
            albumId != null -> DropHint.ALBUM
            folder != null -> DropHint.FOLDER
            else -> DropHint.UPLOAD
        },
        modifier = modifier,
        content = content,
    )
}

/**
 * An album card in the Collections list as a drop target (AL-4, SPEC §7.24): files from other apps are uploaded into
 * the album, this app's photos (also from the album open next to the list) added to it with [onOwnPhotos]. The card is
 * framed while a drag it takes is over it.
 */
@Composable
fun AlbumCardDropTarget(
    albumId: Long,
    onOwnPhotos: (List<Long>) -> Unit,
    viewModel: UploadViewModel,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val ownPhotos by rememberUpdatedState(onOwnPhotos)
    val handler = remember(viewModel, albumId, activity) {
        DropHandler(
            context = context,
            permissions = DropHandler.permissionsOf(activity),
            account = { viewModel.account.value },
            albumId = albumId,
            onOwnPhotos = { ids -> ownPhotos(ids) },
            upload = viewModel::uploadDropped,
            ownFromThisWindow = true,
        )
    }
    UploadDropZone(
        accepts = handler::accepts,
        onDrop = handler::drop,
        hint = DropHint.ALBUM_CARD,
        modifier = modifier,
        content = content,
    )
}

/**
 * A folder card in the Folders views as a drop target (FS-1, SPEC §7.24): photos and videos from other apps are
 * uploaded into the folder. The card is framed while a drag it takes is over it.
 */
@Composable
fun FolderCardDropTarget(
    folder: String,
    viewModel: UploadViewModel,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val handler = remember(viewModel, folder, activity) {
        DropHandler(
            context = context,
            permissions = DropHandler.permissionsOf(activity),
            account = { viewModel.account.value },
            albumId = null,
            onOwnPhotos = null,
            upload = { uris, _, onRead -> viewModel.uploadDropped(uris, onRead = onRead, folder = folder) },
        )
    }
    UploadDropZone(
        accepts = handler::accepts,
        onDrop = handler::drop,
        hint = DropHint.FOLDER_CARD,
        modifier = modifier,
        content = content,
    )
}

/**
 * What the highlight says a drop does; [ALBUM_CARD] and [FOLDER_CARD] are a frame around one card, without the text.
 */
enum class DropHint { UPLOAD, ALBUM, ALBUM_CARD, FOLDER, FOLDER_CARD }

/** A drop target with its highlight; [accepts] decides on a drag when it starts, [onDrop] takes the drop. */
@Composable
fun UploadDropZone(
    accepts: (DragEvent) -> Boolean,
    onDrop: (DragEvent) -> Boolean,
    hint: DropHint,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    var over by remember { mutableStateOf(false) }
    val drop by rememberUpdatedState(onDrop)
    val target = remember {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) {
                over = true
            }

            override fun onExited(event: DragAndDropEvent) {
                over = false
            }

            override fun onEnded(event: DragAndDropEvent) {
                over = false
            }

            override fun onDrop(event: DragAndDropEvent): Boolean {
                over = false
                return drop(event.toAndroidDragEvent())
            }
        }
    }
    Box(modifier.dragAndDropTarget(shouldStartDragAndDrop = { accepts(it.toAndroidDragEvent()) }, target = target)) {
        content()
        if (over) {
            when (hint) {
                DropHint.ALBUM_CARD -> CardDropHighlight(Modifier.matchParentSize())
                DropHint.FOLDER_CARD -> CardDropHighlight(Modifier.matchParentSize(), folder = true)
                else -> DropHighlight(hint, Modifier.fillMaxSize())
            }
        }
    }
}

/**
 * A card under a drag: tinted and framed, with the add icon; TalkBack hears "Drop to add to this album" (or, on a
 * [folder], "Drop to upload to this folder").
 */
@Composable
fun CardDropHighlight(modifier: Modifier = Modifier, folder: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(CORNER.dp)
    val description = stringResource(if (folder) R.string.drop_folder else R.string.drop_album)
    Box(
        modifier
            .background(colors.primary.copy(alpha = CARD_TINT), shape)
            .border(FRAME.dp, colors.primary, shape)
            .semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = description
            },
        contentAlignment = Alignment.Center,
    ) {
        Surface(color = colors.primaryContainer, contentColor = colors.onPrimaryContainer, shape = CircleShape) {
            Icon(
                if (folder) Icons.Outlined.DriveFolderUpload else Icons.Outlined.LibraryAdd,
                contentDescription = null,
                modifier = Modifier.padding(12.dp),
            )
        }
    }
}

/** Over a drop target while something it takes is dragged over it: a tinted frame and what a drop does. */
@Composable
fun DropHighlight(hint: DropHint, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(CORNER.dp)
    Box(
        modifier
            .padding(INSET.dp)
            .background(colors.primary.copy(alpha = TINT), shape)
            .border(FRAME.dp, colors.primary, shape),
        contentAlignment = Alignment.Center,
    ) {
        val (icon: ImageVector, text) = when (hint) {
            DropHint.UPLOAD -> Icons.Outlined.CloudUpload to stringResource(R.string.drop_upload)

            DropHint.ALBUM, DropHint.ALBUM_CARD -> Icons.Outlined.LibraryAdd to stringResource(R.string.drop_album)

            DropHint.FOLDER, DropHint.FOLDER_CARD ->
                Icons.Outlined.DriveFolderUpload to stringResource(R.string.drop_folder)
        }
        Surface(
            color = colors.primaryContainer,
            contentColor = colors.onPrimaryContainer,
            shape = RoundedCornerShape(percent = PILL),
            shadowElevation = 4.dp,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                Icon(icon, contentDescription = null)
                Text(text, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

private const val CORNER = 16
private const val INSET = 8
private const val FRAME = 3
private const val TINT = 0.12f
private const val CARD_TINT = 0.24f
private const val PILL = 50
