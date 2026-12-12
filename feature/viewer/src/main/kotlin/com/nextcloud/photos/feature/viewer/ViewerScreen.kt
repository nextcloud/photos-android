/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import android.net.Uri
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MotionPhotosOn
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.data.cast.CastState
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.designsystem.StateAction
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.model.ArchivePaths
import com.nextcloud.photos.core.model.FolderLocation
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.OfflineQuality
import com.nextcloud.photos.core.model.PhotoFace
import com.nextcloud.photos.core.ui.CompareLauncher
import com.nextcloud.photos.core.ui.CullingFeedbackOverlay
import com.nextcloud.photos.core.ui.CullingMarkPill
import com.nextcloud.photos.core.ui.CullingMenuEntries
import com.nextcloud.photos.core.ui.CullingSubmenu
import com.nextcloud.photos.core.ui.CullingSubmenuItems
import com.nextcloud.photos.core.ui.CullingViewModel
import com.nextcloud.photos.core.ui.LocalCompareLauncher
import com.nextcloud.photos.core.ui.LocalMetadataEditLauncher
import com.nextcloud.photos.core.ui.LocalPostcardLauncher
import com.nextcloud.photos.core.ui.LocalStickerLauncher
import com.nextcloud.photos.core.ui.OfflineBanner
import com.nextcloud.photos.core.ui.ProvidePaletteSelection
import com.nextcloud.photos.core.ui.rememberMediaActions
import com.nextcloud.photos.feature.viewer.cast.CastButton
import com.nextcloud.photos.feature.viewer.cast.CastControl
import com.nextcloud.photos.feature.viewer.cast.CastingMessage
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.cancellation.CancellationException

