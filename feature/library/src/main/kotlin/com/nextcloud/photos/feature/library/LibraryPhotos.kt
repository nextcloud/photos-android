/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import android.content.ClipData
import android.content.ClipDescription
import android.content.Context
import android.os.PersistableBundle
import androidx.activity.compose.ReportDrawn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import com.nextcloud.photos.core.data.media.OriginalUris
import com.nextcloud.photos.core.domain.timeline.GridItem
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.CullingCommand
import com.nextcloud.photos.core.model.LibraryZoomLevel
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.ui.CullingFeedbackOverlay
import com.nextcloud.photos.core.ui.CullingKeys
import com.nextcloud.photos.core.ui.CullingSubmenu
import com.nextcloud.photos.core.ui.KeyPress
import com.nextcloud.photos.core.ui.KeyShortcuts
import com.nextcloud.photos.core.ui.cullingDescription
import com.nextcloud.photos.core.ui.cullingShortcuts
import com.nextcloud.photos.feature.library.grid.GridCursor
import com.nextcloud.photos.feature.library.grid.GridMove
import com.nextcloud.photos.feature.library.grid.GridPointer
import com.nextcloud.photos.feature.library.grid.GridScrollRequest
import com.nextcloud.photos.feature.library.grid.GridZoom
import com.nextcloud.photos.feature.library.grid.LazyTimelineGrid
import com.nextcloud.photos.feature.library.grid.LocalLazyGridTiles
import com.nextcloud.photos.feature.library.grid.TileAction
import com.nextcloud.photos.feature.library.grid.TileImageLoader
import com.nextcloud.photos.feature.library.grid.TimelineGrid
import com.nextcloud.photos.feature.library.grid.rememberHeaderLabels
import com.nextcloud.photos.feature.library.zoom.LibraryZoomContent
import com.nextcloud.photos.feature.library.zoom.ZoomNavigator
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt

/** A right click on a photo, at [x], [y] in the grid. */
private data class PhotoMenuRequest(val photo: GridItem.Photo, val x: Float, val y: Float)

/**
 * The photos at their zoom level, with keyboard, mouse and drag and drop (SPEC §6.4, §6.6): the keyboard cursor and
 * shortcuts, the context menu on a right click, and photos dragged out to other apps. [highlight] (FS-3, "Show in
 * folder") is scrolled to and gets the cursor once it is in the grid, once.
 */
