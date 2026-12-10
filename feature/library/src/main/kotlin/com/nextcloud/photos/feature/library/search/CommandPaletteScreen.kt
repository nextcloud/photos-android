/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.AutoAwesomeMotion
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhotoAlbum
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.domain.search.CommandPalette
import com.nextcloud.photos.feature.library.R

/**
 * The command palette (Ctrl+K, SPEC §7.7, as iOS `CommandPaletteView`) over the window: a field and the entries, best
 * first. Up and Down move the highlight, Return runs it, Escape or a tap outside closes.
 *
 * @param fixed the app's places and commands, in the user's language
 * @param selection the selection of the grid or viewer on top, which its commands act on
 * @param icons the symbol of a fixed entry; null for the one of its kind
 * @param onAction where the chosen entry leads; a search has already been handed to the Search tab
 */
@Composable
fun CommandPaletteDialog(
    fixed: List<CommandPalette.Item>,
    onAction: (CommandPalette.Action) -> Unit,
    onDismiss: () -> Unit,
    selection: PaletteSelectionState = PaletteSelectionState(),
    icons: (CommandPalette.Item) -> ImageVector? = { null },
    viewModel: CommandPaletteViewModel = hiltViewModel(),
) {
    LaunchedEffect(fixed) { viewModel.setFixed(fixed) }
    LaunchedEffect(selection) { viewModel.setSelection(selection) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        CommandPaletteContent(
            state = state,
            onQuery = viewModel::setQuery,
            onChoose = { item ->
                viewModel.choose(item)
                onDismiss()
                onAction(item.action)
            },
            onDismiss = onDismiss,
            icons = icons,
        )
    }
}

@Composable
fun CommandPaletteContent(
    state: CommandPaletteUiState,
    onQuery: (String) -> Unit,
    onChoose: (CommandPalette.Item) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    icons: (CommandPalette.Item) -> ImageVector? = { null },
    focus: Boolean = true,
) {
    var highlighted by remember(state.items) { mutableIntStateOf(0) }
    val list = rememberLazyListState()
    LaunchedEffect(highlighted) { if (state.items.isNotEmpty()) list.animateScrollToItem(highlighted) }
    val focusRequester = remember { FocusRequester() }
    if (focus) LaunchedEffect(Unit) { focusRequester.requestFocus() }
    val title = stringResource(R.string.palette_title)
    Box(
        modifier.fillMaxSize().clickable(onClick = onDismiss, indication = null, interactionSource = null)
            .statusBarsPadding().imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 6.dp,
            shadowElevation = 6.dp,
            modifier = Modifier
                .padding(16.dp)
                .widthIn(max = MAX_WIDTH.dp)
                .fillMaxWidth()
                .heightIn(max = MAX_HEIGHT.dp)
                .semantics { contentDescription = title }
                // Taps on the panel do not close it.
                .clickable(onClick = {}, indication = null, interactionSource = null),
        ) {
            Column {
                TextField(
                    value = state.query,
                    onValueChange = onQuery,
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.palette_hint)) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    // What the commands act on (as iOS); each command says it too, for TalkBack.
                    trailingIcon = if (state.selected > 0) {
                        { SelectedChip(state.selected) }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { state.items.getOrNull(highlighted)?.let(onChoose) }),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (event.key) {
                                Key.DirectionDown -> {
                                    highlighted = (highlighted + 1).coerceAtMost(state.items.lastIndex.coerceAtLeast(0))
                                    true
                                }

                                Key.DirectionUp -> {
                                    highlighted = (highlighted - 1).coerceAtLeast(0)
                                    true
                                }

                                Key.Enter, Key.NumPadEnter -> {
                                    state.items.getOrNull(highlighted)?.let(onChoose)
                                    true
                                }

                                Key.Escape -> {
                                    onDismiss()
                                    true
                                }

                                else -> false
                            }
                        },
                )
                HorizontalDivider()
                LazyColumn(state = list) {
                    itemsIndexed(state.items, key = { _, item -> item.id }) { index, item ->
                        val icon = icons(item) ?: PaletteSelectionCommands.icon(item) ?: item.kind.icon
                        PaletteRow(item, icon, index == highlighted) { onChoose(item) }
                    }
                }
            }
        }
    }
}

/** "3 selected" at the end of the field. */
@Composable
private fun SelectedChip(count: Int) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.padding(end = 12.dp).clearAndSetSemantics {},
    ) {
        Text(
            pluralStringResource(R.plurals.library_selected, count, count),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun PaletteRow(item: CommandPalette.Item, icon: ImageVector, highlighted: Boolean, onClick: () -> Unit) {
    val kind = stringResource(item.kind.label)
    ListItem(
        headlineContent = { Text(item.title, maxLines = 1) },
        supportingContent = item.subtitle?.let { { Text(it, maxLines = 1) } },
        leadingContent = { Icon(icon, contentDescription = null) },
        trailingContent = { Text(kind, style = MaterialTheme.typography.labelMedium) },
        colors = ListItemDefaults.colors(
            containerColor = if (highlighted) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        ),
        // TalkBack reads "title, detail, kind" (as iOS).
        modifier = Modifier
            .clickable(onClick = onClick)
            .semantics { contentDescription = listOfNotNull(item.title, item.subtitle, kind).joinToString(", ") },
    )
}

private val CommandPalette.Kind.icon: ImageVector
    get() = when (this) {
        CommandPalette.Kind.SEARCH -> Icons.Outlined.Search
        CommandPalette.Kind.COMMAND -> Icons.Outlined.Bolt
        CommandPalette.Kind.DESTINATION -> Icons.AutoMirrored.Outlined.ArrowForward
        CommandPalette.Kind.ALBUM -> Icons.Outlined.PhotoAlbum
        CommandPalette.Kind.SMART_ALBUM -> Icons.Outlined.AutoAwesomeMotion
        CommandPalette.Kind.PERSON -> Icons.Outlined.Person
        CommandPalette.Kind.PLACE -> Icons.Outlined.Place
        CommandPalette.Kind.TAG -> Icons.AutoMirrored.Outlined.Label
        CommandPalette.Kind.YEAR -> Icons.Outlined.Event
    }

private val CommandPalette.Kind.label: Int
    get() = when (this) {
        CommandPalette.Kind.SEARCH -> R.string.palette_kind_search
        CommandPalette.Kind.COMMAND -> R.string.palette_kind_command
        CommandPalette.Kind.DESTINATION -> R.string.palette_kind_destination
        CommandPalette.Kind.ALBUM -> R.string.palette_kind_album
        CommandPalette.Kind.SMART_ALBUM -> R.string.palette_kind_smart_album
        CommandPalette.Kind.PERSON -> R.string.palette_kind_person
        CommandPalette.Kind.PLACE -> R.string.palette_kind_place
        CommandPalette.Kind.TAG -> R.string.palette_kind_tag
        CommandPalette.Kind.YEAR -> R.string.palette_kind_year
    }

private const val MAX_WIDTH = 640
private const val MAX_HEIGHT = 560