/**
 * The full-screen viewer (SPEC §7.2): pager over the timeline (VW-1), zoom, swipe down to close, videos and Live
 * Photos (VW-2), favourite, info and delete with Undo (VW-3).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewerRoute(
    fileId: Long,
    image: ViewerImage,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    albumId: Long? = null,
    folder: String? = null,
    onAddToAlbum: ((fileIds: List<Long>) -> Unit)? = null,
    onShareViaNextcloud: ((fileId: Long) -> Unit)? = null,
    onShareLink: ((fileIds: List<Long>) -> Unit)? = null,
    archive: Boolean = false,
    tag: Long? = null,
    onEditTags: ((fileIds: List<Long>) -> Unit)? = null,
    transition: ViewerTransition = rememberViewerTransition(),
    memory: String? = null,
    map: String? = null,
    locationMap: LocationMap? = null,
    person: Long? = null,
    onShowInFolder: ((location: FolderLocation, fileId: Long) -> Unit)? = null,
    search: String? = null,
    smartAlbum: String? = null,
    insights: String? = null,
    onEdit: ((fileId: Long) -> Unit)? = null,
    onThenAndNow: ((fileId: Long) -> Unit)? = null,
    viewModel: ViewerViewModel = hiltViewModel<ViewerViewModel, ViewerViewModel.Factory> {
        it.create(
            ViewerStart(fileId, albumId, folder, archive, memory, tag, map, person, search, smartAlbum, insights),
        )
    },
    culling: CullingViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (!state.loaded) return
    val ids = state.fileIds
    val startPage = remember(state.loaded) { ids.indexOf(viewModel.initialFileId).coerceAtLeast(0) }
    if (ids.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    // The info pane's map (SPEC §7.4, MP-2), from the app.
    CompositionLocalProvider(LocalLocationMap provides locationMap) {
        ViewerContent(
            state,
            startPage,
            image,
            onClose,
            viewModel,
            transition,
            modifier,
            onAddToAlbum,
            onShareViaNextcloud,
            onShareLink,
            onEditTags,
            onShowInFolder,
            onEdit,
            culling,
            onThenAndNow,
        )
    }
}

// The viewer's actions come from the app (albums, sharing, tags).
@Suppress("LongParameterList", "CyclomaticComplexMethod")
@Composable
private fun ViewerContent(
    state: ViewerUiState,
    startPage: Int,
    image: ViewerImage,
    onClose: () -> Unit,
    viewModel: ViewerViewModel,
    transition: ViewerTransition,
    modifier: Modifier = Modifier,
    onAddToAlbum: ((List<Long>) -> Unit)? = null,
    onShareViaNextcloud: ((Long) -> Unit)? = null,
    onShareLink: ((List<Long>) -> Unit)? = null,
    onEditTags: ((List<Long>) -> Unit)? = null,
    onShowInFolder: ((FolderLocation, Long) -> Unit)? = null,
    onEdit: ((Long) -> Unit)? = null,
    cullingModel: CullingViewModel? = null,
    onThenAndNow: ((Long) -> Unit)? = null,
) {
    val ids = state.fileIds
    val pager = rememberPagerState(initialPage = startPage) { ids.size }
    // The copy each stack page shows (VW-6); a page without stack shows its own file.
    val shown = remember { mutableStateMapOf<Long, Long>() }
    val currentId = ids.getOrNull(pager.currentPage.coerceIn(0, ids.lastIndex))
    val currentShownId = currentId?.let { shown[it] ?: it }
    val current by remember(currentShownId) {
        currentShownId?.let { viewModel.item(it) } ?: kotlinx.coroutines.flow.flowOf(null)
    }.collectAsState(initial = null)
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val media = rememberMediaActions(onMessage = { scope.launch { snackbar.showSnackbar(it) } })
    DeletedSnackbar(snackbar, state.deleted != null, viewModel)
    ArchivedSnackbar(snackbar, state.archived, viewModel)
    val cast = viewerCast(current, viewModel)
    // Opens out of the tile and closes into the tile of the photo shown then (SPEC §6.2).
    val close = transitionClose(transition, currentId, current, scope, onClose)
    val culling = viewerCulling(cullingModel, viewModel, currentId) { pager.turn(1, scope) }
    ViewerKeys(viewerKeyActions(state, pager, scope, current, currentId, viewModel, close, culling))
    val files = ViewerFileActions(
        onShare = { item: MediaItem -> media.share(listOf(item.fileId)) }.takeIf { media.canShare },
        onSave = { item -> media.save(listOf(item.fileId)) },
        onExport = { item -> media.export(listOf(item.fileId)) },
        onOpenWith = { item: MediaItem -> media.openWith(item.fileId) }.takeIf { media.canShare },
        // "Use as" (VW-7A) hands the original to another app, like "Open with".
        onUseAs = { item: MediaItem -> media.useAs(item.fileId) }.takeIf { media.canShare },
        onSticker = LocalStickerLauncher.current?.let { sticker -> { item: MediaItem -> sticker.open(item.fileId) } },
        onCompare = LocalCompareLauncher.current?.let { launcher -> launcher::open },
        // A postcard goes out as a public link (SPEC §8): not where sharing is turned off.
        onPostcard = LocalPostcardLauncher.current?.takeIf { media.canShare }?.let { postcard ->
            { item: MediaItem -> postcard.open(item.fileId) }
        },
        onShareViaNextcloud = onShareViaNextcloud?.let { share ->
            { item: MediaItem -> share(item.fileId) }
        },
        // An album with this photo and a public link (SH-4); a link leaves the server like Share.
        onShareLink = shareLinkAction(onShareLink, media.canShare),
        // "Tags…" on all copies of a stack (TL-6).
        onEditTags = onEditTags?.let { edit ->
            { item: MediaItem -> edit(viewModel.filesOf(currentId ?: item.fileId)) }
        },
        // "Show in folder" (FS-3): the photo's folder, not the one the viewer pages through.
        onShowInFolder = onShowInFolder?.let { show ->
            { item: MediaItem ->
                FolderLocation.of(item)?.takeIf { it.path != viewModel.folder }
                    ?.let { location -> { show(location, item.fileId) } }
            }
        },
        // The editor (SPEC §7.16) for the copy shown.
        onEdit = onEdit?.let { edit -> { item: MediaItem -> edit(item.fileId) } },
        onThenAndNow = thenAndNowAction(onThenAndNow, currentShownId, viewModel),
        culling = culling,
        onOffline = { item, keep ->
            if (keep) {
                media.makeOffline(
                    listOf(item.fileId),
                )
            } else {
                media.removeOffline(listOf(item.fileId))
            }
        },
    )
    // The command palette acts on the photo shown (SPEC §7.7).
    val metadata = LocalMetadataEditLauncher.current
    ProvidePaletteSelection {
        current?.let { item ->
            viewerPaletteSelection(item, currentId ?: item.fileId, viewModel, files, onAddToAlbum, metadata)
        }
    }
    // Swipe down to close (VW-1): the page follows the finger and fades the background.
    var dragY by remember { mutableFloatStateOf(0f) }
    var anyZoomed by remember { mutableStateOf(false) }
    ViewerWithInfo(current.takeIf { state.infoVisible }, viewModel, modifier, onEditTags) {
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    val dragFade = (1f - kotlin.math.abs(dragY) / CLOSE_DISTANCE).coerceIn(0f, 1f)
                    drawRect(Color.Black.copy(alpha = transition.backgroundAlpha(dragFade)))
                }
                .swipeDownToClose(
                    enabled = !anyZoomed && transition.settled,
                    offset = { dragY },
                    onOffset = { dragY = it },
                    onClose = close,
                ),
        ) {
            ViewerPager(
                ids = ids,
                pager = pager,
                shown = shown,
                anyZoomed = anyZoomed,
                image = image,
                viewModel = viewModel,
                autoOriginals = state.autoOriginals,
                online = state.online,
                castingTo = (cast.state as? CastState.Connected)?.device,
                onZoomChanged = { anyZoomed = it },
                onClose = close,
                modifier = Modifier.viewerTransition(
                    transition = transition,
                    photoSize = { current?.let { item -> photoSize(item) } },
                    dragY = { dragY },
                ),
            )
            val chrome = transition.showsChrome(state.chromeVisible, dragY)
            val members = currentId?.let { state.stacks[it] }
            if (chrome && currentId != null && members != null) {
                StackStrip(
                    members = members,
                    shownId = currentShownId ?: currentId,
                    image = image,
                    viewModel = viewModel,
                    onShow = { shown[currentId] = it },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
            // The photo's stars and flag (SPEC §7.8), and the confirmation after a key or menu command.
            val rated = current?.takeIf { chrome && culling?.rates(it) == true }
            if (culling != null && rated != null) {
                CullingMarkPill(
                    culling.state.mark(currentId ?: rated.fileId),
                    Modifier.align(Alignment.BottomStart).navigationBarsPadding()
                        .padding(start = 16.dp, bottom = if (members != null) STRIP_CLEARANCE else 16.dp),
                )
            }
            culling?.let { CullingFeedbackOverlay(it.state.feedback, it.onFeedbackDone, Modifier.fillMaxSize()) }
            AnimatedVisibility(chrome, enter = fadeIn(), exit = fadeOut()) {
                ViewerTopBar(
                    current = current,
                    leaderId = currentId,
                    onClose = close,
                    viewModel = viewModel,
                    files = files,
                    online = state.online,
                    onAddToAlbum = onAddToAlbum,
                    cast = cast,
                )
            }
            SnackbarHost(snackbar, modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp))
        }
    }
}

/** Expanded windows show the info pane beside the photo, others as a bottom sheet (SPEC §6.1, §7.4). */
@Composable
private fun ViewerWithInfo(
    infoItem: MediaItem?,
    viewModel: ViewerViewModel,
    modifier: Modifier = Modifier,
    onEditTags: ((List<Long>) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val exif = infoItem?.let { item ->
        produceState<ExifState>(ExifState.Loading, item.fileId, item.etag) { value = viewModel.exif(item) }.value
    }
    val tags = infoTags(infoItem, viewModel, onEditTags)
    val faces = infoItem?.let { item ->
        produceState(emptyList<PhotoFace>(), item.fileId) { value = viewModel.faces(item) }.value
    }.orEmpty()
    val edits = infoEdits(infoItem, viewModel, LocalMetadataEditLauncher.current)
    BoxWithConstraints(modifier.fillMaxSize()) {
        val wide = maxWidth >= EXPANDED_WIDTH
        val pane: (@Composable () -> Unit)? = if (wide && infoItem != null && exif != null) {
            {
                InfoPane(
                    infoItem,
                    exif,
                    onClose = { viewModel.showInfo(false) },
                    tags = tags,
                    edits = edits,
                    faces = faces,
                )
            }
        } else {
            null
        }
        ViewerInfoLayout(pane = pane, content = content)
        if (!wide && infoItem != null && exif != null) {
            InfoSheet(infoItem, exif, onDismiss = {
                viewModel.showInfo(false)
            }, tags = tags, edits = edits, faces = faces)
        }
    }
}

/** The pages; each stack page shows the copy chosen in the strip. */
@Composable
private fun ViewerPager(
    ids: List<Long>,
    pager: PagerState,
    shown: Map<Long, Long>,
    anyZoomed: Boolean,
    image: ViewerImage,
    viewModel: ViewerViewModel,
    autoOriginals: Boolean,
    online: Boolean,
    castingTo: String?,
    onZoomChanged: (Boolean) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    HorizontalPager(
        state = pager,
        key = { ids[it] },
        beyondViewportPageCount = 1,
        userScrollEnabled = !anyZoomed,
        modifier = modifier.fillMaxSize(),
    ) { page ->
        val leaderId = ids[page]
        val shownId = shown[leaderId] ?: leaderId
        val item by remember(shownId) { viewModel.item(shownId) }.collectAsState(initial = null)
        item?.let {
            Page(
                item = it,
                isCurrent = page == pager.currentPage,
                image = image,
                viewModel = viewModel,
                autoOriginals = autoOriginals,
                online = online,
                castingTo = castingTo,
                onTap = viewModel::toggleChrome,
                onZoomChanged = { zoomed -> if (page == pager.currentPage) onZoomChanged(zoomed) },
                onClose = onClose,
            )
        }
    }
}

/**
 * Opens the viewer out of the tile once the photo is known, and returns the close action, which lands the photo in its
 * tile first; predictive back moves it along with the gesture (SPEC §6.2).
 */
@Composable
private fun transitionClose(
    transition: ViewerTransition,
    currentId: Long?,
    current: MediaItem?,
    scope: kotlinx.coroutines.CoroutineScope,
    onClose: () -> Unit,
): () -> Unit {
    val morph = current?.kind != MediaKind.VIDEO
    val loaded = current != null
    LaunchedEffect(loaded) { if (loaded) currentId?.let { transition.open(it, morph) } }
    ViewerBackHandler(transition, currentId, morph, scope, onClose)
    return {
        scope.launch {
            if (currentId == null) {
                onClose()
            } else if (transition.prepareClose(currentId, morph)) {
                transition.finishClose()
                onClose()
            }
        }
    }
}

/** The photo's size for the transition, when the server told it. */
private fun photoSize(item: MediaItem): IntSize? {
    val width = item.width ?: return null
    val height = item.height ?: return null
    return IntSize(width, height)
}

/** What the viewer's keys do (SPEC §6.6) on the page shown. */
@Suppress("LongParameterList") // the page, the pager and what acts on them
private fun viewerKeyActions(
    state: ViewerUiState,
    pager: PagerState,
    scope: kotlinx.coroutines.CoroutineScope,
    current: MediaItem?,
    currentId: Long?,
    viewModel: ViewerViewModel,
    onClose: () -> Unit,
    culling: ViewerCulling?,
) = ViewerKeyActions(
    onPrevious = { pager.turn(-1, scope) },
    onNext = { pager.turn(1, scope) },
    onClose = onClose,
    // Others' photos in a shared album can only be looked at (SH-3).
    onFavorite = {
        val item = current?.takeIf { it.isInOwnFiles }
        item?.let { viewModel.toggleFavorite(it, currentId ?: it.fileId) }
        item != null
    },
    onDelete = {
        val id = currentId?.takeIf { current?.isInOwnFiles != false }
        id?.let(viewModel::delete)
        id != null
    },
    onInfo = {
        viewModel.showInfo(!state.infoVisible)
        true
    },
    onUndo = {
        val deleted = state.deleted != null
        if (deleted) viewModel.undoDelete()
        deleted || culling?.onUndo?.invoke() == true
    },
    onCull = culling?.let { rating ->
        { command ->
            val item = current?.takeIf(rating::rates)
            item?.let { rating.onCommand(it, command) }
            item != null
        }
    },
)

/** Pages [by] pages on with an animation, as the keyboard's arrows do; returns whether there was a page. */
private fun PagerState.turn(by: Int, scope: kotlinx.coroutines.CoroutineScope): Boolean {
    val target = currentPage + by
    if (target !in 0 until pageCount) return false
    scope.launch { animateScrollToPage(target) }
    return true
}

/** Swipe down (or up) to close (VW-1): the page follows the finger; past a threshold the viewer closes. */
private fun Modifier.swipeDownToClose(
    enabled: Boolean,
    offset: () -> Float,
    onOffset: (Float) -> Unit,
    onClose: () -> Unit,
): Modifier = pointerInput(enabled) {
    if (!enabled) return@pointerInput
    detectVerticalDragGestures(
        onDragEnd = { if (kotlin.math.abs(offset()) > CLOSE_THRESHOLD) onClose() else onOffset(0f) },
        onDragCancel = { onOffset(0f) },
    ) { _, amount -> onOffset(offset() + amount) }
}

/** "Moved to Recently deleted" with Undo after a delete. */
@Composable
private fun DeletedSnackbar(snackbar: SnackbarHostState, deleted: Boolean, viewModel: ViewerViewModel) {
    val deletedText = stringResource(R.string.viewer_deleted)
    val undoText = stringResource(R.string.viewer_undo)
    LaunchedEffect(deleted) {
        if (!deleted) return@LaunchedEffect
        val result = snackbar.showSnackbar(deletedText, actionLabel = undoText)
        if (result == SnackbarResult.ActionPerformed) viewModel.undoDelete() else viewModel.dismissDeleted()
    }
}

/**
 * What the viewer does with the photo's file: share, save, export and "Open with" (VW-3, SPEC §7.24). Share and "Open
 * with" are null when the organization turned sharing to other apps off (`disableExternalSharing`, SPEC §5.1).
 */
@Suppress("LongParameterList") // one per action of the viewer's menu
internal class ViewerFileActions(
    val onShare: ((MediaItem) -> Unit)?,
    val onSave: (MediaItem) -> Unit,
    val onExport: (MediaItem) -> Unit,
    val onOpenWith: ((MediaItem) -> Unit)?,
    /** "Share via Nextcloud" (SH-7); null where the server has no Sharing API. */
    val onShareViaNextcloud: ((MediaItem) -> Unit)? = null,
    /** "Make available offline" (true) or "Remove from offline" (SPEC §7.19). */
    val onOffline: (MediaItem, Boolean) -> Unit,
    /** "Share as link" (SH-4); null where no album link can be made. */
    val onShareLink: ((MediaItem) -> Unit)? = null,
    /** "Tags…" (SPEC §7.10, TG-2); null where the server has no system tags. */
    val onEditTags: ((MediaItem) -> Unit)? = null,
    /**
     * "Show in folder" (FS-3): what opens the photo's folder, or null where it has none to show; null where the
     * server has no folders (Photos app).
     */
    val onShowInFolder: ((MediaItem) -> (() -> Unit)?)? = null,
    /** "Edit" (SPEC §7.16): the photo editor; null where it is not offered. */
    val onEdit: ((MediaItem) -> Unit)? = null,
    /** Flag and Rating (SPEC §7.8); null where the server keeps no ratings. */
    val culling: ViewerCulling? = null,
    /** "Use as…" (VW-7A): wallpaper, contact photo; null where sharing to other apps is turned off. */
    val onUseAs: ((MediaItem) -> Unit)? = null,
    /** "Make sticker" (SPEC §8); null where it is not offered. */
    val onSticker: ((MediaItem) -> Unit)? = null,
    /** "Compare" (SPEC §7.8) for a stack's 2–4 copies, by their file ids; null where it is not offered. */
    val onCompare: ((List<Long>) -> Unit)? = null,
    /** "Send as postcard…" (SPEC §8); null where it is not offered. */
    val onPostcard: ((MediaItem) -> Unit)? = null,
    /**
     * "Then and now" (iOS §15.6): what opens the photos taken here over the years, or null for a photo without them;
     * null where it is not offered.
     */
    val onThenAndNow: ((MediaItem) -> (() -> Unit)?)? = null,
)

/** Close, favourite, info and delete over the photo (VW-3). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ViewerTopBar(
    current: MediaItem?,
    leaderId: Long?,
    onClose: () -> Unit,
    viewModel: ViewerViewModel,
    files: ViewerFileActions,
    online: Boolean,
    onAddToAlbum: ((List<Long>) -> Unit)? = null,
    cast: CastControl = CastControl.None,
) {
    Column {
        ViewerTopBarActions(current, leaderId, onClose, viewModel, files, onAddToAlbum, cast)
        // Full-size previews and videos need the server; saved previews still show (SPEC §6.3).
        if (!online) OfflineBanner()
    }
}

@Suppress("CyclomaticComplexMethod") // each action shows only where it applies (own photos, albums, sharing)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ViewerTopBarActions(
    current: MediaItem?,
    leaderId: Long?,
    onClose: () -> Unit,
    viewModel: ViewerViewModel,
    files: ViewerFileActions,
    onAddToAlbum: ((List<Long>) -> Unit)?,
    cast: CastControl,
) {
    var menu by remember { mutableStateOf(false) }
    var submenu by remember { mutableStateOf<CullingSubmenu?>(null) }
    val offline by remember(current?.fileId) {
        current?.let { viewModel.offline(it.fileId) } ?: kotlinx.coroutines.flow.flowOf(OfflineState())
    }.collectAsState(initial = OfflineState())
    val pinned = offline.pinned
    val albumShared by viewModel.albumShared.collectAsState()
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Black.copy(alpha = CHROME_ALPHA),
            navigationIconContentColor = Color.White,
            actionIconContentColor = Color.White,
        ),
        title = {},
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.viewer_close))
            }
        },
        actions = {
            // Chromecast (SPEC §7.2): while a device is found or connected.
            CastButton(cast.state, onClick = cast.onPick)
            current?.let { item ->
                // Others' photos in a shared album can only be looked at, shared and saved (SH-3).
                val own = item.isInOwnFiles
                if (own) {
                    IconButton(onClick = { viewModel.toggleFavorite(item, leaderId ?: item.fileId) }) {
                        Icon(
                            if (item.favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = stringResource(
                                if (item.favorite) R.string.viewer_unfavorite else R.string.viewer_favorite,
                            ),
                        )
                    }
                }
                files.onShare?.let { share ->
                    IconButton(onClick = { share(item) }) {
                        Icon(Icons.Default.Share, contentDescription = stringResource(R.string.viewer_share))
                    }
                }
                // The editor (SPEC §7.16), also for others' photos: their edit is kept in the user's own folder, as
                // iOS; videos are not edited.
                files.onEdit?.takeIf { item.kind == MediaKind.IMAGE }?.let { edit ->
                    IconButton(onClick = { edit(item) }) {
                        Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.viewer_edit))
                    }
                }
                IconButton(onClick = { viewModel.showInfo(true) }) {
                    Icon(Icons.Outlined.Info, contentDescription = stringResource(R.string.viewer_info))
                }
                if (own) {
                    IconButton(onClick = { viewModel.delete(leaderId ?: item.fileId) }) {
                        Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.viewer_delete))
                    }
                }
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.viewer_more))
                }
                DropdownMenu(expanded = menu, onDismissRequest = {
                    menu = false
                    submenu = null
                }) {
                    val culling = files.culling?.takeIf { it.rates(item) }
                    // Flag and Rating (SPEC §7.8): their submenu in the menu's place.
                    submenu?.let { open ->
                        if (culling != null) {
                            CullingSubmenuItems(
                                submenu = open,
                                mark = culling.state.mark(leaderId ?: item.fileId),
                                onBack = { submenu = null },
                                onCommand = { command ->
                                    menu = false
                                    submenu = null
                                    culling.onCommand(item, command)
                                },
                                autoAdvance = culling.state.autoAdvance,
                                onAutoAdvance = culling.onAutoAdvance,
                            )
                        }
                        return@DropdownMenu
                    }
                    ShareMenuItems(item, files, onDone = { menu = false })
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.viewer_save)) },
                        onClick = {
                            menu = false
                            files.onSave(item)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.viewer_export)) },
                        onClick = {
                            menu = false
                            files.onExport(item)
                        },
                    )
                    // The photos taken within 100 m of this one over the years (as iOS, before Show in Folder).
                    files.onThenAndNow?.invoke(item)?.let { open ->
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.viewer_then_and_now)) },
                            onClick = {
                                menu = false
                                open()
                            },
                        )
                    }
                    // The folder the photo is in, with the photo marked (FS-3).
                    files.onShowInFolder?.invoke(item)?.let { show ->
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.viewer_show_in_folder)) },
                            onClick = {
                                menu = false
                                show()
                            },
                        )
                    }
                    // Only the user's own files can be in albums (AL-4).
                    if (onAddToAlbum != null && item.mountType.isNullOrEmpty() && own) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.viewer_add_to_album)) },
                            onClick = {
                                menu = false
                                onAddToAlbum(listOf(item.fileId))
                            },
                        )
                    }
                    // Tags go on the user's own files; the picker tells when this one can't change (SPEC §7.10).
                    files.onEditTags?.takeIf { own }?.let { edit ->
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.viewer_tags)) },
                            onClick = {
                                menu = false
                                edit(item)
                            },
                        )
                    }
                    // Date and place of the user's own files (SPEC §7.16), of all copies of a stack (TL-6).
                    if (own && item.mountType.isNullOrEmpty()) {
                        LocalMetadataEditLauncher.current?.let { launcher ->
                            MetadataMenuItems { mode ->
                                menu = false
                                launcher.open(viewModel.filesOf(leaderId ?: item.fileId), mode)
                            }
                        }
                    }
                    // Only the user's own files can be archived (SPEC §7.13, as the web app).
                    if (own && item.mountType.isNullOrEmpty()) {
                        val label = if (ArchivePaths.isArchived(item.path)) {
                            R.string.viewer_unarchive
                        } else {
                            R.string.viewer_archive
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(label)) },
                            onClick = {
                                menu = false
                                viewModel.archive(item, leaderId ?: item.fileId)
                            },
                        )
                    }
                    // A stack's 2–4 copies side by side, to keep the best one (SPEC §7.8).
                    val copies = viewModel.filesOf(leaderId ?: item.fileId)
                    files.onCompare?.takeIf { copies.size in CompareLauncher.COUNT }?.let { compare ->
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.viewer_compare)) },
                            onClick = {
                                menu = false
                                compare(copies)
                            },
                        )
                    }
                    // Paging through an own album: this photo can become its cover (AL-7).
                    if (viewModel.inAlbum && !albumShared) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.viewer_use_as_cover)) },
                            onClick = {
                                menu = false
                                viewModel.useAsAlbumCover(item.fileId)
                            },
                        )
                    }
                    // Available offline (SPEC §7.19): the original (or the 4096 preview) stays on the device.
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    if (pinned) R.string.viewer_remove_offline else R.string.viewer_make_offline,
                                ),
                            )
                        },
                        onClick = {
                            menu = false
                            files.onOffline(item, !pinned)
                        },
                    )
                    // Flag and Rating last (SPEC §7.8): their submenus replace the menu.
                    if (culling != null) CullingMenuEntries(onOpen = { submenu = it })
                }
            }
        },
    )
}

/** The copies of a stack (VW-6): picture of each; the chosen one is shown and used for info. */
@Composable
private fun StackStrip(
    members: List<Long>,
    shownId: Long,
    image: ViewerImage,
    viewModel: ViewerViewModel,
    onShow: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = CHROME_ALPHA))
            .navigationBarsPadding()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        items(members, key = { it }) { id ->
            val member by remember(id) { viewModel.item(id) }.collectAsState(initial = null)
            val label = member?.let { "${it.name}, ${it.mimeType.substringAfter('/').uppercase()}" }.orEmpty()
            Box(
                Modifier
                    .size(STRIP_TILE)
                    .border(if (id == shownId) 2.dp else 0.dp, Color.White, RoundedCornerShape(6.dp))
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClickLabel = label) { onShow(id) }
                    .semantics {
                        contentDescription = label
                        selected = id == shownId
                    },
            ) {
                member?.let { image.Content(it, zoomed = false, local = null, modifier = Modifier.fillMaxSize()) }
            }
        }
    }
}

