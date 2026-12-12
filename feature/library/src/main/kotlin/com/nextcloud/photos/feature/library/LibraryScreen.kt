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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.LibraryAdd
import androidx.compose.material.icons.outlined.PhotoAlbum
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.data.library.SyncStatus
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.designsystem.StateAction
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.designsystem.ThemePreviews
import com.nextcloud.photos.core.domain.editing.EditPreset
import com.nextcloud.photos.core.domain.timeline.CaptureTime
import com.nextcloud.photos.core.domain.timeline.GridItem
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.CullingFilter
import com.nextcloud.photos.core.model.CullingTags
import com.nextcloud.photos.core.model.DeviceBackup
import com.nextcloud.photos.core.model.LibraryZoomLevel
import com.nextcloud.photos.core.model.MapSelection
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.MetadataEditMode
import com.nextcloud.photos.core.model.TimelineFilter
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.ui.CollageSource
import com.nextcloud.photos.core.ui.CullingProblemDialog
import com.nextcloud.photos.core.ui.CullingSubmenu
import com.nextcloud.photos.core.ui.CullingViewModel
import com.nextcloud.photos.core.ui.FailureBanner
import com.nextcloud.photos.core.ui.FailureMessage
import com.nextcloud.photos.core.ui.LocalCollageLauncher
import com.nextcloud.photos.core.ui.LocalCompareLauncher
import com.nextcloud.photos.core.ui.LocalMetadataEditLauncher
import com.nextcloud.photos.core.ui.OfflineBanner
import com.nextcloud.photos.core.ui.OfflineMessage
import com.nextcloud.photos.core.ui.ProvidePaletteSelection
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
@Suppress("CyclomaticComplexMethod", "LongMethod") // each source (album, folder, tag, map, person) adds actions
@Composable
fun LibraryRoute(
    images: TileImageLoader,
    onOpenPhoto: (fileId: Long) -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable () -> Unit = {},
    fixedFilter: TimelineFilter? = null,
    onBack: (() -> Unit)? = null,
    onLogIn: () -> Unit = {},
    album: Long? = null,
    albumActions: @Composable () -> Unit = {},
    onAddToAlbum: ((fileIds: List<Long>) -> Unit)? = null,
    onShareLink: ((fileIds: List<Long>) -> Unit)? = null,
    albumHeader: @Composable (Album) -> Unit = {},
    onUseAsCover: ((albumId: Long, fileId: Long) -> Unit)? = null,
    onAddPhotos: (() -> Unit)? = null,
    onShareViaNextcloud: ((fileId: Long) -> Unit)? = null,
    folder: FolderSource? = null,
    folderSlots: FolderSlots = FolderSlots(),
    archive: Boolean = false,
    memory: String? = null,
    mapSelection: MapSelection? = null,
    timelineHeader: @Composable () -> Unit = {},
    tag: Long? = null,
    onEditTags: ((fileIds: List<Long>) -> Unit)? = null,
    person: Long? = null,
    personSelection: PersonSelection? = null,
    smartAlbum: String? = null,
    insights: String? = null,
    viewModel: LibraryViewModel = hiltViewModel(),
    culling: CullingViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val cullingState by culling.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val media = rememberMediaActions(onMessage = { scope.launch { snackbar.showSnackbar(it) } })
    // A collection such as Favourites: the library with a fixed filter (SPEC §6.1 Collections).
    LaunchedEffect(fixedFilter) { fixedFilter?.let(viewModel::setFilter) }
    // An album (AL-2): its photos with the same grid, zoom levels and selection.
    LaunchedEffect(album) { album?.let(viewModel::setAlbum) }
    // A folder (FS-1, FS-2): its own photos with the same grid; its subfolders come with [folderSlots].
    LaunchedEffect(folder) { folder?.let { viewModel.setFolder(it.view, it.path) } }
    // The archive (SPEC §7.13): the archived photos with the same grid and selection.
    LaunchedEffect(archive) { if (archive) viewModel.setArchive() }
    // A memory (ME-4): its photos with the same grid; title, header and menu come with [folderSlots].
    LaunchedEffect(memory) { memory?.let(viewModel::setMemory) }
    // A tag (TG-3): its photos from any folder with the same grid and selection.
    LaunchedEffect(tag) { tag?.let(viewModel::setTag) }
    // A place's or a map area's photos (MP-1, MP-2); title and empty state come with [folderSlots].
    LaunchedEffect(mapSelection) { mapSelection?.let(viewModel::setMapSelection) }
    // A person (PE-3): their photos from any folder; title, menu and empty state come with [folderSlots].
    LaunchedEffect(person) { person?.let(viewModel::setPerson) }
    // A smart album (SR-5): the photos its rule finds; title, menu and empty state come with [folderSlots].
    LaunchedEffect(smartAlbum) { smartAlbum?.let(viewModel::setSmartAlbum) }
    // A bar of Insights (SPEC §7.8): its photos; title and empty state come with [folderSlots].
    LaunchedEffect(insights) { insights?.let(viewModel::setInsights) }
    // Tiles on screen get their video duration and motion photo badge (SPEC §6.4).
    val tiles = remember(images, viewModel) { images.alsoOnBind(viewModel.tileProbes::shown) }
    LibraryScreen(
        state = state,
        onAddPhotos = onAddPhotos,
        images = tiles,
        onFilter = viewModel::setFilter,
        ratings = LibraryRatings(
            filter = state.culling,
            available = cullingState.available,
            autoAdvance = cullingState.autoAdvance,
            onFilter = viewModel::setCullingFilter,
            onAutoAdvance = culling::setAutoAdvance,
            onDeleteRejected = viewModel::requestDeleteRejected,
            onConfirmDeleteRejected = viewModel::confirmDeleteRejected,
            onDismissDeleteRejected = viewModel::dismissDeleteRejected,
            partners = state.partnerPhotos?.let { LibraryPartnerPhotos(it, viewModel::setPartnerPhotosShown) },
        ),
        onColumns = viewModel::setColumns,
        onRefresh = viewModel::refresh,
        onOpenPhoto = onOpenPhoto,
        onZoom = viewModel::setZoom,
        actions = when {
            album != null -> albumActions

            folder != null || memory != null || mapSelection != null || person != null || smartAlbum != null ||
                insights != null ->
                folderSlots.actions

            else -> actions
        },
        modifier = modifier,
        fixedFilter = fixedFilter,
        onBack = onBack,
        onLogIn = onLogIn,
        albumHeader = albumHeader,
        folderSlots = folderSlots,
        timelineHeader = timelineHeader,
        selection = SelectionActions(
            onChange = viewModel::setSelection,
            onClear = { viewModel.setSelection(emptySet()) },
            onFavorite = viewModel::toggleFavoriteSelection,
            onDelete = viewModel::deleteSelection,
            fileCount = viewModel::selectionFileCount,
            // More files than selected photos: stacks are selected, a delete asks first (TL-6).
            removesMore = { viewModel.selectionFileCount() > viewModel.state.value.selection.size },
            onUndoDelete = viewModel::undoDelete,
            onDeletedDismissed = viewModel::dismissDeleted,
            onShare = if (media.canShare) {
                {
                    media.share(viewModel.selectedFileIds())
                    viewModel.setSelection(emptySet())
                }
            } else {
                null
            },
            onSave = {
                media.save(viewModel.selectedFileIds())
                viewModel.setSelection(emptySet())
            },
            onExport = {
                media.export(viewModel.selectedFileIds())
                viewModel.setSelection(emptySet())
            },
            onOpenWith = media::openWith,
            onShareViaNextcloud = onShareViaNextcloud?.let { share ->
                { fileId ->
                    viewModel.setSelection(emptySet())
                    share(fileId)
                }
            },
            onAddToAlbum = onAddToAlbum?.let { add ->
                {
                    add(viewModel.selectedFileIds())
                    viewModel.setSelection(emptySet())
                }
            },
            // A link reaches people outside the server: not when the organization turned sharing off (SH-4).
            onShareLink = onShareLink?.takeIf { media.canShare }?.let { share ->
                {
                    share(viewModel.selectedFileIds())
                    viewModel.setSelection(emptySet())
                }
            },
            onRemoveFromAlbum = if (album != null) viewModel::removeSelectionFromAlbum else null,
            onEditTags = onEditTags?.let { edit ->
                {
                    edit(viewModel.selectedFileIds())
                    viewModel.setSelection(emptySet())
                }
            },
            onRemoveFromTag = if (tag != null) viewModel::removeSelectionFromTag else null,
            onNotThisPerson = personSelection?.takeUnless { it.unassigned }?.let { actions ->
                {
                    actions.onNotThisPerson(viewModel.selectedFileIds())
                    viewModel.setSelection(emptySet())
                }
            },
            onMoveToPerson = personSelection?.let { actions ->
                {
                    actions.onMoveToPerson(viewModel.selectedFileIds())
                    viewModel.setSelection(emptySet())
                }
            },
            assignsToPerson = personSelection?.unassigned == true,
            onUseAsCover = if (album != null && onUseAsCover != null) {
                { fileId ->
                    onUseAsCover(album, fileId)
                    viewModel.setSelection(emptySet())
                }
            } else {
                null
            },
            onMakeOffline = {
                media.makeOffline(viewModel.selectedFileIds())
                viewModel.setSelection(emptySet())
            },
            onRemoveOffline = {
                media.removeOffline(viewModel.selectedFileIds())
                viewModel.setSelection(emptySet())
            },
            onEditMetadata = LocalMetadataEditLauncher.current?.let { launcher ->
                { mode ->
                    launcher.open(viewModel.selectedFileIds(), mode)
                    viewModel.setSelection(emptySet())
                }
            },
            onBackUp = viewModel::backUpSelection,
            onArchive = viewModel::archiveSelection,
            onUndoArchive = viewModel::undoArchive,
            onArchivedDismissed = viewModel::dismissArchived,
            onCopyEdits = viewModel::copyEdits,
            canCopyEdits = viewModel::canCopyEdits,
            onPasteEdits = viewModel::pasteEditsOnSelection,
            onUndoPaste = viewModel::undoPaste,
            onPastedDismissed = viewModel::dismissPasted,
            onApplyPreset = viewModel::applyPresetOnSelection,
            onCancelLook = viewModel::cancelLook,
            onUndoLook = viewModel::undoLook,
            onLookResultDismissed = viewModel::dismissLookResult,
            fileIds = viewModel::selectedFileIds,
            onCompare = LocalCompareLauncher.current?.let { launcher -> launcher::open },
            onCollage = LocalCollageLauncher.current?.let { launcher ->
                { ids -> launcher.open(CollageSource.Selection(ids)) }
            },
            culling = GridCulling(
                state = cullingState,
                onApply = culling::apply,
                onUndo = culling::undo,
                onFeedbackDone = culling::clearFeedback,
                onDismissProblem = culling::dismissProblem,
                onAutoAdvance = culling::setAutoAdvance,
            ),
        ),
        snackbar = snackbar,
    )
}

