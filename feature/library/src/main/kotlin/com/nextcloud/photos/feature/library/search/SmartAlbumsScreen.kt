/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.SavedSearch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.domain.search.SearchDates
import com.nextcloud.photos.core.model.SearchFilter
import com.nextcloud.photos.core.model.SmartAlbum
import com.nextcloud.photos.core.model.SmartCondition
import com.nextcloud.photos.feature.library.R
import java.time.Instant
import java.time.ZoneId

/** Collections › Smart albums (SR-5). */
@Composable
fun SmartAlbumsRoute(
    onOpen: (SmartAlbum) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    selectedId: String? = null,
    viewModel: SmartAlbumsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    SmartAlbumsScreen(
        state = state,
        actions = SmartAlbumsActions(onOpen, onBack, viewModel::rename, viewModel::delete),
        modifier = modifier,
        selectedId = selectedId,
    )
}

/** A smart album's name, once the list on the device is read. */
@Composable
fun smartAlbumName(id: String, viewModel: SmartAlbumsViewModel = hiltViewModel()): String? {
    val state by viewModel.state.collectAsStateWithLifecycle()
    return state.albums.firstOrNull { it.id == id }?.name
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartAlbumsScreen(
    state: SmartAlbumsUiState,
    actions: SmartAlbumsActions,
    modifier: Modifier = Modifier,
    selectedId: String? = null,
) {
    var renaming by remember { mutableStateOf<SmartAlbum?>(null) }
    var deleting by remember { mutableStateOf<SmartAlbum?>(null) }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.smart_albums_title)) },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.library_back))
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                !state.loaded -> Unit

                state.albums.isEmpty() -> StateMessage(
                    icon = Icons.Outlined.SavedSearch,
                    title = stringResource(R.string.smart_albums_empty_title),
                    message = stringResource(R.string.smart_albums_empty_message),
                )

                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(state.albums, key = { it.id }) { album ->
                        SmartAlbumRow(
                            album = album,
                            selected = album.id == selectedId,
                            onOpen = { actions.onOpen(album) },
                            onRename = { renaming = album },
                            onDelete = { deleting = album },
                        )
                    }
                }
            }
        }
    }
    renaming?.let { album ->
        RenameDialog(album.name, onRename = {
            renaming = null
            actions.onRename(album.id, it)
        }, onDismiss = { renaming = null })
    }
    deleting?.let { album ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.smart_album_delete_title, album.name)) },
            text = { Text(stringResource(R.string.smart_album_delete_message)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    actions.onDelete(album.id)
                }) { Text(stringResource(R.string.smart_album_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.search_cancel)) }
            },
        )
    }
}

@Composable
private fun SmartAlbumRow(
    album: SmartAlbum,
    selected: Boolean,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text(album.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(summary(album), maxLines = 2, overflow = TextOverflow.Ellipsis)
        },
        leadingContent = { Icon(Icons.Outlined.SavedSearch, contentDescription = null) },
        trailingContent = {
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Default.MoreVert, stringResource(R.string.smart_album_more, album.name))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.smart_album_rename)) }, onClick = {
                        menu = false
                        onRename()
                    })
                    DropdownMenuItem(text = { Text(stringResource(R.string.smart_album_delete)) }, onClick = {
                        menu = false
                        onDelete()
                    })
                }
            }
        },
        colors = if (selected) {
            ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        } else {
            ListItemDefaults.colors()
        },
        modifier = Modifier.clickable(onClick = onOpen),
    )
}

@Composable
private fun RenameDialog(current: String, onRename: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.smart_album_rename)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text(stringResource(R.string.search_smart_album_name)) },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onRename(name) }, enabled = name.isNotBlank()) {
                Text(stringResource(R.string.search_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.search_cancel)) } },
    )
}

/** What the album's rule asks for, in words: "Anna · Lisbon · 2023 · Videos". */
@Suppress("CyclomaticComplexMethod") // one branch per kind of condition
@Composable
private fun summary(album: SmartAlbum): String {
    val locale = LocalConfiguration.current.locales[0]
    val zone = ZoneId.systemDefault()
    val favourites = stringResource(R.string.search_chip_favorites)
    val videos = stringResource(R.string.search_chip_videos)
    val photos = stringResource(R.string.search_chip_photos)
    val more = stringResource(R.string.smart_album_other_conditions)
    val parts = album.rule.conditions.map { condition ->
        when (condition) {
            is SmartCondition.Person -> condition.name

            is SmartCondition.Place -> condition.name

            is SmartCondition.Tag -> condition.name

            is SmartCondition.Album -> condition.name

            is SmartCondition.Text -> "“${condition.text}”"

            is SmartCondition.Name -> "“${condition.text}”"

            is SmartCondition.Folder -> condition.path

            SmartCondition.Favorite -> favourites

            is SmartCondition.MediaType -> when (condition.type) {
                "video" -> videos
                "photo" -> photos
                else -> more
            }

            is SmartCondition.DateRange -> SearchDates.label(dateRange(condition, zone), locale)

            is SmartCondition.Camera -> condition.text

            is SmartCondition.Lens -> condition.text

            else -> more
        }
    }
    return parts.distinct().joinToString(" · ")
}

private fun dateRange(condition: SmartCondition.DateRange, zone: ZoneId): SearchFilter.DateRange {
    val start = Instant.ofEpochMilli((condition.start * MILLIS).toLong()).atZone(zone).toLocalDate()
    val end = Instant.ofEpochMilli((condition.end * MILLIS).toLong()).atZone(zone).toLocalDate()
    return SearchFilter.DateRange(start, if (end > start) end else start.plusDays(1))
}

private const val MILLIS = 1000.0
