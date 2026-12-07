/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.domain.sharing.PublicLinkAvailability
import com.nextcloud.photos.core.model.AlbumCollaborator
import kotlinx.coroutines.launch

/** "Share album" (SPEC §7.6 SH-1, SH-2): people and groups of this server, and one public link. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumShareSheet(albumId: Long, onDismiss: () -> Unit, viewModel: AlbumShareViewModel = hiltViewModel()) {
    LaunchedEffect(albumId) { viewModel.open(albumId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val shareTitle = stringResource(R.string.albums_share_link)
    var confirmRemove by remember { mutableStateOf<AlbumCollaborator?>(null) }
    confirmRemove?.let { collaborator ->
        RemoveCollaboratorDialog(
            collaborator,
            onConfirm = { viewModel.remove(collaborator) },
            onDismiss = { confirmRemove = null },
        )
    }
    // Fully open: the search field and its results need the room (and the keyboard pushes a half sheet away).
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        AlbumShareContent(
            state = state,
            actions = AlbumShareActions(
                onQuery = viewModel::setQuery,
                onAdd = viewModel::add,
                onRemove = { confirmRemove = it },
                onLink = viewModel::setLink,
                onCopyLink = { link ->
                    scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(state.albumName, link))) }
                },
                onShareLink = { link ->
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link)
                    context.startActivity(Intent.createChooser(send, shareTitle))
                },
                onRetry = viewModel::reload,
            ),
        )
    }
}

/** The sheet's content; stateless for previews and screenshots. */
@Composable
fun AlbumShareContent(state: AlbumShareUiState, actions: AlbumShareActions, modifier: Modifier = Modifier) {
    LazyColumn(modifier.fillMaxWidth().navigationBarsPadding().testTag(ALBUM_SHARE_LIST_TAG)) {
        item {
            Text(
                stringResource(R.string.albums_share_title, state.albumName),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() },
            )
        }
        when (state.status) {
            AlbumShareUiState.Status.LOADING -> item {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }

            AlbumShareUiState.Status.WAITING_FOR_SYNC -> item {
                Note(stringResource(R.string.albums_share_waiting))
            }

            AlbumShareUiState.Status.FAILED -> item {
                Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
                    Text(stringResource(R.string.albums_share_failed), style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = actions.onRetry, modifier = Modifier.padding(top = 12.dp)) {
                        Text(stringResource(R.string.albums_share_retry))
                    }
                }
            }

            AlbumShareUiState.Status.READY -> {
                peopleSection(state, actions)
                item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
                linkSection(state, actions)
            }
        }
    }
}

private fun LazyListScope.peopleSection(state: AlbumShareUiState, actions: AlbumShareActions) {
    item { SectionHeader(stringResource(R.string.albums_share_people)) }
    item {
        OutlinedTextField(
            value = state.query,
            onValueChange = actions.onQuery,
            label = { Text(stringResource(R.string.albums_share_search)) },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            singleLine = true,
            enabled = !state.working,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        )
    }
    if (state.working) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) }
    resultItems(state, actions)
    if (state.people.isEmpty()) {
        item { Note(stringResource(R.string.albums_share_nobody)) }
    } else if (state.results.isNotEmpty()) {
        item { SectionHeader(stringResource(R.string.albums_share_shared_with)) }
    }
    sharedItems(state, actions)
    state.changeFailed?.let { failure ->
        item {
            Text(
                stringResource(
                    when (failure) {
                        AlbumShareUiState.ChangeFailure.OFFLINE -> R.string.albums_share_offline
                        AlbumShareUiState.ChangeFailure.REFUSED -> R.string.albums_share_refused
                    },
                ),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
        }
    }
    item { Note(stringResource(R.string.albums_share_people_note)) }
}