@Suppress("CyclomaticComplexMethod") // photo or video, Live, originals, offline copy, edit
@Composable
private fun Page(
    item: MediaItem,
    isCurrent: Boolean,
    image: ViewerImage,
    viewModel: ViewerViewModel,
    autoOriginals: Boolean,
    online: Boolean,
    castingTo: String?,
    onTap: () -> Unit,
    onZoomChanged: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val zoom = remember(item.fileId) { ZoomState() }
    // A copy kept offline (SPEC §7.19) comes first: the current version, or any version while offline.
    val offline by remember(item.fileId) { viewModel.offline(item.fileId) }.collectAsState(initial = OfflineState())
    val local = offline.copy?.takeIf { it.etag == item.etag || !online }
    val localOriginal = local?.takeIf { it.quality == OfflineQuality.ORIGINALS }?.file
    LaunchedEffect(isCurrent) { if (!isCurrent) zoom.reset() }
    LaunchedEffect(zoom.isZoomed) { onZoomChanged(zoom.isZoomed) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (item.kind == MediaKind.VIDEO) {
            VideoContent(item, localOriginal, isCurrent, viewModel, castingTo)
        } else {
            var playingLive by remember(item.fileId) { mutableStateOf(false) }
            // The motion part is looked up once the page is shown (a motion photo's header is read then, SPEC §5.4).
            var motion by remember(item.fileId, item.etag) { mutableStateOf<LiveMotion?>(null) }
            LaunchedEffect(item.fileId, item.etag, isCurrent) {
                if (isCurrent && motion == null) motion = viewModel.liveMotion(item)
            }
            val live = motion?.fromCopy(localOriginal)
            val edited by remember(item.fileId) { viewModel.edited(item.fileId) }.collectAsState(initial = false)
            // Beyond the 4096 preview the original's visible part is drawn over it (SPEC §5.4); one kept offline is
            // there without downloading, so it is used by itself.
            val original = rememberOriginal(
                item = item,
                zoom = zoom,
                current = isCurrent,
                automatic = autoOriginals || localOriginal != null,
                load = { photo, progress -> localOriginal ?: viewModel.original(photo, progress) },
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .onSizeChanged { original.container = it.toSize() }
                    .zoomable(
                        zoom,
                        onTap,
                        onHold = live?.let { { held -> playingLive = held } },
                        // Pinching the photo smaller than the screen closes the viewer into its tile (SPEC §7.2).
                        onPinchClose = onClose.takeIf { isCurrent },
                    ),
            ) {
                image.Content(item, zoom.isZoomed, local?.file, Modifier.fillMaxSize())
                val source = original.source
                // An edited photo shows its edit (SPEC §7.16): not the unedited original's tiles.
                if (source != null && original.needed && !edited) OriginalImage(source, zoom, Modifier.fillMaxSize())
            }
            if (live != null) LivePhoto(live, viewModel, playingLive && isCurrent) { playingLive = it }
            if (isCurrent && !edited) {
                OriginalChip(
                    original,
                    Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp),
                )
            }
        }
    }
}