/**
 * "Add photos" inside the album [albumId] (AL-4): the library's own photos that are not in it yet, to pick; [onPicked]
 * gets the picked files (stacks with all their copies) and [onClose] closes the picker.
 */
@Composable
fun AlbumPickerRoute(
    albumId: Long,
    images: TileImageLoader,
    onPicked: (fileIds: List<Long>) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onLogIn: () -> Unit = {},
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(albumId) { viewModel.setPicker(albumId) }
    val tiles = remember(images, viewModel) { images.alsoOnBind(viewModel.tileProbes::shown) }
    AlbumPickerScreen(
        state = state,
        images = tiles,
        onColumns = viewModel::setColumns,
        onZoom = viewModel::setZoom,
        actions = PickerActions(
            onSelection = viewModel::setSelection,
            onClose = onClose,
            onAdd = {
                val ids = viewModel.selectedFileIds()
                if (ids.isNotEmpty()) onPicked(ids)
                onClose()
            },
            onRefresh = viewModel::refresh,
            onLogIn = onLogIn,
        ),
        modifier = modifier,
    )
}

/** Callbacks of the picker inside an album (AL-4). */
data class PickerActions(
    val onSelection: (Set<Long>) -> Unit = {},
    val onClose: () -> Unit = {},
    /** "Add": the picked photos go into the album. */
    val onAdd: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onLogIn: () -> Unit = {},
)

