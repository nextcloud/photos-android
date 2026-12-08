/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.trash

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TrashedItem
import com.nextcloud.photos.core.ui.DeviceLockGate
import com.nextcloud.photos.core.ui.FailureMessage
import com.nextcloud.photos.core.ui.OfflineBanner
import com.nextcloud.photos.core.ui.OfflineMessage
import com.nextcloud.photos.feature.library.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Draws the preview of a trashed photo or video (the trash bin's own previews, SPEC §7.14). */
fun interface TrashPreviews {
    @Composable
    fun Preview(item: TrashedItem, modifier: Modifier)

    companion object {
        val None = TrashPreviews { _, _ -> }
    }
}

/** What the screen can do; the ViewModel's functions. */
data class TrashActions(
    val onBack: (() -> Unit)? = null,
    val onRefresh: () -> Unit = {},
    val onToggle: (TrashedItem) -> Unit = {},
    val onClearSelection: () -> Unit = {},
    val onRestore: (List<TrashedItem>) -> Unit = {},
    val onDelete: (List<TrashedItem>) -> Unit = {},
    val onEmpty: () -> Unit = {},
    val onConfirm: () -> Unit = {},
    val onDismissConfirmation: () -> Unit = {},
    val onMessageShown: () -> Unit = {},
    val onLogIn: () -> Unit = {},
)

/**
 * Recently deleted (SPEC §7.14) behind the device's lock (as iOS: "Authentication required to open"); it reads the
 * trash bin once unlocked.
 */
@Composable
fun RecentlyDeletedRoute(
    previews: TrashPreviews,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onLogIn: () -> Unit = {},
    viewModel: RecentlyDeletedViewModel = hiltViewModel(),
) {
    DeviceLockGate(
        reason = stringResource(R.string.trash_unlock_reason),
        lockedTitle = stringResource(R.string.trash_locked),
        locked = { message -> TrashScaffold(stringResource(R.string.trash_title), onBack, modifier) { message() } },
    ) {
        val state by viewModel.state.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { viewModel.refresh() }
        RecentlyDeletedScreen(
            state = state,
            previews = previews,
            modifier = modifier,
            actions = TrashActions(
                onBack = onBack,
                onRefresh = viewModel::refresh,
                onToggle = viewModel::toggle,
                onClearSelection = { viewModel.setSelection(emptySet()) },
                onRestore = viewModel::restore,
                onDelete = viewModel::requestDelete,
                onEmpty = viewModel::requestEmpty,
                onConfirm = viewModel::confirm,
                onDismissConfirmation = viewModel::dismissConfirmation,
                onMessageShown = viewModel::messageShown,
                onLogIn = onLogIn,
            ),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrashScaffold(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Scaffold(
        modifier = modifier,
        topBar = { TopAppBar(title = { Text(title) }, navigationIcon = { BackButton(onBack) }) },
    ) { padding -> Box(Modifier.fillMaxSize().padding(padding)) { content() } }
}

@Composable
private fun BackButton(onBack: (() -> Unit)?) {
    onBack?.let {
        IconButton(onClick = it) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.library_back))
        }
    }
}

/** The trash bin's photos and videos as a grid by the day they were deleted, newest first (SPEC §7.14). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecentlyDeletedScreen(
    state: RecentlyDeletedUiState,
    previews: TrashPreviews,
    modifier: Modifier = Modifier,
    actions: TrashActions = TrashActions(),
    zone: ZoneId = ZoneId.systemDefault(),
    today: LocalDate = LocalDate.now(zone),
) {
    val snackbar = remember { SnackbarHostState() }
    val messageText = state.message?.let { messageText(it) }
    LaunchedEffect(state.message) {
        val text = messageText ?: return@LaunchedEffect
        snackbar.showSnackbar(text)
        actions.onMessageShown()
    }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val selecting = state.selection.isNotEmpty()
    BackHandler(enabled = selecting) { actions.onClearSelection() }
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            Column {
                if (selecting) SelectionTopBar(state, actions) else TrashTopBar(state, actions)
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (!state.online && state.items.isNotEmpty()) OfflineBanner()
            PullToRefreshBox(
                isRefreshing = state.refreshing && state.loaded,
                onRefresh = actions.onRefresh,
                modifier = Modifier.fillMaxSize(),
            ) {
                TrashBody(state, previews, actions, zone, today, onOpen = { open = it.trashName })
            }
        }
    }
    state.items.firstOrNull { it.trashName == open }?.let { item ->
        TrashItemSheet(item, previews, zone, actions, onDismiss = { open = null })
    }
    state.confirmation?.let { ConfirmationDialog(it, actions) }
}

@Composable
private fun TrashBody(
    state: RecentlyDeletedUiState,
    previews: TrashPreviews,
    actions: TrashActions,
    zone: ZoneId,
    today: LocalDate,
    onOpen: (TrashedItem) -> Unit,
) {
    val failure = state.failure
    when {
        !state.loaded -> Unit

        state.items.isEmpty() && !state.online -> OfflineMessage()

        state.items.isEmpty() && failure != null ->
            FailureMessage(failure, onRetry = actions.onRefresh, onLogIn = actions.onLogIn)

        state.items.isEmpty() -> StateMessage(
            icon = Icons.Outlined.DeleteOutline,
            title = stringResource(R.string.trash_empty_title),
            message = stringResource(R.string.trash_empty_message),
        )

        else -> TrashGrid(state, previews, actions, zone, today, onOpen)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrashGrid(
    state: RecentlyDeletedUiState,
    previews: TrashPreviews,
    actions: TrashActions,
    zone: ZoneId,
    today: LocalDate,
    onOpen: (TrashedItem) -> Unit,
) {
    val sections = remember(state.items, zone) { TrashSections.byDay(state.items, zone) }
    val selecting = state.selection.isNotEmpty()
    LazyVerticalGrid(
        columns = GridCells.Adaptive(TILE_MIN),
        contentPadding = PaddingValues(bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(TILE_GAP),
        verticalArrangement = Arrangement.spacedBy(TILE_GAP),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "intro", span = { GridItemSpan(maxLineSpan) }) {
            Text(
                stringResource(R.string.trash_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        sections.forEach { (day, items) ->
            item(key = "day-$day", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    dayTitle(day, today),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                )
            }
            items(items, key = { it.trashName }) { item ->
                val selected = item.trashName in state.selection
                val description = tileDescription(item, zone)
                TrashTile(
                    item = item,
                    previews = previews,
                    selected = selected,
                    modifier = Modifier
                        .semantics {
                            contentDescription = description
                            this.selected = selected
                        }
                        .combinedClickable(
                            onClick = { if (selecting) actions.onToggle(item) else onOpen(item) },
                            onLongClick = { actions.onToggle(item) },
                        ),
                )
            }
        }
    }
}

@Composable
private fun TrashTile(item: TrashedItem, previews: TrashPreviews, selected: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier
            .aspectRatio(1f)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        previews.Preview(item, Modifier.fillMaxSize().padding(if (selected) SELECTED_INSET else 0.dp))
        if (item.kind == MediaKind.VIDEO) {
            Icon(
                Icons.Outlined.Videocam,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.align(Alignment.BottomStart).padding(4.dp).size(BADGE_SIZE),
            )
        }
        if (selected) {
            Icon(
                Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(4.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrashTopBar(state: RecentlyDeletedUiState, actions: TrashActions) {
    TopAppBar(
        title = { Text(stringResource(R.string.trash_title)) },
        navigationIcon = { BackButton(actions.onBack) },
        actions = {
            if (state.items.isNotEmpty()) {
                TextButton(onClick = actions.onEmpty, enabled = state.online && !state.busy) {
                    Text(stringResource(R.string.trash_empty_action))
                }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionTopBar(state: RecentlyDeletedUiState, actions: TrashActions) {
    val count = state.selection.size
    val enabled = state.online && !state.busy
    TopAppBar(
        title = { Text(pluralStringResource(R.plurals.library_selected, count, count)) },
        navigationIcon = {
            IconButton(onClick = actions.onClearSelection) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.library_selection_cancel))
            }
        },
        actions = {
            IconButton(onClick = { actions.onRestore(state.selectedItems) }, enabled = enabled) {
                Icon(Icons.Outlined.RestoreFromTrash, contentDescription = stringResource(R.string.trash_restore))
            }
            IconButton(onClick = { actions.onDelete(state.selectedItems) }, enabled = enabled) {
                Icon(Icons.Outlined.DeleteForever, contentDescription = stringResource(R.string.trash_delete))
            }
        },
    )
}

/** One item: a larger preview, where it was and when it was deleted, Restore and Delete permanently. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrashItemSheet(
    item: TrashedItem,
    previews: TrashPreviews,
    zone: ZoneId,
    actions: TrashActions,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        TrashItemDetails(
            item,
            previews,
            zone,
            onRestore = {
                onDismiss()
                actions.onRestore(listOf(item))
            },
            onDelete = {
                onDismiss()
                actions.onDelete(listOf(item))
            },
        )
    }
}

@Composable
internal fun TrashItemDetails(
    item: TrashedItem,
    previews: TrashPreviews,
    zone: ZoneId,
    onRestore: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(SHEET_PREVIEW_RATIO)
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            previews.Preview(item, Modifier.fillMaxSize())
        }
        Text(
            item.originalName,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 16.dp),
        )
        Text(
            folderText(item),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        item.deletedAt?.let {
            Text(
                stringResource(R.string.trash_deleted_on, dateTimeText(it, zone)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        ) {
            TextButton(onClick = onDelete) { Text(stringResource(R.string.trash_delete)) }
            TextButton(onClick = onRestore) { Text(stringResource(R.string.trash_restore)) }
        }
    }
}

@Composable
private fun ConfirmationDialog(confirmation: TrashConfirmation, actions: TrashActions) {
    val (title, text, button) = when (confirmation) {
        is TrashConfirmation.Delete -> {
            val single = confirmation.items.singleOrNull()
            val count = confirmation.items.size
            Triple(
                if (single != null) {
                    stringResource(R.string.trash_delete_one_title, single.originalName)
                } else {
                    pluralStringResource(R.plurals.trash_delete_title, count, count)
                },
                stringResource(R.string.trash_delete_message),
                stringResource(R.string.trash_delete),
            )
        }

        TrashConfirmation.Empty -> Triple(
            stringResource(R.string.trash_empty_confirm_title),
            stringResource(R.string.trash_empty_confirm_message),
            stringResource(R.string.trash_empty_confirm),
        )
    }
    AlertDialog(
        onDismissRequest = actions.onDismissConfirmation,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = actions.onConfirm) {
                Text(button, color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = actions.onDismissConfirmation) { Text(stringResource(R.string.library_cancel)) }
        },
    )
}

@Composable
private fun messageText(message: TrashMessage): String = when (message) {
    is TrashMessage.Restored -> pluralStringResource(R.plurals.trash_restored, message.count, message.count)
    is TrashMessage.Deleted -> pluralStringResource(R.plurals.trash_deleted, message.count, message.count)
    TrashMessage.Emptied -> stringResource(R.string.trash_emptied)
    is TrashMessage.Failed -> pluralStringResource(R.plurals.trash_failed, message.count, message.count)
}

@Composable
private fun dayTitle(day: LocalDate?, today: LocalDate): String = when (day) {
    null -> stringResource(R.string.trash_day_unknown)
    today -> stringResource(R.string.trash_day_today)
    today.minusDays(1) -> stringResource(R.string.trash_day_yesterday)
    else -> stringResource(R.string.trash_deleted_on, DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).format(day))
}

@Composable
private fun folderText(item: TrashedItem): String = if (item.originalFolder.isEmpty()) {
    stringResource(R.string.trash_top_folder)
} else {
    stringResource(R.string.trash_was_in, item.originalFolder.replace("/", " › "))
}

@Composable
private fun tileDescription(item: TrashedItem, zone: ZoneId): String {
    val kind = stringResource(
        if (item.kind ==
            MediaKind.VIDEO
        ) {
            R.string.trash_tile_video
        } else {
            R.string.trash_tile_photo
        },
    )
    val deleted = item.deletedAt?.let { stringResource(R.string.trash_deleted_on, dateTimeText(it, zone)) }
    return listOfNotNull(kind, item.originalName, deleted).joinToString(", ")
}

private fun dateTimeText(epochSecond: Long, zone: ZoneId): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .format(Instant.ofEpochSecond(epochSecond).atZone(zone))

/** The trash bin by the day items were deleted, newest first; items without a deletion time last. */
internal object TrashSections {
    fun byDay(items: List<TrashedItem>, zone: ZoneId): List<Pair<LocalDate?, List<TrashedItem>>> = items
        .sortedByDescending { it.deletedAt ?: Long.MIN_VALUE }
        .groupBy { item -> item.deletedAt?.let { Instant.ofEpochSecond(it).atZone(zone).toLocalDate() } }
        .toList()
}

private val TILE_MIN = 110.dp
private val TILE_GAP = 2.dp
private val SELECTED_INSET = 8.dp
private val BADGE_SIZE = 18.dp
private const val SHEET_PREVIEW_RATIO = 4f / 3f