/** The motion of a motion photo kept offline plays from the copy (SPEC §7.19). */
private fun LiveMotion.fromCopy(localOriginal: java.io.File?): LiveMotion =
    if (clip != null && localOriginal != null) copy(url = Uri.fromFile(localOriginal).toString()) else this

/** A video page: from the copy kept offline, else from the server; "Try again" after a failure. */
@Composable
private fun VideoContent(
    item: MediaItem,
    localOriginal: java.io.File?,
    isCurrent: Boolean,
    viewModel: ViewerViewModel,
    castingTo: String?,
) {
    // While casting, the video plays on the TV (SPEC §7.2).
    if (castingTo != null) return CastingMessage(castingTo)
    val client by produceState<okhttp3.OkHttpClient?>(null) { value = viewModel.httpClient() }
    val url by produceState<String?>(null, item.fileId) { value = viewModel.davUrl(item) }
    val http = client
    val src = localOriginal?.let { Uri.fromFile(it).toString() } ?: url
    // A failed video (offline, server error) offers "Try again", which starts a new player.
    var attempt by remember(item.fileId) { mutableIntStateOf(0) }
    var failed by remember(item.fileId) { mutableStateOf(false) }
    if (failed) {
        VideoUnavailable(onRetry = {
            failed = false
            attempt++
        })
    } else if (http != null && src != null) {
        key(attempt) {
            VideoPlayer(
                url = src,
                client = http,
                playing = isCurrent,
                modifier = Modifier.fillMaxSize(),
                onError = { failed = true },
            )
        }
    }
}