/**
 * A person's grid (PE-3): what the app does for "Not this person" and "Move to another person…". In the unassigned
 * faces (PE-4) [unassigned] makes the second "Assign to person…", and there is no "Not this person".
 */
class PersonSelection(
    val onNotThisPerson: (fileIds: List<Long>) -> Unit,
    val onMoveToPerson: (fileIds: List<Long>) -> Unit,
    val unassigned: Boolean = false,
)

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
    /**
     * Share sheet with the originals; null when sharing to other apps is turned off (managed configuration), which
     * also stops dragging photos out to other apps.
     */
    val onShare: (() -> Unit)? = {},
    val onSave: () -> Unit = {},
    /** "Export to folder" (SPEC §7.3, §7.24): the system folder picker, then the originals. */
    val onExport: () -> Unit = {},
    /** "Open with" for one photo (SPEC §7.24). */
    val onOpenWith: (fileId: Long) -> Unit = {},
    /**
     * "Share via Nextcloud" for one photo (SH-7): people, groups and links on the server; null where the server has no
     * Sharing API.
     */
    val onShareViaNextcloud: ((fileId: Long) -> Unit)? = null,
    /** Opens "Add to album" for the selection (AL-4); null where albums are not available. */
    val onAddToAlbum: (() -> Unit)? = null,
    /** "Share as link": an album with the selection and a public link (SH-4); null where it can't be made. */
    val onShareLink: (() -> Unit)? = null,
    /** In an album: takes the selection out of it (AL-5). */
    val onRemoveFromAlbum: (() -> Unit)? = null,
    /** "Tags…" for the selection (SPEC §7.10, TG-2); null where the server has no system tags. */
    val onEditTags: (() -> Unit)? = null,
    /** In a tag's grid: takes the tag from the selection (TG-2). */
    val onRemoveFromTag: (() -> Unit)? = null,
    /** In a person's grid: "Not this person" for the selection (PE-3). */
    val onNotThisPerson: (() -> Unit)? = null,
    /** In a person's grid: "Move to another person…" for the selection (PE-3). */
    val onMoveToPerson: (() -> Unit)? = null,
    /** [onMoveToPerson] is "Assign to person…" of the unassigned faces (PE-4). */
    val assignsToPerson: Boolean = false,
    /** In an album: "Use as album cover" for one photo (AL-7). */
    val onUseAsCover: ((fileId: Long) -> Unit)? = null,
    /** "Make available offline" and "Remove from offline" (SPEC §7.19). */
    val onMakeOffline: () -> Unit = {},
    val onRemoveOffline: () -> Unit = {},
    /**
     * "Adjust date and time…" and "Set location…" for the selection (SPEC §7.16); null where the app has no metadata
     * sheet. The sheet tells which photos it can't change.
     */
    val onEditMetadata: ((MetadataEditMode) -> Unit)? = null,
    /** "Back up now" on the selected device photos (SPEC §7.18.7); null where the Library has none. */
    val onBackUp: (() -> Unit)? = null,
    /** "Archive" (in the archive "Unarchive") for the selection (SPEC §7.13); null where it is not offered. */
    val onArchive: (() -> Unit)? = null,
    val onUndoArchive: () -> Unit = {},
    val onArchivedDismissed: () -> Unit = {},
    /** The selected photos' files, stacks with all their copies (a typed "add to Summer" in the palette, SPEC §7.7). */
    val fileIds: () -> List<Long> = { emptyList() },
    /** Ratings and flags (SPEC §7.8); null where the grid offers none. */
    val culling: GridCulling? = null,
    /** "Copy Edits" on one edited photo (SPEC §7.16, as iOS's grid menu); null where it is not offered. */
    val onCopyEdits: ((fileId: Long) -> Unit)? = null,
    /** Whether a photo's edit has a look to copy. */
    val canCopyEdits: (fileId: Long) -> Boolean = { false },
    /** "Paste Edits" on the selection; offered once Copy Edits took a look. */
    val onPasteEdits: (() -> Unit)? = null,
    val onUndoPaste: () -> Unit = {},
    val onPastedDismissed: () -> Unit = {},
    /** "Apply Preset ▸" on the selection (SPEC §7.16); null where it is not offered. */
    val onApplyPreset: ((EditPreset) -> Unit)? = null,
    /** Cancel while a look is written into files ("Apply Edits to the File"). */
    val onCancelLook: () -> Unit = {},
    val onUndoLook: () -> Unit = {},
    val onLookResultDismissed: () -> Unit = {},
    /** "Compare" for 2–4 photos (SPEC §7.8), by the tiles' file ids; null where it is not offered. */
    val onCompare: ((fileIds: List<Long>) -> Unit)? = null,
    /** "Create collage" for 1–12 photos (SPEC §8), by the tiles' file ids; null where it is not offered. */
    val onCollage: ((fileIds: List<Long>) -> Unit)? = null,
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
    albumHeader: @Composable (Album) -> Unit = {},
    onAddPhotos: (() -> Unit)? = null,
    folderSlots: FolderSlots = FolderSlots(),
    timelineHeader: @Composable () -> Unit = {},
    ratings: LibraryRatings? = null,
) {
    UndoSnackbars(state, selection, snackbar)
    val rejected = state.rejected
    if (rejected != null && ratings != null) DeleteRejectedDialog(rejected, ratings)
    state.lookProgress?.let { LookProgressDialog(it, selection.onCancelLook) }
    selection.culling?.let { CullingProblemDialog(it.state.problem, it.onDismissProblem) }
    BackHandler(enabled = state.selection.isNotEmpty()) { selection.onClear() }
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmDelete) DeleteStacksDialog(selection, onDismiss = { confirmDelete = false })
    // A delete that removes more than the selected photos (stacks) asks first (TL-6).
    val requestDelete = { if (selection.removesMore()) confirmDelete = true else selection.onDelete() }
    // The command palette acts on the selection (SPEC §7.7).
    val currentState by rememberUpdatedState(state)
    ProvidePaletteSelection { paletteSelection(currentState, selection, requestDelete, onOpenPhoto) }
    var refreshRequested by rememberSaveable { mutableStateOf(false) }
    if (!state.sync.running) refreshRequested = false
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (state.selection.isNotEmpty()) {
                SelectionBar(state, selection, requestDelete)
            } else {
                LibraryTopBar(state, fixedFilter, onBack, onFilter, actions, folderSlots.title, ratings)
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
                val body = @Composable {
                    LibraryBody(
                        state = state,
                        images = images,
                        onColumns = onColumns,
                        onOpenPhoto = onOpenPhoto,
                        onZoom = onZoom,
                        selection = selection,
                        requestDelete = requestDelete,
                        highlight = folderSlots.highlight,
                        actions = StateActions(
                            onRefresh = onRefresh,
                            onLogIn = onLogIn,
                            // In the Library tab a filter can be reset; a collection (fixedFilter) cannot.
                            onShowAll = if (fixedFilter == null) ({ onFilter(TimelineFilter.ALL) }) else null,
                            onAddPhotos = onAddPhotos,
                            folderEmpty = folderSlots.empty,
                        ),
                    )
                }
                WithHeader(state, folderSlots, albumHeader, timelineHeader, body)
            }
        }
    }
}