@Suppress("CyclomaticComplexMethod") // keys, pointer, menus, ratings and the zoom levels meet here
@Composable
internal fun LibraryPhotos(
    state: LibraryUiState,
    images: TileImageLoader,
    onColumns: (Int) -> Unit,
    onOpenPhoto: (Long) -> Unit,
    onZoom: (LibraryZoomLevel) -> Unit,
    selection: SelectionActions,
    requestDelete: () -> Unit,
    highlight: Long? = null,
) {
    val resources = LocalResources.current
    val context = LocalContext.current
    val dates = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG) }
    val navigator = remember { ZoomNavigator() }
    var cursor by rememberSaveable { mutableStateOf<Long?>(null) }
    var menu by remember { mutableStateOf<PhotoMenuRequest?>(null) }
    // "Show in folder" (FS-3): the photo (or its stack) once the folder's photos are there, then never again.
    var highlighted by rememberSaveable { mutableStateOf(false) }
    val reveal = highlight?.takeIf { !highlighted }?.let { GridCursor.photoOf(state.items, it) }
    LaunchedEffect(reveal) {
        if (reveal != null) {
            cursor = reveal
            highlighted = true
        }
    }
    val revealRequest = remember(reveal) { reveal?.let { GridScrollRequest(it) } }
    val dragLabel = stringResource(R.string.library_drag_label)
    val commands = LibraryCommands(
        state = state,
        navigator = navigator,
        cursor = cursor,
        onCursor = { cursor = it },
        onOpenPhoto = onOpenPhoto,
        selection = selection,
        requestDelete = requestDelete,
        rtl = LocalLayoutDirection.current == LayoutDirection.Rtl,
    )
    val title = stringResource(R.string.library_keys_title)
    val rates = selection.culling?.state?.available == true && !state.picking
    val group = remember(title, resources, rates) {
        val library = LibraryKey.MAP.group(title) { key -> key.label()?.let(resources::getString) }
        if (rates) library.copy(shortcuts = library.shortcuts + cullingShortcuts(resources).shortcuts) else library
    }
    KeyShortcuts(group, onZoom = navigator::step, onKey = commands::onKey)

    // Startup ends when the photos show (SPEC §13: cold start to the cached timeline, time to full display).
    ReportDrawn()
    val lazyTiles = LocalLazyGridTiles.current
    val marks = selection.culling?.state?.takeIf { it.available }?.marks.orEmpty()
    val describeTile = { photo: GridItem.Photo ->
        val text = describe(photo, resources, dates)
        marks[photo.entry.fileId]?.let { text + ", " + cullingDescription(resources, it) } ?: text
    }
    val grid = @Composable { zoom: GridZoom ->
        Box(Modifier.fillMaxSize()) {
            if (lazyTiles != null) {
                // Benchmark builds only: the Compose grid, for the comparison with the RecyclerView (SPEC §13).
                LazyTimelineGrid(
                    items = state.items,
                    columns = state.columns,
                    tiles = lazyTiles,
                    onColumnsChange = onColumns,
                    onPhotoClick = { onOpenPhoto(it.entry.fileId) },
                    describe = { photo -> describe(photo, resources, dates) },
                    modifier = Modifier.fillMaxSize(),
                    zoom = zoom,
                )
                return@Box
            }
            TimelineGrid(
                items = state.items,
                columns = state.columns,
                images = images,
                onColumnsChange = onColumns,
                onPhotoClick = { onOpenPhoto(it.entry.fileId) },
                describe = describeTile,
                modifier = Modifier.fillMaxSize(),
                selection = state.selection,
                onSelectionChange = selection.onChange,
                zoom = if (revealRequest != null &&
                    zoom.scrollTo == null
                ) {
                    zoom.copy(scrollTo = revealRequest)
                } else {
                    zoom
                },
                pointer = if (state.picking) {
                    // Picking for an album (AL-4): no context menu, nothing dragged out.
                    GridPointer(cursor = cursor, onCursorChange = { cursor = it })
                } else {
                    GridPointer(
                        cursor = cursor,
                        onCursorChange = { cursor = it },
                        onContextMenu = { photo, x, y -> menu = PhotoMenuRequest(photo, x, y) },
                        onDragOut = { photos ->
                            state.account?.takeIf { selection.onShare != null }
                                ?.let { dragClip(context, it.id, photos, dragLabel) }
                        },
                    )
                },
                alwaysSelecting = state.picking,
                marks = marks,
                tileActions = { photo -> tileActions(photo, state, resources, selection, requestDelete) },
            )
            menu?.let { request ->
                PhotoMenu(request, state, onOpenPhoto, selection, requestDelete, onDismiss = { menu = null })
            }
            selection.culling?.let { culling ->
                CullingFeedbackOverlay(culling.state.feedback, culling.onFeedbackDone, Modifier.fillMaxSize())
            }
        }
    }
    // The Library and the collections (Favourites, Photos, Videos) share one zoom level, as on iOS.
    LibraryZoomContent(
        state = state,
        images = images,
        labels = rememberHeaderLabels(),
        onColumns = onColumns,
        onZoom = onZoom,
        modifier = Modifier.fillMaxSize(),
        onOpenPhoto = onOpenPhoto,
        navigator = navigator,
        grid = grid,
    )
}

