/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.home

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Tab
import androidx.tv.material3.TabRow
import androidx.tv.material3.Text
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.tv.R
import com.nextcloud.photos.tv.ui.TvMessage
import java.text.DateFormat
import java.util.Date

/** Where a card on Home leads (the screens behind them come with the TV's browsing, SPEC §9). */
sealed interface TvTarget {
    data class Memory(val id: String) : TvTarget

    data class Album(val id: Long) : TvTarget

    /** A photo of a shelf, to open in the viewer among the shelf's photos. */
    data class Photo(val shelf: TvShelf, val fileId: Long) : TvTarget

    /** "Show All" of a photo shelf. */
    data class All(val shelf: TvShelf) : TvTarget

    /** The results of a search, its chips as `SearchFilter.encode` writes them. */
    data class Search(val filters: String) : TvTarget
}

enum class TvShelf { FAVORITES, RECENT }

data class TvHomeActions(
    val onOpen: (TvTarget) -> Unit = {},
    val onSyncNow: () -> Unit = {},
    val onLogOut: () -> Unit = {},
    /** The family slideshow of the chosen album (TV-6). */
    val onPlayFamily: () -> Unit = {},
    val onNextInterval: () -> Unit = {},
    val onToggleClock: () -> Unit = {},
    val onStopFamily: () -> Unit = {},
    /** Settings › Accounts: show another account's photos. */
    val onSwitchAccount: (AccountId) -> Unit = {},
    /** Settings › Accounts › Add account: the login, with Cancel back here. */
    val onAddAccount: () -> Unit = {},
)

private enum class TvTab(val title: Int) {
    HOME(R.string.tv_tab_home),
    ALBUMS(R.string.tv_tab_albums),
    SEARCH(R.string.tv_tab_search),
    SETTINGS(R.string.tv_tab_settings),
}

