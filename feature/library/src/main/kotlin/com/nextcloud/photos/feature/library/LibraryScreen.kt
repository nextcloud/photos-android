/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.data.library.SyncStatus
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.designsystem.StateAction
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.designsystem.ThemePreviews
import com.nextcloud.photos.core.domain.timeline.CaptureTime
import com.nextcloud.photos.core.domain.timeline.GridItem
import com.nextcloud.photos.core.model.LibraryZoomLevel
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TimelineFilter
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.ui.FailureBanner
import com.nextcloud.photos.core.ui.FailureMessage
import com.nextcloud.photos.core.ui.OfflineBanner
import com.nextcloud.photos.core.ui.OfflineMessage
import com.nextcloud.photos.core.ui.rememberMediaActions
import com.nextcloud.photos.feature.library.grid.GridZoom
import com.nextcloud.photos.feature.library.grid.TileImageLoader
import com.nextcloud.photos.feature.library.grid.TimelineGrid
import com.nextcloud.photos.feature.library.grid.alsoOnBind
import com.nextcloud.photos.feature.library.grid.rememberHeaderLabels
import com.nextcloud.photos.feature.library.zoom.LibraryZoomContent
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * The Library tab (SPEC §6.1, §7.1).
 *
 * @param actions the account avatar and other top bar actions, provided by the app
 */
@Composable
fun LibraryRoute(
    images: TileImageLoader,
    onOpenPhoto: (fileId: Long) -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable () -> Unit = {},
    fixedFilter: TimelineFilter? = null,
    onBack: (() -> Unit)? = null,
    onLogIn: () -> Unit = {},
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val media = rememberMediaActions(onMessage = { scope.launch { snackbar.showSnackbar(it) } })
    // A collection such as Favourites: the library with a fixed filter (SPEC §6.1 Collections).
    LaunchedEffect(fixedFilter) { fixedFilter?.let(viewModel::setFilter) }
    // Tiles on screen get their video duration and motion photo badge (SPEC §6.4).
    val tiles = remember(images, viewModel) { images.alsoOnBind(viewModel.tileProbes::shown) }
    LibraryScreen(
        state = state,
        images = tiles,
        onFilter = viewModel::setFilter,
        onColumns = viewModel::setColumns,
        onRefresh = viewModel::refresh,
        onOpenPhoto = onOpenPhoto,
        onZoom = viewModel::setZoom,
        actions = actions,
        modifier = modifier,
        fixedFilter = fixedFilter,
        onBack = onBack,
        onLogIn = onLogIn,
        selection = SelectionActions(
            onChange = viewModel::setSelection,
            onClear = viewModel::clearSelection,
            onFavorite = viewModel::toggleFavoriteSelection,
            onDelete = viewModel::deleteSelection,
            fileCount = viewModel::selectionFileCount,
            removesMore = viewModel::deleteRemovesMore,
            onUndoDelete = viewModel::undoDelete,
            onDeletedDismissed = viewModel::dismissDeleted,
            onShare = {
                media.share(viewModel.selectedFileIds())
                viewModel.clearSelection()
            },
            onSave = {
                media.save(viewModel.selectedFileIds())
                viewModel.clearSelection()
            },
        ),
        snackbar = snackbar,
    )
}

