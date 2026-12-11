/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import com.nextcloud.photos.core.domain.search.CommandPalette.SelectionCommand
import com.nextcloud.photos.core.domain.timeline.GridItem
import com.nextcloud.photos.core.model.CullingCommand
import com.nextcloud.photos.core.model.CullingFlag
import com.nextcloud.photos.core.model.MetadataEditMode
import com.nextcloud.photos.core.ui.PaletteSelection

/**
 * The grid's selection for the command palette (SPEC §7.7, as iOS `MediaGridScreen.gridActions`): the commands of the
 * selection bar and its overflow, under the same conditions. Device photos (SPEC §7.18.7) are left out, as the bar's
 * server actions leave them out; without a selection there is none.
 */
@Suppress("CyclomaticComplexMethod") // each command shows only where the selection bar offers it
internal fun paletteSelection(
    state: LibraryUiState,
    actions: SelectionActions,
    requestDelete: () -> Unit,
    onOpenPhoto: (Long) -> Unit,
): PaletteSelection? {
    if (state.selection.isEmpty()) return null
    val selected = state.items.filterIsInstance<GridItem.Photo>()
        .filter { it.entry.fileId in state.selection && !it.entry.isOnDevice }
    if (selected.isEmpty()) return null
    val allOwn = selected.all { it.entry.isInOwnFiles }
    val anyOwn = selected.any { it.entry.isInOwnFiles }
    val allFavorite = selected.all { it.entry.favorite }
    val commands = buildMap {
        // Others' photos in a shared album can only be looked at, shared and saved (SH-3).
        if (allOwn) put(if (allFavorite) SelectionCommand.UNFAVORITE else SelectionCommand.FAVORITE, actions.onFavorite)
        actions.onAddToAlbum?.let { put(SelectionCommand.ADD_TO_ALBUM, it) }
        selected.singleOrNull()?.let { photo -> put(SelectionCommand.OPEN) { onOpenPhoto(photo.entry.fileId) } }
        actions.onEditMetadata?.takeIf { anyOwn }?.let { edit ->
            put(SelectionCommand.ADJUST_DATE) { edit(MetadataEditMode.DATE) }
            put(SelectionCommand.SET_LOCATION) { edit(MetadataEditMode.PLACE) }
        }
        actions.onEditTags?.takeIf { anyOwn }?.let { put(SelectionCommand.TAGS, it) }
        rate(actions, selected)?.let { putAll(flagCommands(it)) }
        compareTargets(state, actions, selected)?.let { (compare, ids) ->
            put(SelectionCommand.COMPARE) { compare(ids) }
        }
        actions.onShare?.let { put(SelectionCommand.SHARE, it) }
        put(SelectionCommand.SAVE, actions.onSave)
        put(SelectionCommand.EXPORT, actions.onExport)
        // Only own files can be archived (SPEC §7.13, as the web app).
        actions.onArchive?.takeIf { allOwn }?.let {
            put(if (state.archive) SelectionCommand.UNARCHIVE else SelectionCommand.ARCHIVE, it)
        }
        if (allOwn) put(SelectionCommand.DELETE, requestDelete)
    }
    return PaletteSelection(
        count = selected.size,
        commands = commands,
        fileIds = actions.fileIds,
        onDone = actions.onClear,
        rate = rate(actions, selected)?.let { apply -> { stars -> apply(CullingCommand.Rate(stars)) } },
    )
}

/** Pick, Reject and Unflag (SPEC §7.8) through [apply]. */
internal fun flagCommands(apply: (CullingCommand) -> Unit): Map<SelectionCommand, () -> Unit> = mapOf(
    SelectionCommand.PICK to { apply(CullingCommand.Flag(CullingFlag.PICK)) },
    SelectionCommand.REJECT to { apply(CullingCommand.Flag(CullingFlag.REJECT)) },
    SelectionCommand.UNFLAG to { apply(CullingCommand.Flag(CullingFlag.NONE)) },
)

/** Rating and flagging the selection (SPEC §7.8), where the grid offers it for these photos. */
private fun rate(actions: SelectionActions, selected: List<GridItem.Photo>): ((CullingCommand) -> Unit)? {
    val culling = actions.culling?.takeIf { it.state.available && selected.rateable() } ?: return null
    return { command -> culling.onApply(command, actions.fileIds()) }
}
