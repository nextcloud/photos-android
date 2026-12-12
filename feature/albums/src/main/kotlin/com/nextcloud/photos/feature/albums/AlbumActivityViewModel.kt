/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.model.AlbumActivity
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What is new in shared albums and not seen yet (SH-9). */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AlbumActivityViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val albums: AlbumRepository,
) : ViewModel() {
    val activity: StateFlow<List<AlbumActivity>> = accounts.currentAccount.flatMapLatest { account ->
        if (account == null) flowOf(emptyList()) else albums.activity(account.id)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    fun markAllSeen() {
        viewModelScope.launch { accounts.currentAccount.first()?.let { albums.markActivitySeen(it.id) } }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

/**
 * "New in shared albums" in Collections (SH-9, as iOS): a row while something is new, which opens the list; an entry
 * opens its album (which marks it seen), "Mark all as seen" clears the list. Nothing while there is nothing new.
 */
@Composable
fun AlbumActivityRow(
    onOpenAlbum: (Long) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AlbumActivityViewModel = hiltViewModel(),
) {
    val activity by viewModel.activity.collectAsStateWithLifecycle()
    AlbumActivityRow(activity, onOpenAlbum, viewModel::markAllSeen, modifier)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumActivityRow(
    activity: List<AlbumActivity>,
    onOpenAlbum: (Long) -> Unit,
    onMarkAllSeen: () -> Unit,
    modifier: Modifier = Modifier,
    initiallyOpen: Boolean = false,
) {
    var open by rememberSaveable { mutableStateOf(initiallyOpen) }
    if (activity.isEmpty()) return
    ListItem(
        headlineContent = { Text(stringResource(R.string.album_activity_title)) },
        supportingContent = {
            Text(pluralStringResource(R.plurals.album_activity_albums, activity.size, activity.size))
        },
        leadingContent = { Icon(Icons.Outlined.NewReleases, contentDescription = null) },
        trailingContent = { Badge { Text(activity.size.toString()) } },
        modifier = modifier.clickable { open = true },
    )
    if (open) {
        ModalBottomSheet(onDismissRequest = { open = false }) {
            AlbumActivityList(
                activity,
                onOpen = {
                    open = false
                    onOpenAlbum(it)
                },
                onMarkAllSeen = {
                    open = false
                    onMarkAllSeen()
                },
            )
        }
    }
}

/** The entries, newest first, and "Mark all as seen". */
@Composable
fun AlbumActivityList(activity: List<AlbumActivity>, onOpen: (Long) -> Unit, onMarkAllSeen: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.album_activity_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            TextButton(onClick = onMarkAllSeen) { Text(stringResource(R.string.album_activity_mark_seen)) }
        }
        LazyColumn {
            items(activity, key = { it.id }) { entry ->
                ListItem(
                    headlineContent = { Text(entry.title) },
                    supportingContent = { Text(activityText(entry)) },
                    leadingContent = { Icon(Icons.Outlined.PhotoLibrary, contentDescription = null) },
                    modifier = Modifier.clickable { onOpen(entry.albumId) },
                )
            }
        }
    }
}

/** "Bob shared this album with you", "12 new photos". */
@Composable
fun activityText(entry: AlbumActivity): String = when {
    entry.newAlbum && entry.owner != null -> stringResource(R.string.album_activity_shared_by, entry.owner.orEmpty())
    entry.newAlbum -> stringResource(R.string.album_activity_shared)
    else -> pluralStringResource(R.plurals.album_activity_added, entry.added, entry.added)
}