/** What the Library's keys do (SPEC §6.6); [onKey] returns whether a key was used. */
internal class LibraryCommands(
    private val state: LibraryUiState,
    private val navigator: ZoomNavigator,
    private val cursor: Long?,
    private val onCursor: (Long?) -> Unit,
    private val onOpenPhoto: (Long) -> Unit,
    private val selection: SelectionActions,
    private val requestDelete: () -> Unit,
    private val rtl: Boolean,
) {
    private val inGrid get() = state.zoom == LibraryZoomLevel.ALL

    fun onKey(press: KeyPress): Boolean {
        cullingCommand(press)?.let { return cull(it) }
        val key = LibraryKey.MAP.command(press) ?: return false
        val move = key.move(rtl)
        return if (move != null) moveCursor(move, extend = press.shift) else command(key)
    }

    /** The first arrow shows the cursor on the top photo; then it moves, with Shift selecting on the way. */
    private fun moveCursor(move: GridMove, extend: Boolean): Boolean {
        if (!inGrid) return false
        val first = navigator.controller.topPhotoId() ?: firstPhotoId() ?: return false
        val from = cursor
        val to = if (from == null) first else GridCursor.move(state.items, state.columns, from, move) ?: first
        if (extend && from != null) selection.onChange(state.selection + GridCursor.range(state.items, from, to))
        onCursor(to)
        return true
    }

    @Suppress("CyclomaticComplexMethod") // one branch per key
    private fun command(key: LibraryKey): Boolean = when (key) {
        LibraryKey.ZOOM_IN -> navigator.step(1)

        LibraryKey.ZOOM_OUT -> navigator.step(-1)

        LibraryKey.UNDO -> if (state.deleted != null) {
            done(selection.onUndoDelete)
        } else {
            selection.culling?.onUndo?.invoke() == true
        }

        LibraryKey.SELECT_ALL -> inGrid && done { selection.onChange(state.photoIds()) }

        LibraryKey.ESCAPE -> escape()

        LibraryKey.FAVORITE -> onTargets(selection.onFavorite)

        LibraryKey.COMPARE -> compare()

        LibraryKey.DELETE -> onTargets(requestDelete)

        LibraryKey.OPEN -> open()

        LibraryKey.PREVIEW -> visibleCursor()?.let { onOpenPhoto(it) } != null

        else -> false
    }

    /** A rating or flag key, where the grid rates (own server photos, not while picking for an album). */
    private fun cullingCommand(press: KeyPress): CullingCommand? {
        val culling = selection.culling?.takeIf { it.state.available && !state.picking && inGrid } ?: return null
        return CullingKeys.command(press).takeIf { culling.state.available }
    }

    /**
     * Rates or flags the selection, else the photo under the cursor (stacks with all their copies, as iOS); with
     * auto-advance the cursor, or a selection of one, moves on to the next photo.
     */
    private fun cull(command: CullingCommand): Boolean {
        val culling = selection.culling ?: return false
        val photos = state.items.filterIsInstance<GridItem.Photo>()
        val chosen = if (state.selection.isNotEmpty()) state.selection else setOfNotNull(visibleCursor())
        val targets = photos.filter { it.entry.fileId in chosen }
        if (!targets.rateable()) return false
        culling.onApply(command, targets.flatMap { it.entry.allFileIds })
        if (culling.state.autoAdvance) targets.singleOrNull()?.let { advance(it.entry.fileId) }
        return true
    }

    /** Auto-advance: the cursor, and a selection of one, move on to the photo after [from]. */
    private fun advance(from: Long) {
        val next = GridCursor.move(state.items, state.columns, from, GridMove.FORWARD)?.takeIf { it != from } ?: return
        if (state.selection.isNotEmpty()) selection.onChange(setOf(next))
        onCursor(next)
    }

    /** C: compares the 2–4 selected photos (SPEC §7.8). */
    private fun compare(): Boolean {
        val selected = state.items.filterIsInstance<GridItem.Photo>().filter { it.entry.fileId in state.selection }
        val (open, ids) = compareTargets(state, selection, selected) ?: return false
        open(ids)
        return true
    }

    private fun firstPhotoId() = state.items.firstNotNullOfOrNull { (it as? GridItem.Photo)?.entry?.fileId }

    /** The cursor, while the grid shows it and its photo is still there. */
    private fun visibleCursor(): Long? =
        cursor?.takeIf { id -> inGrid && state.items.any { it is GridItem.Photo && it.entry.fileId == id } }

    private fun escape(): Boolean = when {
        state.selection.isNotEmpty() -> done(selection.onClear)
        cursor != null -> done { onCursor(null) }
        else -> false
    }

    /** Enter: opens the photo under the cursor; while selecting, selects or deselects it like a tap. */
    private fun open(): Boolean {
        val id = visibleCursor() ?: return false
        when {
            state.selection.isEmpty() -> onOpenPhoto(id)
            id in state.selection -> selection.onChange(state.selection - id)
            else -> selection.onChange(state.selection + id)
        }
        return true
    }

    /** Runs [action] on the selection, or on the photo under the cursor when nothing is selected. */
    private fun onTargets(action: () -> Unit): Boolean {
        if (state.selection.isEmpty()) {
            val id = visibleCursor() ?: return false
            selection.onChange(setOf(id))
        }
        action()
        return true
    }

    private fun done(action: () -> Unit): Boolean {
        action()
        return true
    }
}