/** An album's header (AL-2) above [content]; it scrolls away with the photos and comes back at the top. */
@Composable
internal fun WithAlbumHeader(album: Album?, header: @Composable (Album) -> Unit, content: @Composable () -> Unit) {
    if (album != null) CollapsingHeader(header = { header(album) }, content = content) else content()
}

/** What the empty, offline and error states can do (SPEC §6.3). */
private class StateActions(
    val onRefresh: () -> Unit,
    val onLogIn: () -> Unit,
    val onShowAll: (() -> Unit)?,
    /** An empty album offers "Add photos" (AL-4). */
    val onAddPhotos: (() -> Unit)? = null,
    /** What a folder without photos shows: its subfolders, or that it has none (FS-1, FS-2). */
    val folderEmpty: @Composable () -> Unit = {},
)

/**
 * What the app adds to a folder's grid (FS-1, FS-2; the folders themselves live in another feature) or a memory's
 * (ME-4, the memories too): the top bar's
 * [title] and [actions], the [header] above the photos (breadcrumb and subfolders, it scrolls away with them), the
 * [breadcrumb] alone, and what shows instead of photos when the folder has none ([empty]). [highlight] is the photo
 * "Show in folder" (FS-3) came for: the grid scrolls to it and marks it with the cursor once it is there.
 */