private fun LazyListScope.resultItems(state: AlbumShareUiState, actions: AlbumShareActions) {
    items(state.results, key = { "result:" + it.key }) { sharee ->
        val shared = state.isShared(sharee)
        ListItem(
            headlineContent = { Text(sharee.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            supportingContent = if (sharee.label != sharee.id) {
                { Text(sharee.id, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            } else {
                null
            },
            leadingContent = { CollaboratorIcon(sharee) },
            trailingContent = {
                if (shared) {
                    Box(Modifier.size(TRAILING_SIZE), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Check, contentDescription = stringResource(R.string.albums_share_added))
                    }
                } else {
                    IconButton(onClick = { actions.onAdd(sharee) }, enabled = !state.working) {
                        Icon(
                            Icons.Outlined.Add,
                            contentDescription = stringResource(R.string.albums_share_add, sharee.label),
                        )
                    }
                }
            },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        )
    }
}

private fun LazyListScope.sharedItems(state: AlbumShareUiState, actions: AlbumShareActions) {
    items(state.people, key = { "shared:" + it.key }) { collaborator ->
        ListItem(
            headlineContent = { Text(collaborator.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            supportingContent = {
                Text(
                    stringResource(
                        if (collaborator.type == AlbumCollaborator.Type.GROUP) {
                            R.string.albums_share_group
                        } else {
                            R.string.albums_share_user
                        },
                    ),
                )
            },
            leadingContent = { CollaboratorIcon(collaborator) },
            trailingContent = {
                IconButton(onClick = { actions.onRemove(collaborator) }, enabled = !state.working) {
                    Icon(
                        Icons.Outlined.RemoveCircleOutline,
                        contentDescription = stringResource(R.string.albums_share_remove, collaborator.label),
                    )
                }
            },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        )
    }
}

private fun LazyListScope.linkSection(state: AlbumShareUiState, actions: AlbumShareActions) {
    val available = state.linkAvailability == PublicLinkAvailability.AVAILABLE
    val hasLink = state.sharing?.linkToken != null
    // A link that exists can always be removed, also where no new one may be made.
    if (available || hasLink) {
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.albums_share_public_link)) },
                leadingContent = { Icon(Icons.Outlined.Link, contentDescription = null) },
                trailingContent = {
                    Switch(
                        checked = hasLink,
                        onCheckedChange = actions.onLink,
                        enabled = !state.working && (available || hasLink),
                    )
                },
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            )
        }
    } else {
        item { SectionHeader(stringResource(R.string.albums_share_public_link)) }
    }
    val link = state.link
    if (available && link != null) {
        item { LinkDetails(link, state.unencrypted, actions.onCopyLink, actions.onShareLink) }
    }
    if (!available) {
        item { Note(state.linkAvailability.reason()) }
    } else {
        item { Note(stringResource(R.string.albums_share_link_note)) }
    }
}

/** A public link with Copy, Share and its QR code (SH-2, also for a quick share, SH-4). */
@Composable
internal fun LinkDetails(link: String, unencrypted: Boolean, onCopy: (String) -> Unit, onShare: (String) -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SelectionContainer {
            Text(link, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
        if (unencrypted) {
            Text(
                stringResource(R.string.albums_share_http),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { onCopy(link) }) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.albums_share_copy), modifier = Modifier.padding(start = 8.dp))
            }
            OutlinedButton(onClick = { onShare(link) }) {
                Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.albums_share_link), modifier = Modifier.padding(start = 8.dp))
            }
        }
        QrCode(
            link,
            contentDescription = stringResource(R.string.albums_share_qr),
            modifier = Modifier.size(QR_SIZE),
        )
    }
}

@Composable
internal fun PublicLinkAvailability.reason(): String = stringResource(
    when (this) {
        PublicLinkAvailability.AVAILABLE -> R.string.albums_share_link_note
        PublicLinkAvailability.TURNED_OFF_BY_ORGANIZATION -> R.string.albums_share_link_managed
        PublicLinkAvailability.TURNED_OFF_ON_SERVER -> R.string.albums_share_link_server_off
        PublicLinkAvailability.PROTECTION_REQUIRED -> R.string.albums_share_link_protection
    },
)

@Composable
private fun CollaboratorIcon(collaborator: AlbumCollaborator) {
    Icon(
        if (collaborator.type == AlbumCollaborator.Type.GROUP) Icons.Outlined.Group else Icons.Outlined.Person,
        contentDescription = null,
    )
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 4.dp).semantics { heading() },
    )
}

@Composable
internal fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
    )
}

/** "Stop sharing with Bob?" — the photos Bob added leave the album (the server removes them). */
@Composable
fun RemoveCollaboratorDialog(collaborator: AlbumCollaborator, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.albums_share_remove_title, collaborator.label)) },
        text = {
            Text(
                stringResource(
                    if (collaborator.type == AlbumCollaborator.Type.GROUP) {
                        R.string.albums_share_remove_group_message
                    } else {
                        R.string.albums_share_remove_message
                    },
                ),
            )
        },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) { Text(stringResource(R.string.albums_share_stop)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.albums_cancel)) } },
    )
}

/** The sheet's list, for tests that scroll it. */
const val ALBUM_SHARE_LIST_TAG = "albumShareList"

private val QR_SIZE = 160.dp
private val TRAILING_SIZE = 48.dp