/** Callbacks of selection mode (SPEC §7.3). */
data class SelectionActions(
    val onChange: (Set<Long>) -> Unit = {},
    val onClear: () -> Unit = {},
    val onFavorite: () -> Unit = {},
    val onDelete: () -> Unit = {},
    /** Files a delete removes, stacks included; more than selected asks first (TL-6). */
    val fileCount: () -> Int = { 0 },
    val removesMore: () -> Boolean = { false },
    val onUndoDelete: () -> Unit = {},
    val onDeletedDismissed: () -> Unit = {},
    val onShare: () -> Unit = {},
    val onSave: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    state: LibraryUiState,
    images: TileImageLoader,
    onFilter: (TimelineFilter) -> Unit,
    onColumns: (Int) -> Unit,
    onRefresh: () -> Unit,
    onOpenPhoto: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onZoom: (LibraryZoomLevel) -> Unit = {},
    actions: @Composable () -> Unit = {},
    selection: SelectionActions = SelectionActions(),
    fixedFilter: TimelineFilter? = null,
    onBack: (() -> Unit)? = null,
    onLogIn: () -> Unit = {},
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    val deletedText = state.deleted?.let { pluralStringResource(R.plurals.library_deleted, it.count, it.count) }
    val undoText = stringResource(R.string.library_undo)
    LaunchedEffect(state.deleted) {
        val text = deletedText ?: return@LaunchedEffect
        val result = snackbar.showSnackbar(text, actionLabel = undoText, duration = SnackbarDuration.Short)
        if (result == SnackbarResult.ActionPerformed) selection.onUndoDelete() else selection.onDeletedDismissed()
    }
    BackHandler(enabled = state.selection.isNotEmpty()) { selection.onClear() }
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmDelete) DeleteStacksDialog(selection, onDismiss = { confirmDelete = false })
    // A delete that removes more than the selected photos (stacks) asks first (TL-6).
    val requestDelete = { if (selection.removesMore()) confirmDelete = true else selection.onDelete() }
    var refreshRequested by rememberSaveable { mutableStateOf(false) }
    if (!state.sync.running) refreshRequested = false
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (state.selection.isNotEmpty()) {
                SelectionBar(state, selection, requestDelete)
            } else {
                LibraryTopBar(state, fixedFilter, onBack, onFilter, actions)
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            when (val banner = state.banner) {
                LibraryBanner.Offline -> OfflineBanner()
                is LibraryBanner.Failed -> FailureBanner(banner.failure, onRetry = onRefresh, onLogIn = onLogIn)
                null -> Unit
            }
            PullToRefreshBox(
                isRefreshing = refreshRequested && state.sync.running,
                onRefresh = {
                    refreshRequested = true
                    onRefresh()
                },
                modifier = Modifier.fillMaxSize(),
            ) {
                LibraryBody(
                    state = state,
                    images = images,
                    onColumns = onColumns,
                    onOpenPhoto = onOpenPhoto,
                    onZoom = onZoom,
                    selection = selection,
                    requestDelete = requestDelete,
                    actions = StateActions(
                        onRefresh = onRefresh,
                        onLogIn = onLogIn,
                        // In the Library tab a filter can be reset; a collection (fixedFilter) cannot.
                        onShowAll = if (fixedFilter == null) ({ onFilter(TimelineFilter.ALL) }) else null,
                    ),
                )
            }
        }
    }
}

/** What the empty, offline and error states can do (SPEC §6.3). */
private class StateActions(val onRefresh: () -> Unit, val onLogIn: () -> Unit, val onShowAll: (() -> Unit)?)

@Composable
private fun LibraryBody(
    state: LibraryUiState,
    images: TileImageLoader,
    onColumns: (Int) -> Unit,
    onOpenPhoto: (Long) -> Unit,
    onZoom: (LibraryZoomLevel) -> Unit,
    selection: SelectionActions,
    requestDelete: () -> Unit,
    actions: StateActions,
) {
    when (val content = state.content) {
        LibraryContent.Blank -> Unit

        LibraryContent.FirstSync -> LibrarySkeleton(state.sync, state.columns)

        LibraryContent.Offline -> OfflineMessage()

        is LibraryContent.Failed ->
            FailureMessage(content.failure, onRetry = actions.onRefresh, onLogIn = actions.onLogIn)

        LibraryContent.Empty -> EmptyState(state.filter, actions)

        LibraryContent.Photos -> LibraryPhotos(state, images, onColumns, onOpenPhoto, onZoom, selection, requestDelete)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryTopBar(
    state: LibraryUiState,
    fixedFilter: TimelineFilter?,
    onBack: (() -> Unit)?,
    onFilter: (TimelineFilter) -> Unit,
    actions: @Composable () -> Unit,
) {
    TopAppBar(
        title = {
            Column {
                Text(stringResource(fixedFilter?.label() ?: R.string.library_title))
                SyncLine(state.sync, state.online)
            }
        },
        navigationIcon = {
            onBack?.let {
                IconButton(onClick = it) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.library_back))
                }
            }
        },
        actions = {
            if (fixedFilter == null) FilterMenu(state.filter, onFilter)
            actions()
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionBar(state: LibraryUiState, actions: SelectionActions, requestDelete: () -> Unit) {
    val selectedPhotos = state.items.filterIsInstance<GridItem.Photo>().filter { it.entry.fileId in state.selection }
    val allFavorite = selectedPhotos.isNotEmpty() && selectedPhotos.all { it.entry.favorite }
    TopAppBar(
        navigationIcon = {
            IconButton(onClick = actions.onClear) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.library_selection_cancel))
            }
        },
        title = { Text(pluralStringResource(R.plurals.library_selected, state.selection.size, state.selection.size)) },
        actions = {
            IconButton(onClick = actions.onFavorite) {
                Icon(
                    if (allFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = stringResource(
                        if (allFavorite) R.string.library_unfavorite else R.string.library_favorite,
                    ),
                )
            }
            IconButton(onClick = actions.onShare) {
                Icon(Icons.Default.Share, contentDescription = stringResource(R.string.library_share))
            }
            IconButton(onClick = actions.onSave) {
                Icon(Icons.Outlined.Download, contentDescription = stringResource(R.string.library_save))
            }
            IconButton(onClick = requestDelete) {
                Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.library_delete))
            }
        },
    )
}