/**
 * Live Photos and motion photos play their motion part while the photo or the Live button is held, or once after a
 * tap on the button (SPEC §5.4).
 */
@Composable
private fun LivePhoto(motion: LiveMotion, viewModel: ViewerViewModel, playing: Boolean, onPlaying: (Boolean) -> Unit) {
    val client by produceState<okhttp3.OkHttpClient?>(null) { value = viewModel.httpClient() }
    val hint = stringResource(R.string.viewer_live_hint)
    Box(Modifier.fillMaxSize()) {
        val http = client
        if (playing && http != null) {
            VideoPlayer(
                url = motion.url,
                client = http,
                playing = true,
                controls = false,
                muted = false,
                clip = motion.clip,
                modifier = Modifier.fillMaxSize(),
                onEnded = { onPlaying(false) },
                onError = { onPlaying(false) },
            )
        }
        AssistChip(
            onClick = {},
            label = { Text(stringResource(R.string.viewer_live)) },
            leadingIcon = { Icon(Icons.Outlined.MotionPhotosOn, contentDescription = null) },
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(16.dp)
                .semantics { contentDescription = hint }
                .pointerInput(Unit) {
                    detectTapGestures(onPress = {
                        onPlaying(true)
                        val tapped = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { tryAwaitRelease() }
                        // A tap plays the motion once to its end; holding plays it until released.
                        if (tapped == null) {
                            tryAwaitRelease()
                            onPlaying(false)
                        }
                    })
                },
        )
    }
}