/**
 * TalkBack's actions on a tile (SPEC §6.5): select, and outside a selection favourite, share and delete on the photo
 * alone (as its context menu); device photos (SPEC §7.18.7) only select.
 */
internal fun tileActions(
    photo: GridItem.Photo,
    state: LibraryUiState,
    resources: android.content.res.Resources,
    selection: SelectionActions,
    requestDelete: () -> Unit,
): List<TileAction> {
    val id = photo.entry.fileId
    val selected = id in state.selection
    val select = TileAction(
        resources.getString(if (selected) R.string.library_menu_deselect else R.string.library_menu_select),
    ) { selection.onChange(if (selected) state.selection - id else state.selection + id) }
    if (state.selection.isNotEmpty() || state.picking || photo.entry.isOnDevice) return listOf(select)
    val alone = { action: () -> Unit ->
        selection.onChange(setOf(id))
        action()
    }
    return buildList {
        add(select)
        if (photo.entry.isInOwnFiles) {
            val favorite = if (photo.entry.favorite) R.string.library_unfavorite else R.string.library_favorite
            add(TileAction(resources.getString(favorite)) { alone(selection.onFavorite) })
        }
        selection.onShare?.let { share ->
            add(TileAction(resources.getString(R.string.library_share)) { alone(share) })
        }
        if (photo.entry.isInOwnFiles) {
            add(TileAction(resources.getString(R.string.library_delete)) { alone(requestDelete) })
        }
    }
}

internal fun LibraryUiState.photoIds(): Set<Long> =
    items.mapNotNullTo(LinkedHashSet()) { (it as? GridItem.Photo)?.entry?.fileId }

/**
 * The context menu of a photo (SPEC §6.6). Its actions apply to the selection when the photo is part of it, else to
 * the photo alone.
 */