/** The TV's main screen (SPEC §9, as iOS TV-2): tabs Home, Albums, Search (not on iOS) and Settings. */
@Composable
fun TvHomeScreen(
    state: TvHomeUiState,
    actions: TvHomeActions,
    initialTab: Int = 0,
    search: @Composable () -> Unit = {},
) {
    var tab by rememberSaveable { mutableIntStateOf(initialTab) }
    Column(Modifier.fillMaxSize().padding(top = 24.dp)) {
        TabRow(selectedTabIndex = tab, modifier = Modifier.padding(horizontal = EDGE.dp)) {
            TvTab.entries.forEachIndexed { index, entry ->
                Tab(selected = tab == index, onFocus = { tab = index }, onClick = { tab = index }) {
                    Text(
                        stringResource(entry.title),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
        }
        Box(Modifier.fillMaxSize()) {
            when (TvTab.entries[tab]) {
                TvTab.HOME -> Home(state, actions)
                TvTab.ALBUMS -> Albums(state, actions)
                TvTab.SEARCH -> search()
                TvTab.SETTINGS -> Settings(state, actions)
            }
        }
    }
}

@Composable
private fun Home(state: TvHomeUiState, actions: TvHomeActions) {
    if (state.isEmpty) {
        // The first sync is still running, or the library is empty.
        val first = state.sync.running || !state.loaded
        TvMessage(
            title = stringResource(if (first) R.string.tv_home_first_sync else R.string.tv_home_empty),
            text = stringResource(if (first) R.string.tv_home_first_sync_message else R.string.tv_home_empty_message),
        )
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(32.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        state.familyAlbum?.let { album ->
            item(key = "family") { FamilyBanner(album, actions.onPlayFamily) }
        }
        if (state.memories.isNotEmpty()) {
            item {
                Shelf(stringResource(R.string.tv_shelf_memories)) {
                    items(state.memories, key = { it.id }) { memory ->
                        MemoryCard(memory) { actions.onOpen(TvTarget.Memory(memory.id)) }
                    }
                }
            }
        }
        photoShelf(R.string.tv_shelf_favorites, TvShelf.FAVORITES, state.favorites, actions)
        albumShelf(R.string.tv_shelf_albums, state.albums, actions)
        albumShelf(R.string.tv_shelf_shared_albums, state.sharedAlbums, actions)
        photoShelf(R.string.tv_shelf_recent, TvShelf.RECENT, state.recent, actions)
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.photoShelf(
    title: Int,
    shelf: TvShelf,
    photos: List<TimelineEntry>,
    actions: TvHomeActions,
) {
    if (photos.isEmpty()) return
    item(key = shelf.name) {
        Shelf(stringResource(title), onShowAll = { actions.onOpen(TvTarget.All(shelf)) }) {
            items(photos, key = { it.fileId }) { photo ->
                PhotoCard(photo) { actions.onOpen(TvTarget.Photo(shelf, photo.fileId)) }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.albumShelf(
    title: Int,
    albums: List<Album>,
    actions: TvHomeActions,
) {
    if (albums.isEmpty()) return
    item(key = title) {
        Shelf(stringResource(title)) {
            items(albums, key = { it.id }) { album ->
                AlbumCard(album) { actions.onOpen(TvTarget.Album(album.id)) }
            }
        }
    }
}

/** A titled row of cards that scrolls sideways; the D-pad moves along it. */
@Composable
private fun Shelf(
    title: String,
    onShowAll: (() -> Unit)? = null,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = EDGE.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = EDGE.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            content()
            if (onShowAll != null) {
                item {
                    OutlinedButton(onClick = onShowAll) { Text(stringResource(R.string.tv_show_all)) }
                }
            }
        }
    }
}

@Composable
private fun Albums(state: TvHomeUiState, actions: TvHomeActions) {
    val all = state.albums + state.sharedAlbums
    if (all.isEmpty()) {
        TvMessage(stringResource(R.string.tv_albums_empty))
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(ALBUM_COLUMNS),
        contentPadding = PaddingValues(horizontal = EDGE.dp, vertical = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(all, key = { it.id }) { album -> AlbumCard(album) { actions.onOpen(TvTarget.Album(album.id)) } }
    }
}

@Composable
private fun Settings(state: TvHomeUiState, actions: TvHomeActions) {
    var confirmLogOut by rememberSaveable { mutableStateOf(false) }
    val account = state.account ?: return
    if (confirmLogOut) {
        TvMessage(
            title = stringResource(R.string.tv_log_out_title),
            text = stringResource(R.string.tv_log_out_message, account.serverUrl.substringAfter("://")),
            primary = stringResource(R.string.tv_log_out) to {
                confirmLogOut = false
                actions.onLogOut()
            },
            secondary = stringResource(R.string.tv_cancel) to { confirmLogOut = false },
        )
        return
    }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = EDGE.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(account.displayName, style = MaterialTheme.typography.headlineSmall)
        Text(account.serverUrl, style = MaterialTheme.typography.bodyLarge)
        Text(syncText(state), style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Button(onClick = actions.onSyncNow, enabled = !state.sync.running) {
                Text(stringResource(R.string.tv_sync_now))
            }
            OutlinedButton(onClick = { confirmLogOut = true }) { Text(stringResource(R.string.tv_log_out)) }
        }
        Accounts(state, account, actions)
        Text(stringResource(R.string.tv_settings_slideshows), style = MaterialTheme.typography.titleLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            OutlinedButton(onClick = actions.onNextInterval) {
                val seconds = state.slideshow.intervalSeconds
                Text(pluralStringResource(R.plurals.tv_settings_interval, seconds, seconds))
            }
            OutlinedButton(onClick = actions.onToggleClock) {
                val clock = when (state.slideshow.showsClock) {
                    true -> R.string.tv_settings_clock_on
                    false -> R.string.tv_settings_clock_off
                }
                Text(stringResource(clock))
            }
            state.familyAlbum?.let { album ->
                OutlinedButton(onClick = actions.onStopFamily) {
                    Text(stringResource(R.string.tv_settings_family_stop, album.name))
                }
            }
        }
        Text(stringResource(R.string.tv_settings_family_footer), style = MaterialTheme.typography.bodyMedium)
    }
}

/** Settings › Accounts: the TV's accounts side by side, the one shown first marked; a press shows another. */
@Composable
private fun Accounts(state: TvHomeUiState, current: Account, actions: TvHomeActions) {
    Text(stringResource(R.string.tv_settings_accounts), style = MaterialTheme.typography.titleLarge)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        state.accounts.forEach { account ->
            val shown = account.id == current.id
            val description = stringResource(
                if (shown) R.string.tv_settings_account_shown else R.string.tv_settings_account_other,
                account.displayName,
                account.serverHost,
            )
            val label: @Composable () -> Unit = {
                Column {
                    Text(account.displayName, style = MaterialTheme.typography.titleSmall)
                    Text(account.serverHost, style = MaterialTheme.typography.bodySmall)
                    if (shown) Text(stringResource(R.string.tv_settings_account_current))
                }
            }
            val modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = description }
            if (shown) {
                Button(onClick = {}, modifier = modifier) { label() }
            } else {
                OutlinedButton(onClick = { actions.onSwitchAccount(account.id) }, modifier = modifier) { label() }
            }
        }
        OutlinedButton(onClick = actions.onAddAccount, modifier = Modifier.align(Alignment.CenterVertically)) {
            Text(stringResource(R.string.tv_settings_add_account))
        }
    }
}

/** The family slideshow at the top of Home, like a picture frame waiting to be started (TV-6). */
@Composable
private fun FamilyBanner(album: Album, onPlay: () -> Unit) {
    Row(
        Modifier.padding(horizontal = EDGE.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AlbumCard(album, onPlay)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.tv_family_title), style = MaterialTheme.typography.headlineSmall)
            Text(album.name, style = MaterialTheme.typography.titleMedium)
            Button(onClick = onPlay) { Text(stringResource(R.string.tv_play_slideshow)) }
        }
    }
}

@Composable
private fun syncText(state: TvHomeUiState): String {
    val last = state.sync.lastSuccess
    return when {
        state.sync.running -> stringResource(R.string.tv_sync_running)

        state.sync.failure != null -> stringResource(R.string.tv_sync_failed)

        last != null -> stringResource(
            R.string.tv_sync_last,
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(last)),
        )

        else -> stringResource(R.string.tv_sync_never)
    }
}

internal const val EDGE = 48
private const val ALBUM_COLUMNS = 5