/** "Delete 5 items?" when the selection includes stacks, whose copies all move to the trash (TL-6). */
@Composable
private fun DeleteStacksDialog(actions: SelectionActions, onDismiss: () -> Unit) {
    val count = actions.fileCount()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(R.plurals.library_delete_stacks_title, count, count)) },
        text = { Text(stringResource(R.string.library_delete_stacks_message)) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                actions.onDelete()
            }) { Text(stringResource(R.string.library_delete)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.library_cancel)) } },
    )
}

/** TalkBack label of a tile: "Photo, 3 March 2026, favourite", "Video, 1 minute, 5 seconds, …" (SPEC §6.5). */
internal fun describe(
    photo: GridItem.Photo,
    resources: android.content.res.Resources,
    dates: DateTimeFormatter,
): String {
    val entry = photo.entry
    val date = dates.format(CaptureTime.zoned(entry, ZoneId.systemDefault()))
    val duration = entry.durationMs?.takeIf { entry.kind == MediaKind.VIDEO }
    val text = when {
        duration != null -> resources.getString(R.string.library_tile_video_duration, spokenDuration(duration), date)
        entry.kind == MediaKind.VIDEO -> resources.getString(R.string.library_tile_video, date)
        entry.isLivePhoto || entry.isMotionPhoto -> resources.getString(R.string.library_tile_live, date)
        else -> resources.getString(R.string.library_tile_photo, date)
    }
    return if (entry.favorite) text + ", " + resources.getString(R.string.library_tile_favorite) else text
}

/** "1 minute, 5 seconds" in the device's language. */
@Suppress("SpreadOperator") // at most three measures
private fun spokenDuration(millis: Long): String {
    val total = (millis + HALF_SECOND_MS) / SECOND_MS
    val hours = total / SECONDS_PER_HOUR
    val minutes = total % SECONDS_PER_HOUR / SECONDS_PER_MINUTE
    val seconds = total % SECONDS_PER_MINUTE
    val measures = buildList {
        if (hours > 0) add(Measure(hours, MeasureUnit.HOUR))
        if (minutes > 0) add(Measure(minutes, MeasureUnit.MINUTE))
        if (seconds > 0 || isEmpty()) add(Measure(seconds, MeasureUnit.SECOND))
    }
    return MeasureFormat.getInstance(Locale.getDefault(), MeasureFormat.FormatWidth.WIDE)
        .formatMeasures(*measures.toTypedArray())
}

private const val SECOND_MS = 1000L
private const val HALF_SECOND_MS = 500L
private const val SECONDS_PER_MINUTE = 60L
private const val SECONDS_PER_HOUR = 3600L

