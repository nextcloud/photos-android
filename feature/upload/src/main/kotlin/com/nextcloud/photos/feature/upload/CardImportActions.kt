/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.upload

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.SubcomposeAsyncImage
import com.nextcloud.photos.core.domain.cardimport.CardGroup
import com.nextcloud.photos.core.domain.cardimport.DestinationPattern
import com.nextcloud.photos.core.model.MediaKind

/** What the card import sheet does. */
data class CardImportActions(
    val onNewOnly: (Boolean) -> Unit = {},
    val onPattern: (String) -> Unit = {},
    val onToggle: (String) -> Unit = {},
    val onToggleAll: () -> Unit = {},
    val onImport: () -> Unit = {},
    val onClose: () -> Unit = {},
)

/** The card import sheet of [viewModel] while a card is open; closes with a note once the files are queued. */
@Composable
fun CardImportHost(viewModel: CardImportViewModel) {
    val current by viewModel.state.collectAsStateWithLifecycle()
    val state = current ?: return
    val context = LocalContext.current
    val resources = LocalResources.current
    LaunchedEffect(state.queued) {
        val queued = state.queued ?: return@LaunchedEffect
        val text = resources.getQuantityString(R.plurals.card_import_queued, queued, queued)
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        viewModel.close()
    }
    Dialog(onDismissRequest = viewModel::close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        CardImportSheet(
            state,
            CardImportActions(
                onNewOnly = viewModel::setNewOnly,
                onPattern = viewModel::setPattern,
                onToggle = viewModel::toggle,
                onToggleAll = viewModel::toggleAll,
                onImport = viewModel::import,
                onClose = viewModel::close,
            ),
        )
    }
}

/**
 * Import from a camera, card or drive (SPEC §7.18.9, as iOS's import sheet): the shots newest first (RAW + JPEG as one
 * tile with a badge), "New items only", the destination pattern with its preview line, and Import.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardImportSheet(state: CardImportState, actions: CardImportActions, modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (state.name.isEmpty()) {
                            stringResource(R.string.card_import_title)
                        } else {
                            stringResource(R.string.card_import_title_from, state.name)
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = actions.onClose) {
                        Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.card_import_close))
                    }
                },
                actions = {
                    if (state.shown.isNotEmpty()) {
                        TextButton(onClick = actions.onToggleAll) {
                            Text(
                                stringResource(
                                    if (state.deselected.isEmpty()) {
                                        R.string.card_import_select_none
                                    } else {
                                        R.string.card_import_select_all
                                    },
                                ),
                            )
                        }
                    }
                },
            )
        },
        bottomBar = { CardImportBar(state, actions) },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                state.scanning ->
                    Progress(pluralStringResource(R.plurals.card_import_reading, state.found, state.found))

                state.failed -> Message(stringResource(R.string.card_import_failed))

                state.groups.isEmpty() -> Message(stringResource(R.string.card_import_empty))

                else -> Column {
                    Options(state, actions)
                    if (state.shown.isEmpty() && !state.checking) {
                        Message(stringResource(R.string.card_import_nothing_new))
                    } else {
                        Shots(state, actions)
                    }
                }
            }
        }
    }
}

@Composable
private fun Options(state: CardImportState, actions: CardImportActions) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(state.newOnly, role = Role.Switch, onValueChange = actions.onNewOnly),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.card_import_new_only), Modifier.weight(1f))
            if (state.checking) CircularProgressIndicator(Modifier.size(20.dp).padding(end = 8.dp))
            Switch(checked = state.newOnly, onCheckedChange = null)
        }
        PatternMenu(state.pattern, actions.onPattern)
    }
}

@Composable
private fun PatternMenu(pattern: DestinationPattern, onPattern: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(
                stringResource(R.string.card_import_folders, pattern.pattern),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DestinationPattern.SUGGESTIONS.forEach { suggestion ->
                DropdownMenuItem(
                    text = { Text(suggestion) },
                    onClick = {
                        open = false
                        onPattern(suggestion)
                    },
                )
            }
        }
    }
}

@Composable
private fun Shots(state: CardImportState, actions: CardImportActions) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(TILE.dp),
        modifier = Modifier.fillMaxSize().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        items(state.shown, key = { it.id }) { group ->
            ShotTile(group, chosen = group.id !in state.deselected, onToggle = { actions.onToggle(group.id) })
        }
    }
}

@Composable
private fun ShotTile(group: CardGroup, chosen: Boolean, onToggle: () -> Unit) {
    val leader = group.leader
    val description = stringResource(
        if (group.hasRaw && group.items.size > 1) R.string.card_import_shot_raw else R.string.card_import_shot,
        leader.name,
    )
    Box(
        Modifier
            .aspectRatio(1f)
            .toggleable(chosen, role = Role.Checkbox, onValueChange = { onToggle() })
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        val fallback = if (leader.kind == MediaKind.VIDEO) Icons.Outlined.Videocam else Icons.Outlined.Image
        SubcomposeAsyncImage(
            model = Uri.parse(leader.id),
            contentDescription = description,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
            loading = { Placeholder(fallback) },
            error = { Placeholder(fallback) },
        )
        if (group.hasRaw) {
            Surface(
                color = Color.Black.copy(alpha = BADGE_ALPHA),
                contentColor = Color.White,
                shape = RoundedCornerShape(4.dp),
                modifier = Modifier.align(Alignment.BottomStart).padding(4.dp),
            ) {
                Text(
                    stringResource(
                        if (group.items.size > 1) R.string.card_import_raw_jpeg else R.string.card_import_raw,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
        Icon(
            if (chosen) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (chosen) MaterialTheme.colorScheme.primary else Color.White,
            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).clip(CircleShape)
                .background(if (chosen) Color.White else Color.Black.copy(alpha = BADGE_ALPHA)),
        )
    }
}

@Composable
private fun Placeholder(icon: ImageVector) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CardImportBar(state: CardImportState, actions: CardImportActions) {
    if (state.scanning || state.failed || state.groups.isEmpty()) return
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp, 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    state.sampleFolder(),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val total = state.groups.sumOf { it.items.size }
                Text(
                    pluralStringResource(R.plurals.card_import_count, total, state.chosenFiles, total),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(onClick = actions.onImport, enabled = state.canImport) {
                Text(stringResource(R.string.card_import_import))
            }
        }
    }
}

@Composable
private fun Progress(text: String) {
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator()
        Text(text, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private const val TILE = 96
private const val BADGE_ALPHA = 0.55f
