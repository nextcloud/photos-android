/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.widgets.config

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.WidgetInterval
import com.nextcloud.photos.core.model.WidgetSource
import com.nextcloud.photos.widgets.R
import com.nextcloud.photos.widgets.SourceChoice
import com.nextcloud.photos.widgets.WidgetKind

/** The configuration of a widget (SPEC §7.22), with its view model; [onDone] closes it after saving. */
@Composable
fun WidgetConfigRoute(onDone: () -> Unit, onClose: () -> Unit, viewModel: WidgetConfigViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    WidgetConfigScreen(
        state = state,
        actions = WidgetConfigActions(
            onAccount = viewModel::selectAccount,
            onSource = viewModel::selectSource,
            onInterval = viewModel::selectInterval,
            onShuffle = viewModel::setShuffle,
            onSave = { viewModel.save(onDone) },
            onClose = onClose,
        ),
    )
}

/** What the configuration's controls do. */
data class WidgetConfigActions(
    val onAccount: (AccountId) -> Unit = {},
    val onSource: (WidgetSource) -> Unit = {},
    val onInterval: (WidgetInterval) -> Unit = {},
    val onShuffle: (Boolean) -> Unit = {},
    val onSave: () -> Unit = {},
    val onClose: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WidgetConfigScreen(state: WidgetConfigUiState, actions: WidgetConfigActions, modifier: Modifier = Modifier) {
    val kind = state.kind
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(kind?.label ?: R.string.widget_config_title)) },
                navigationIcon = {
                    IconButton(onClick = actions.onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.widget_config_close))
                    }
                },
            )
        },
        bottomBar = {
            Surface {
                Button(
                    onClick = actions.onSave,
                    enabled = state.loaded && kind != null,
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
                ) { Text(stringResource(R.string.widget_config_done)) }
            }
        },
    ) { padding ->
        if (kind == null || state.account == null) {
            StateMessage(
                icon = if (kind == null) Icons.Outlined.Info else Icons.Outlined.AccountCircle,
                title = stringResource(
                    if (kind == null) R.string.widget_config_unknown else R.string.widget_log_in,
                ),
                modifier = Modifier.padding(padding).fillMaxSize(),
            )
            return@Scaffold
        }
        LazyColumn(contentPadding = padding, modifier = Modifier.fillMaxSize()) {
            if (state.accounts.size > 1) accounts(state, actions)
            if (kind.sources.isNotEmpty()) sources(kind, state, actions)
            if (kind.timing) timing(state, actions)
        }
    }
}

private fun LazyListScope.header(text: Int) {
    item(key = "header-$text") {
        Text(
            text = stringResource(text),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 4.dp)),
        )
    }
}

private fun LazyListScope.accounts(state: WidgetConfigUiState, actions: WidgetConfigActions) {
    header(R.string.widget_config_account)
    items(state.accounts, key = { "account-${it.id.value}" }) { account: Account ->
        Choice(
            label = account.displayName,
            detail = account.label,
            selected = account.id == state.account?.id,
            onClick = { actions.onAccount(account.id) },
        )
    }
}

private fun LazyListScope.sources(kind: WidgetKind, state: WidgetConfigUiState, actions: WidgetConfigActions) {
    header(R.string.widget_config_photos)
    val fixed = listOf(
        SourceChoice.FAVORITES to (WidgetSource.Favorites to R.string.widget_source_favorites),
        SourceChoice.MEMORIES to (WidgetSource.Memories to R.string.widget_source_memories),
        SourceChoice.LIBRARY to (WidgetSource.Library to R.string.widget_source_library),
    ).filter { it.first in kind.sources }
    items(fixed, key = { "source-${it.first}" }) { (_, choice) ->
        val (source, label) = choice
        Choice(
            label = stringResource(label),
            selected = state.config.source == source,
            onClick = { actions.onSource(source) },
        )
    }
    if (SourceChoice.ALBUM in kind.sources && state.albums.isNotEmpty()) {
        header(R.string.widget_config_albums)
        items(state.albums, key = { "album-${it.id}" }) { album ->
            Choice(
                label = album.name,
                detail = album.owner?.displayName,
                selected = (state.config.source as? WidgetSource.Album)?.id == album.id,
                onClick = { actions.onSource(WidgetSource.Album(album.id, album.name, album.sharedWithMe)) },
            )
        }
    }
    if (SourceChoice.PERSON in kind.sources && state.people.isNotEmpty()) {
        header(R.string.widget_config_people)
        items(state.people, key = { "person-${it.id}" }) { person ->
            Choice(
                label = person.name,
                selected = (state.config.source as? WidgetSource.Person)?.id == person.id,
                onClick = { actions.onSource(WidgetSource.Person(person.id, person.name)) },
            )
        }
    }
}

private fun LazyListScope.timing(state: WidgetConfigUiState, actions: WidgetConfigActions) {
    header(R.string.widget_config_interval)
    items(WidgetInterval.entries, key = { "interval-$it" }) { interval ->
        Choice(
            label = stringResource(interval.label),
            selected = state.config.interval == interval,
            onClick = { actions.onInterval(interval) },
        )
    }
    item(key = "shuffle") {
        ListItem(
            headlineContent = { Text(stringResource(R.string.widget_config_shuffle)) },
            trailingContent = { Switch(checked = state.config.shuffle, onCheckedChange = null) },
            modifier = Modifier.toggleable(
                value = state.config.shuffle,
                role = Role.Switch,
                onValueChange = actions.onShuffle,
            ),
        )
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit, detail: String? = null) {
    ListItem(
        headlineContent = { Text(label) },
        supportingContent = detail?.let { { Text(it) } },
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        modifier = Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    )
}

/** The widget's name, as the widget picker shows it. */
val WidgetKind.label: Int
    get() = when (this) {
        WidgetKind.PHOTO_FRAME -> R.string.widget_photo_frame
        WidgetKind.ON_THIS_DAY -> R.string.widget_on_this_day
        WidgetKind.ALBUM -> R.string.widget_album
        WidgetKind.BACKUP -> R.string.widget_backup
    }

private val WidgetInterval.label: Int
    get() = when (this) {
        WidgetInterval.FIFTEEN_MINUTES -> R.string.widget_interval_15_minutes
        WidgetInterval.HOUR -> R.string.widget_interval_hour
        WidgetInterval.THREE_HOURS -> R.string.widget_interval_3_hours
        WidgetInterval.DAY -> R.string.widget_interval_day
    }
