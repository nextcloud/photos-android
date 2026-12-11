/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import com.nextcloud.photos.core.domain.search.CommandPalette.SelectionCommand
import com.nextcloud.photos.core.model.ArchivePaths
import com.nextcloud.photos.core.model.CullingCommand
import com.nextcloud.photos.core.model.CullingFlag
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.MetadataEditMode
import com.nextcloud.photos.core.ui.CompareLauncher
import com.nextcloud.photos.core.ui.MetadataEditLauncher
import com.nextcloud.photos.core.ui.PaletteSelection

/**
 * The photo shown, as the command palette's selection (SPEC §7.7, as iOS `MediaViewer.viewerActions`): the commands
 * of the viewer's bar and menu, under the same conditions. [leaderId] is the page's photo; a stack's commands act on
 * all its copies, as the bar's do (TL-6).
 */
@Suppress("LongParameterList", "CyclomaticComplexMethod") // the viewer's actions come from the app; one per command
internal fun viewerPaletteSelection(
    item: MediaItem,
    leaderId: Long,
    viewModel: ViewerViewModel,
    files: ViewerFileActions,
    onAddToAlbum: ((List<Long>) -> Unit)?,
    metadata: MetadataEditLauncher?,
): PaletteSelection {
    // Others' photos in a shared album can only be looked at, shared and saved (SH-3).
    val own = item.isInOwnFiles
    val ownFile = own && item.mountType.isNullOrEmpty()
    val commands = buildMap {
        if (own) {
            put(if (item.favorite) SelectionCommand.UNFAVORITE else SelectionCommand.FAVORITE) {
                viewModel.toggleFavorite(item, leaderId)
            }
        }
        if (onAddToAlbum != null && ownFile) put(SelectionCommand.ADD_TO_ALBUM) { onAddToAlbum(listOf(item.fileId)) }
        put(SelectionCommand.INFO) { viewModel.showInfo(true) }
        files.onEdit?.takeIf { own && item.kind == MediaKind.IMAGE }?.let { put(SelectionCommand.EDIT) { it(item) } }
        if (ownFile && metadata != null) {
            put(SelectionCommand.ADJUST_DATE) { metadata.open(viewModel.filesOf(leaderId), MetadataEditMode.DATE) }
            put(SelectionCommand.SET_LOCATION) { metadata.open(viewModel.filesOf(leaderId), MetadataEditMode.PLACE) }
        }
        files.onEditTags?.takeIf { own }?.let { put(SelectionCommand.TAGS) { it(item) } }
        files.culling?.takeIf { it.rates(item) }?.let { culling ->
            put(SelectionCommand.PICK) { culling.onCommand(item, CullingCommand.Flag(CullingFlag.PICK)) }
            put(SelectionCommand.REJECT) { culling.onCommand(item, CullingCommand.Flag(CullingFlag.REJECT)) }
            put(SelectionCommand.UNFLAG) { culling.onCommand(item, CullingCommand.Flag(CullingFlag.NONE)) }
        }
        files.onCompare?.let { compare ->
            viewModel.filesOf(leaderId).takeIf { it.size in CompareLauncher.COUNT }?.let { ids ->
                put(SelectionCommand.COMPARE) { compare(ids) }
            }
        }
        files.onShare?.let { put(SelectionCommand.SHARE) { it(item) } }
        put(SelectionCommand.SAVE) { files.onSave(item) }
        put(SelectionCommand.EXPORT) { files.onExport(item) }
        if (ownFile) {
            val archived = ArchivePaths.isArchived(item.path)
            put(if (archived) SelectionCommand.UNARCHIVE else SelectionCommand.ARCHIVE) {
                viewModel.archive(item, leaderId)
            }
        }
        if (own) put(SelectionCommand.DELETE) { viewModel.delete(leaderId) }
    }
    return PaletteSelection(
        count = 1,
        commands = commands,
        fileIds = { if (onAddToAlbum != null && ownFile) listOf(item.fileId) else emptyList() },
        rate = files.culling?.takeIf { it.rates(item) }?.let { culling ->
            { stars -> culling.onCommand(item, CullingCommand.Rate(stars)) }
        },
    )
}