/** A video that could not be loaded (SPEC §6.3), with "Try again". Light on the viewer's black background. */
@Composable
internal fun VideoUnavailable(onRetry: () -> Unit, modifier: Modifier = Modifier) {
    PhotosTheme(darkTheme = true) {
        StateMessage(
            icon = Icons.Outlined.VideocamOff,
            title = stringResource(R.string.viewer_video_failed_title),
            message = stringResource(R.string.viewer_video_failed_message),
            action = StateAction(stringResource(R.string.viewer_try_again), onRetry),
            modifier = modifier,
        )
    }
}

private const val CLOSE_DISTANCE = 1200f

/** Material's expanded window width class starts here. */
private val EXPANDED_WIDTH = 840.dp
private val STRIP_TILE = 56.dp

/** Room for the stack strip below the rating pill. */
private val STRIP_CLEARANCE = STRIP_TILE + 32.dp
private const val CLOSE_THRESHOLD = 250f
private const val CHROME_ALPHA = 0.4f

/**
 * Back and predictive back close the viewer into the tile (SPEC §6.2). The handler stays enabled while the viewer
 * closes: a gesture marks the viewer closing as soon as it starts, and a handler that turned itself off then left the
 * gesture's end to the activity, which closed the app.
 */
@Composable
internal fun ViewerBackHandler(
    transition: ViewerTransition,
    currentId: Long?,
    morph: Boolean,
    scope: kotlinx.coroutines.CoroutineScope,
    onClose: () -> Unit,
) {
    PredictiveBackHandler { events ->
        val id = currentId ?: return@PredictiveBackHandler onClose()
        // Already closing (the close button, or another back): the viewer goes away on its own.
        if (!transition.prepareClose(id, morph)) return@PredictiveBackHandler events.collect {}
        try {
            events.collect { transition.follow(it.progress) }
        } catch (cancelled: CancellationException) {
            scope.launch { transition.cancelClose() }
            throw cancelled
        }
        transition.finishClose()
        onClose()
    }
}