@Suppress("CyclomaticComplexMethod") // each entry shows only where it applies, as in the selection bar
@Composable
private fun PhotoMenu(
    request: PhotoMenuRequest,
    state: LibraryUiState,
    onOpenPhoto: (Long) -> Unit,
    selection: SelectionActions,
    requestDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val id = request.photo.entry.fileId
    val selected = id in state.selection
    val targets = if (selected) {
        state.items.filterIsInstance<GridItem.Photo>().filter { it.entry.fileId in state.selection }
    } else {
        listOf(request.photo)
    }
    val allFavorite = targets.all { it.entry.favorite }
    val onTargets = { action: () -> Unit ->
        onDismiss()
        if (!selected) selection.onChange(setOf(id))
        action()
    }
    // Device photos (SPEC §7.18.7) can be opened and backed up; the server's actions are not theirs.
    val deviceOnly = targets.all { it.entry.isOnDevice }
    var submenu by remember { mutableStateOf<CullingSubmenu?>(null) }
    Box(Modifier.offset { IntOffset(request.x.roundToInt(), request.y.roundToInt()) }) {
        DropdownMenu(expanded = true, onDismissRequest = onDismiss) {
            // Flag and Rating (SPEC §7.8): their submenu in the menu's place.
            if (submenu != null) {
                CullingMenuSection(selection.culling, targets, submenu, { submenu = it }) { command ->
                    onDismiss()
                    selection.culling?.onApply?.invoke(command, targets.flatMap { it.entry.allFileIds })
                }
                return@DropdownMenu
            }
            DropdownMenuItem(text = { Text(stringResource(R.string.library_menu_open)) }, onClick = {
                onDismiss()
                onOpenPhoto(id)
            })
            DropdownMenuItem(
                text = {
                    Text(stringResource(if (selected) R.string.library_menu_deselect else R.string.library_menu_select))
                },
                onClick = {
                    onDismiss()
                    selection.onChange(if (selected) state.selection - id else state.selection + id)
                },
            )
            BackUpItem(selection.onBackUp?.takeIf { targets.any { it.entry.isOnDevice } }, onTargets)
            if (deviceOnly) return@DropdownMenu
            DropdownMenuItem(
                text = {
                    Text(stringResource(if (allFavorite) R.string.library_unfavorite else R.string.library_favorite))
                },
                onClick = { onTargets(selection.onFavorite) },
            )
            // Share and "Open with" hand files to other apps (SPEC §7.24); not when the organization turned that off.
            selection.onShare?.let { share ->
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.library_share)) },
                    onClick = { onTargets(share) },
                )
            }
            selection.onShareViaNextcloud?.takeIf { targets.size == 1 }?.let { share ->
                DropdownMenuItem(text = { Text(stringResource(R.string.library_share_via_nextcloud)) }, onClick = {
                    onDismiss()
                    share(id)
                })
            }
            if (targets.size == 1 && selection.onShare != null) {
                DropdownMenuItem(text = { Text(stringResource(R.string.library_open_with)) }, onClick = {
                    onDismiss()
                    selection.onOpenWith(id)
                })
            }
            ShareLinkItem(selection.onShareLink?.takeIf { targets.any { it.entry.canBeInAlbumLink } }, onTargets)
            DropdownMenuItem(
                text = { Text(stringResource(R.string.library_save)) },
                onClick = { onTargets(selection.onSave) },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.library_export)) },
                onClick = { onTargets(selection.onExport) },
            )
            selection.onAddToAlbum?.let { add ->
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.library_add_to_album)) },
                    onClick = { onTargets(add) },
                )
            }
            selection.onRemoveFromAlbum?.let { remove ->
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.library_remove_from_album)) },
                    onClick = { onTargets(remove) },
                )
            }
            // In an album, one photo can become its cover (AL-7).
            selection.onUseAsCover?.takeIf { targets.size == 1 }?.let { useAsCover ->
                DropdownMenuItem(text = { Text(stringResource(R.string.library_use_as_cover)) }, onClick = {
                    onDismiss()
                    useAsCover(id)
                })
            }
            compareTargets(state, selection, targets)?.let { (compare, ids) ->
                DropdownMenuItem(text = { Text(stringResource(R.string.library_compare)) }, onClick = {
                    onDismiss()
                    compare(ids)
                })
            }
            CullingMenuSection(selection.culling, targets, null, { submenu = it }) {}
            DropdownMenuItem(
                text = { Text(stringResource(R.string.library_delete)) },
                onClick = { onTargets(requestDelete) },
            )
        }
    }
}

/** "Share as link" (SH-4); nothing when [shareLink] is null. */
@Composable
private fun ShareLinkItem(shareLink: (() -> Unit)?, onTargets: (() -> Unit) -> Unit) {
    if (shareLink == null) return
    DropdownMenuItem(text = { Text(stringResource(R.string.library_share_link)) }, onClick = { onTargets(shareLink) })
}

/** "Back up now" for device photos (SPEC §7.18.7); nothing when [backUp] is null. */
@Composable
private fun BackUpItem(backUp: (() -> Unit)?, onTargets: (() -> Unit) -> Unit) {
    if (backUp == null) return
    DropdownMenuItem(text = { Text(stringResource(R.string.library_back_up_now)) }, onClick = { onTargets(backUp) })
}

/**
 * The photos of a drag to other apps (SPEC §6.6): content URIs of their originals, which are downloaded when the
 * receiving app opens them. A stack gives the copy its tile shows.
 */
internal fun dragClip(context: Context, account: AccountId, photos: List<GridItem.Photo>, label: String): ClipData? {
    // Device photos (SPEC §7.18.7) have no server original to hand over.
    val files = photos.filterNot { it.entry.isOnDevice }
    if (files.isEmpty()) return null
    val uris = files.map { OriginalUris.of(context, account, it.entry.fileId) }
    val mimeTypes = files.map { it.entry.mimeType }.distinct().toTypedArray()
    val description = ClipDescription(label, mimeTypes).apply {
        extras = PersistableBundle().apply { putString(OriginalUris.EXTRA_ACCOUNT, account.value) }
    }
    return ClipData(description, ClipData.Item(uris.first())).apply {
        uris.drop(1).forEach { addItem(ClipData.Item(it)) }
    }
}

/** A server photo in the user's own files: it can go into a quick share album (SH-4). */
internal val TimelineEntry.canBeInAlbumLink: Boolean get() = isInOwnFiles && !isOnDevice