@Composable
private fun SyncLine(sync: SyncStatus, online: Boolean) {
    val text = when {
        sync.running && sync.initial && sync.indexed > 0 ->
            pluralStringResource(R.plurals.library_loading_count, sync.indexed, sync.indexed)

        sync.running && sync.initial -> stringResource(R.string.library_loading)

        sync.running -> stringResource(R.string.library_syncing)

        !online -> stringResource(R.string.library_offline)

        sync.failure == NetworkFailure.UNREACHABLE -> stringResource(R.string.library_unreachable)

        sync.failure != null -> stringResource(R.string.library_sync_failed)

        else -> sync.lastSuccess?.let { updatedText(it) } ?: return
    }
    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun updatedText(epochSecond: Long): String {
    val millis = epochSecond * MILLIS
    val now = System.currentTimeMillis()
    return if (now - millis < JUST_NOW_MS) {
        stringResource(R.string.library_updated_just_now)
    } else {
        stringResource(
            R.string.library_updated_at,
            DateUtils.getRelativeTimeSpanString(millis, now, DateUtils.MINUTE_IN_MILLIS),
        )
    }
}

@Composable
private fun FilterMenu(filter: TimelineFilter, onFilter: (TimelineFilter) -> Unit) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) {
        Icon(Icons.Outlined.FilterList, contentDescription = stringResource(R.string.library_filter))
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        TimelineFilter.entries.forEach { option ->
            DropdownMenuItem(
                text = { Text(stringResource(option.label())) },
                leadingIcon = { RadioButton(selected = option == filter, onClick = null) },
                onClick = {
                    open = false
                    onFilter(option)
                },
            )
        }
    }
}

internal fun TimelineFilter.label() = when (this) {
    TimelineFilter.ALL -> R.string.library_filter_all
    TimelineFilter.PHOTOS -> R.string.library_filter_photos
    TimelineFilter.VIDEOS -> R.string.library_filter_videos
    TimelineFilter.FAVORITES -> R.string.library_filter_favorites
}

/**
 * The first sync (SPEC §6.2: skeletons, no spinner where content will be): placeholder tiles under a progress line
 * with how many items were found so far.
 */
@Composable
private fun LibrarySkeleton(sync: SyncStatus, columns: Int) {
    Column(Modifier.fillMaxSize()) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        Text(
            if (sync.indexed > 0) {
                pluralStringResource(R.plurals.library_loading_count, sync.indexed, sync.indexed)
            } else {
                stringResource(R.string.library_loading)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
        val skeleton = stringResource(R.string.library_loading_skeleton)
        Column(
            Modifier.fillMaxSize().clipToBounds().semantics { contentDescription = skeleton },
            verticalArrangement = Arrangement.spacedBy(SKELETON_GAP),
        ) {
            repeat(SKELETON_ROWS) {
                Row(horizontalArrangement = Arrangement.spacedBy(SKELETON_GAP)) {
                    repeat(columns) {
                        Box(
                            Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                        )
                    }
                }
            }
        }
    }
}

/** Nothing in this view yet; each has one action (SPEC §6.3). Scrollable so that pull to refresh works on it. */
@Composable
private fun EmptyState(filter: TimelineFilter, actions: StateActions) {
    val (icon, title, message) = when (filter) {
        TimelineFilter.ALL -> Triple(
            Icons.Outlined.PhotoLibrary,
            R.string.library_empty_title,
            R.string.library_empty_message,
        )

        TimelineFilter.PHOTOS -> Triple(
            Icons.Outlined.Image,
            R.string.library_empty_photos_title,
            R.string.library_empty_photos_message,
        )

        TimelineFilter.VIDEOS -> Triple(
            Icons.Outlined.Videocam,
            R.string.library_empty_videos_title,
            R.string.library_empty_videos_message,
        )

        TimelineFilter.FAVORITES -> Triple(
            Icons.Outlined.FavoriteBorder,
            R.string.library_empty_favorites_title,
            R.string.library_empty_favorites_message,
        )
    }
    val showAll = actions.onShowAll
    val action = if (filter != TimelineFilter.ALL && showAll != null) {
        StateAction(stringResource(R.string.library_show_all), showAll)
    } else {
        StateAction(stringResource(R.string.library_sync_now), actions.onRefresh)
    }
    StateMessage(icon = icon, title = stringResource(title), message = stringResource(message), action = action)
}

private val SKELETON_GAP = 2.dp
private const val SKELETON_ROWS = 12
private const val MILLIS = 1000L
private const val JUST_NOW_MS = 60_000L

@ThemePreviews
@Composable
private fun EmptyPreview() {
    PhotosTheme {
        LibraryScreen(
            state = LibraryUiState(loaded = true),
            images = TileImageLoader.None,
            onFilter = {},
            onColumns = {},
            onRefresh = {},
            onOpenPhoto = {},
        )
    }
}