class FolderSlots(
    val title: String? = null,
    val actions: @Composable () -> Unit = {},
    val header: @Composable () -> Unit = {},
    val breadcrumb: @Composable () -> Unit = {},
    val empty: @Composable () -> Unit = {},
    val highlight: Long? = null,
)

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
    highlight: Long? = null,
) {
    when (val content = state.content) {
        LibraryContent.Blank -> Unit

        LibraryContent.FirstSync -> LibrarySkeleton(state.sync, state.columns)

        LibraryContent.Offline -> OfflineMessage()

        is LibraryContent.Failed ->
            FailureMessage(content.failure, onRetry = actions.onRefresh, onLogIn = actions.onLogIn)

        LibraryContent.Empty -> if (state.slotted) {
            actions.folderEmpty()
        } else if (state.album != null) {
            val add = actions.onAddPhotos
            StateMessage(
                icon = Icons.Outlined.PhotoAlbum,
                title = stringResource(R.string.library_album_empty_title),
                message = stringResource(
                    if (add != null) R.string.library_album_empty_add_message else R.string.library_album_empty_message,
                ),
                action = add?.let { StateAction(stringResource(R.string.library_add_photos), it) },
            )
        } else if (state.tagId != null) {
            StateMessage(
                icon = Icons.AutoMirrored.Outlined.Label,
                title = stringResource(R.string.library_tag_empty_title),
                message = stringResource(R.string.library_tag_empty_message),
            )
        } else if (state.archive) {
            StateMessage(
                icon = Icons.Outlined.Archive,
                title = stringResource(R.string.library_archive_empty_title),
                message = stringResource(R.string.library_archive_empty_message),
            )
        } else {
            EmptyState(state.filter, actions)
        }

        LibraryContent.Photos ->
            LibraryPhotos(state, images, onColumns, onOpenPhoto, onZoom, selection, requestDelete, highlight)
    }
}

