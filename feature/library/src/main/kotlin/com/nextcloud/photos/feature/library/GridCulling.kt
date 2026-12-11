/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import androidx.compose.runtime.Composable
import com.nextcloud.photos.core.domain.timeline.GridItem
import com.nextcloud.photos.core.model.CullingCommand
import com.nextcloud.photos.core.model.CullingMark
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.ui.CollageLauncher
import com.nextcloud.photos.core.ui.CompareLauncher
import com.nextcloud.photos.core.ui.CullingMenuEntries
import com.nextcloud.photos.core.ui.CullingSubmenu
import com.nextcloud.photos.core.ui.CullingSubmenuItems
import com.nextcloud.photos.core.ui.CullingUiState

/**
 * Ratings and flags in a grid (SPEC §7.8, as iOS §15.2): the tiles' marks, and giving them from the selection bar, the
 * context menu and the keys (P, X, U, 0–5).
 *
 * @param onApply the command on these files (stacks with all their copies)
 * @param onUndo Ctrl+Z: gives back the marks before the last command; false when there is none
 */
class GridCulling(
    val state: CullingUiState,
    val onApply: (CullingCommand, fileIds: List<Long>) -> Unit,
    val onUndo: () -> Boolean = { false },
    val onFeedbackDone: (Long) -> Unit = {},
    val onDismissProblem: () -> Unit = {},
    val onAutoAdvance: (Boolean) -> Unit = {},
) {
    /** The mark of one photo, for the menus' checks; null for several photos with different marks. */
    fun commonMark(photos: List<GridItem.Photo>): CullingMark? =
        photos.map { state.mark(it.entry.fileId) }.distinct().singleOrNull()
}

/**
 * "Compare" (SPEC §7.8): 2–4 server photos, by their tiles' file ids (a stack by the copy its tile shows); null when
 * the selection is not that.
 */
internal fun compareTargets(
    state: LibraryUiState,
    actions: SelectionActions,
    photos: List<GridItem.Photo>,
): Pair<(List<Long>) -> Unit, List<Long>>? {
    val compare = actions.onCompare ?: return null
    if (state.picking || photos.size !in CompareLauncher.COUNT || photos.any { it.entry.isOnDevice }) return null
    return compare to photos.map { it.entry.fileId }
}

/**
 * "Create collage" (SPEC §8, as iOS): 1–12 server photos in the order of the grid, videos left out; null when the
 * selection has none.
 */
internal fun collageTargets(
    state: LibraryUiState,
    actions: SelectionActions,
    photos: List<GridItem.Photo>,
): Pair<(List<Long>) -> Unit, List<Long>>? {
    val collage = actions.onCollage ?: return null
    val images = photos.filter { it.entry.kind == MediaKind.IMAGE && !it.entry.isOnDevice }
    if (state.picking || images.size !in CollageLauncher.COUNT) return null
    return collage to images.map { it.entry.fileId }
}

/** Photos that can be rated here: server photos of the user's own files (others' shares are read-only, SH-3). */
internal fun List<GridItem.Photo>.rateable(): Boolean =
    isNotEmpty() && all { it.entry.isInOwnFiles && !it.entry.isOnDevice }

/**
 * A menu's items with the Flag and Rating entries, which open their submenu in the menu's place: [submenu] is the
 * open one, [onSubmenu] opens or closes it. While one is open only its items show.
 */
@Composable
internal fun CullingMenuSection(
    culling: GridCulling?,
    photos: List<GridItem.Photo>,
    submenu: CullingSubmenu?,
    onSubmenu: (CullingSubmenu?) -> Unit,
    onCommand: (CullingCommand) -> Unit,
) {
    if (culling == null || !culling.state.available || !photos.rateable()) return
    if (submenu == null) {
        CullingMenuEntries(onOpen = onSubmenu)
    } else {
        CullingSubmenuItems(
            submenu = submenu,
            mark = culling.commonMark(photos),
            onBack = { onSubmenu(null) },
            onCommand = onCommand,
            autoAdvance = culling.state.autoAdvance,
            onAutoAdvance = culling.onAutoAdvance,
        )
    }
}