@Suppress("CyclomaticComplexMethod") // one title per source (album, folder, memory, tag, person…)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryTopBar(
    state: LibraryUiState,
    fixedFilter: TimelineFilter?,
    onBack: (() -> Unit)?,
    onFilter: (TimelineFilter) -> Unit,
    actions: @Composable () -> Unit,
    folderTitle: String? = null,
    ratings: LibraryRatings? = null,
) {
    val album = state.album
    TopAppBar(
        title = {
            Column {
                if (album != null) {
                    Text(album.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    AlbumLine(state)
                } else if (state.folderSource != null) {
                    Text(folderTitle.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    FolderLine(state)
                } else if (state.titledBySlots) {
                    Text(folderTitle.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else if (state.tagId != null) {
                    Text(state.tag?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TagLine(state)
                } else if (state.personId != null) {
                    Text(folderTitle.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TagLine(state)
                } else {
                    val title = if (state.archive) R.string.library_archive_title else fixedFilter?.label()
                    Text(stringResource(title ?: R.string.library_title))
                    SyncLine(state.sync, state.online)
                }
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
            // Only the Library itself has filters: not a collection, an album, a folder, the archive or a memory.
            val source = album != null || state.slotted || state.archive || state.tagId != null
            if (fixedFilter == null && !source) FilterMenu(state.filter, onFilter, ratings)
            actions()
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionBar(state: LibraryUiState, actions: SelectionActions, requestDelete: () -> Unit) {
    val selected = state.items.filterIsInstance<GridItem.Photo>().filter { it.entry.fileId in state.selection }
    // Device photos (SPEC §7.18.7) can only be backed up; the server's actions apply to the rest.
    val backUp = actions.onBackUp?.takeIf { selected.any { it.entry.isOnDevice } }
    val selectedPhotos = selected.filterNot { it.entry.isOnDevice }
    val allFavorite = selectedPhotos.isNotEmpty() && selectedPhotos.all { it.entry.favorite }
    // Others' photos in a shared album can only be looked at, shared and saved (SH-3).
    val anyOwn = selectedPhotos.any { it.entry.isInOwnFiles }
    val allOwn = selectedPhotos.all { it.entry.isInOwnFiles }
    TopAppBar(
        navigationIcon = {
            IconButton(onClick = actions.onClear) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.library_selection_cancel))
            }
        },
        title = { Text(pluralStringResource(R.plurals.library_selected, state.selection.size, state.selection.size)) },
        actions = {
            backUp?.let {
                IconButton(onClick = it) {
                    Icon(Icons.Outlined.CloudUpload, contentDescription = stringResource(R.string.library_back_up_now))
                }
            }
            if (selectedPhotos.isEmpty()) return@TopAppBar
            if (allOwn) {
                IconButton(onClick = actions.onFavorite) {
                    Icon(
                        if (allFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = stringResource(
                            if (allFavorite) R.string.library_unfavorite else R.string.library_favorite,
                        ),
                    )
                }
            }
            actions.onShare?.let { share ->
                IconButton(onClick = share) {
                    Icon(Icons.Default.Share, contentDescription = stringResource(R.string.library_share))
                }
            }
            val removeAction = actions.onRemoveFromAlbum?.takeIf { anyOwn || state.album?.sharedWithMe != true }
            val addAction = actions.onAddToAlbum
            when {
                removeAction != null -> IconButton(onClick = removeAction) {
                    Icon(
                        Icons.Outlined.RemoveCircleOutline,
                        contentDescription = stringResource(R.string.library_remove_from_album),
                    )
                }

                addAction != null -> IconButton(onClick = addAction) {
                    Icon(Icons.Outlined.LibraryAdd, contentDescription = stringResource(R.string.library_add_to_album))
                }

                else -> IconButton(onClick = actions.onSave) {
                    Icon(Icons.Outlined.Download, contentDescription = stringResource(R.string.library_save))
                }
            }
            if (allOwn) {
                IconButton(onClick = requestDelete) {
                    Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.library_delete))
                }
            }
            val presets = actions.onApplyPreset?.let { apply -> PresetMenu(state.presets, apply) }
            OverflowMenu(overflowEntries(state, actions, selectedPhotos), presets) { submenu, onSubmenu, close ->
                CullingMenuSection(actions.culling, selectedPhotos, submenu, onSubmenu) { command ->
                    close()
                    actions.culling?.onApply?.invoke(command, actions.fileIds())
                }
            }
        },
    )
}

/**
 * Save, in an album "Add to album" and "Use as album cover" (AL-7), available offline (SPEC §7.19) and export (§7.24):
 * the selection bar's overflow, so the bar keeps room for the count (360 dp).
 */
@Suppress("CyclomaticComplexMethod") // each entry shows only where it applies
private fun overflowEntries(
    state: LibraryUiState,
    actions: SelectionActions,
    selectedPhotos: List<GridItem.Photo>,
): List<Pair<Int, () -> Unit>> = buildList {
    val removeAction = actions.onRemoveFromAlbum
    val addAction = actions.onAddToAlbum
    if (removeAction != null && addAction != null) add(R.string.library_add_to_album to addAction)
    if (removeAction != null || addAction != null) add(R.string.library_save to actions.onSave)
    // Only own photos go into the link's album; the sheet tells what is left out (SH-4).
    actions.onShareLink?.takeIf { selectedPhotos.any { it.entry.canBeInAlbumLink } }
        ?.let { add(R.string.library_share_link to it) }
    // The cover of a shared album is its owner's to choose (SH-3).
    val useAsCover = actions.onUseAsCover?.takeIf { state.album?.sharedWithMe != true }
    val single = state.selection.singleOrNull()
    val shareViaNextcloud = actions.onShareViaNextcloud
    if (shareViaNextcloud != null && single != null) {
        add(R.string.library_share_via_nextcloud to { shareViaNextcloud(single) })
    }
    if (useAsCover != null && single != null) add(R.string.library_use_as_cover to { useAsCover(single) })
    compareTargets(state, actions, selectedPhotos)?.let { (compare, ids) ->
        add(R.string.library_compare to { compare(ids) })
    }
    collageTargets(state, actions, selectedPhotos)?.let { (collage, ids) ->
        add(R.string.library_create_collage to { collage(ids) })
    }
    addAll(editLookEntries(state, actions, selectedPhotos))
    addAll(tagEntries(state, actions, selectedPhotos))
    addAll(personEntries(actions))
    addAll(metadataEntries(actions, selectedPhotos))
    if (selectedPhotos.any { !it.entry.offlinePinned }) add(R.string.library_make_offline to actions.onMakeOffline)
    if (selectedPhotos.any { it.entry.offlinePinned }) add(R.string.library_remove_offline to actions.onRemoveOffline)
    add(R.string.library_export to actions.onExport)
    // Only own files can be archived (SPEC §7.13, as the web app).
    val archive = actions.onArchive?.takeIf { selectedPhotos.all { it.entry.isInOwnFiles } }
    if (archive != null) add((if (state.archive) R.string.library_unarchive else R.string.library_archive) to archive)
}

/**
 * The selection's overflow: [entries], then [extra] (Flag and Rating, SPEC §7.8), whose submenus show in the menu's
 * place; a command of a submenu closes the menu.
 */
@Composable
private fun OverflowMenu(
    entries: List<Pair<Int, () -> Unit>>,
    presets: PresetMenu? = null,
    extra: @Composable (
        submenu: CullingSubmenu?,
        onSubmenu: (CullingSubmenu?) -> Unit,
        close: () -> Unit,
    ) -> Unit = { _, _, _ -> },
) {
    var open by remember { mutableStateOf(false) }
    var submenu by remember { mutableStateOf<CullingSubmenu?>(null) }
    var presetsOpen by remember { mutableStateOf(false) }
    val close = {
        open = false
        submenu = null
        presetsOpen = false
    }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.library_more))
        }
        DropdownMenu(expanded = open, onDismissRequest = close) {
            if (presetsOpen && presets != null) {
                PresetSubmenu(presets.presets, onBack = { presetsOpen = false }) { preset ->
                    close()
                    presets.onApply(preset)
                }
                return@DropdownMenu
            }
            if (submenu == null) {
                entries.forEach { (label, action) ->
                    if (label == APPLY_PRESET) {
                        if (presets != null) ApplyPresetEntry { presetsOpen = true }
                        return@forEach
                    }
                    DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = {
                        close()
                        action()
                    })
                }
            }
            extra(submenu, { submenu = it }, close)
        }
    }
}

/** Under an album's name: its place and how many items it has (AL-2). */
@Composable
private fun AlbumLine(state: LibraryUiState) {
    val album = state.album ?: return
    val count = pluralStringResource(R.plurals.library_album_items, album.itemCount, album.itemCount)
    val text = when {
        !state.online -> stringResource(R.string.library_offline)
        album.location.isNotEmpty() -> stringResource(R.string.library_album_line, album.location, count)
        else -> count
    }
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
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
    val favorite = if (entry.favorite) ", " + resources.getString(R.string.library_tile_favorite) else ""
    val copies = entry.allFileIds.size
    val stack = if (copies > 1) ", " + resources.getQuantityString(R.plurals.library_tile_stack, copies, copies) else ""
    val offline = if (entry.availableOffline) ", " + resources.getString(R.string.library_tile_offline) else ""
    val partner = entry.partner?.let { ", " + resources.getString(R.string.library_tile_partner, it) }.orEmpty()
    val device = when (entry.device) {
        null -> ""
        DeviceBackup.NOT_BACKED_UP -> ", " + resources.getString(R.string.library_tile_not_backed_up)
        DeviceBackup.UPLOADING -> ", " + resources.getString(R.string.library_tile_backing_up)
        DeviceBackup.FAILED -> ", " + resources.getString(R.string.library_tile_backup_failed)
    }
    return text + favorite + stack + offline + partner + device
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
internal fun LibrarySkeleton(sync: SyncStatus, columns: Int) {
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
