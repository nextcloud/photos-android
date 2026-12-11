/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.search

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditCalendar
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.LibraryAdd
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.ViewColumn
import androidx.compose.ui.graphics.vector.ImageVector
import com.nextcloud.photos.core.domain.search.CommandPalette
import com.nextcloud.photos.core.domain.search.CommandPalette.SelectionCommand
import com.nextcloud.photos.core.model.CullingFlag
import com.nextcloud.photos.core.ui.cullingFlagIcon
import com.nextcloud.photos.feature.library.R
import com.nextcloud.photos.core.ui.R as CoreUiR

/**
 * How the palette shows the commands on the selection (SPEC §7.7, as iOS `PaletteCommands`): the wording of the
 * selection bar and the viewer's menu, a symbol, and other words people type for them (English, as typed).
 */
internal object PaletteSelectionCommands {
    fun id(command: SelectionCommand): String = "selection:" + command.name.lowercase()

    @Suppress("CyclomaticComplexMethod") // one per command
    fun title(command: SelectionCommand): Int = when (command) {
        SelectionCommand.FAVORITE -> R.string.library_favorite
        SelectionCommand.UNFAVORITE -> R.string.library_unfavorite
        SelectionCommand.ADD_TO_ALBUM -> R.string.palette_add_to_album
        SelectionCommand.OPEN -> R.string.palette_open_photo
        SelectionCommand.INFO -> R.string.palette_info
        SelectionCommand.EDIT -> R.string.palette_edit
        SelectionCommand.ADJUST_DATE -> R.string.library_adjust_date
        SelectionCommand.SET_LOCATION -> R.string.library_set_location
        SelectionCommand.TAGS -> R.string.library_tags
        SelectionCommand.PICK -> CoreUiR.string.culling_pick
        SelectionCommand.REJECT -> CoreUiR.string.culling_reject
        SelectionCommand.UNFLAG -> CoreUiR.string.culling_unflag
        SelectionCommand.COMPARE -> R.string.library_compare
        SelectionCommand.SHARE -> R.string.palette_share
        SelectionCommand.SAVE -> R.string.library_save
        SelectionCommand.EXPORT -> R.string.library_export
        SelectionCommand.ARCHIVE -> R.string.library_archive
        SelectionCommand.UNARCHIVE -> R.string.library_unarchive
        SelectionCommand.DELETE -> R.string.library_delete
    }

    @Suppress("CyclomaticComplexMethod") // one per command
    fun keywords(command: SelectionCommand): List<String> = when (command) {
        SelectionCommand.FAVORITE, SelectionCommand.UNFAVORITE -> listOf("favorite", "love", "like", "heart")
        SelectionCommand.ADD_TO_ALBUM -> listOf("collection")
        SelectionCommand.OPEN -> listOf("view", "show")
        SelectionCommand.INFO -> listOf("details", "exif", "metadata")
        SelectionCommand.EDIT -> listOf("adjust", "crop", "filter")
        SelectionCommand.ADJUST_DATE -> listOf("time", "edit date")
        SelectionCommand.SET_LOCATION -> listOf("place", "geotag", "edit location")
        SelectionCommand.TAGS -> listOf("labels", "keywords")
        SelectionCommand.PICK -> listOf("pick", "flag")
        SelectionCommand.REJECT -> listOf("reject")
        SelectionCommand.UNFLAG -> listOf("unflag")
        SelectionCommand.COMPARE -> listOf("side by side", "best shot", "choose")
        SelectionCommand.SHARE -> listOf("send")
        SelectionCommand.SAVE -> listOf("download")
        SelectionCommand.EXPORT -> listOf("save", "download", "copy")
        SelectionCommand.ARCHIVE -> listOf("hide")
        SelectionCommand.UNARCHIVE -> listOf("unhide", "show")
        SelectionCommand.DELETE -> listOf("remove", "trash")
    }

    @Suppress("CyclomaticComplexMethod") // one per command
    fun icon(command: SelectionCommand): ImageVector = when (command) {
        SelectionCommand.FAVORITE -> Icons.Outlined.FavoriteBorder
        SelectionCommand.UNFAVORITE -> Icons.Outlined.Favorite
        SelectionCommand.ADD_TO_ALBUM -> Icons.Outlined.LibraryAdd
        SelectionCommand.OPEN -> Icons.Outlined.OpenInFull
        SelectionCommand.INFO -> Icons.Outlined.Info
        SelectionCommand.EDIT -> Icons.Outlined.Edit
        SelectionCommand.ADJUST_DATE -> Icons.Outlined.EditCalendar
        SelectionCommand.SET_LOCATION -> Icons.Outlined.Place
        SelectionCommand.TAGS -> Icons.AutoMirrored.Outlined.Label
        SelectionCommand.PICK -> cullingFlagIcon(CullingFlag.PICK)
        SelectionCommand.REJECT -> cullingFlagIcon(CullingFlag.REJECT)
        SelectionCommand.UNFLAG -> cullingFlagIcon(CullingFlag.NONE)
        SelectionCommand.COMPARE -> Icons.Outlined.ViewColumn
        SelectionCommand.SHARE -> Icons.Outlined.Share
        SelectionCommand.SAVE -> Icons.Outlined.Download
        SelectionCommand.EXPORT -> Icons.Outlined.DriveFileMove
        SelectionCommand.ARCHIVE -> Icons.Outlined.Inventory2
        SelectionCommand.UNARCHIVE -> Icons.Outlined.Unarchive
        SelectionCommand.DELETE -> Icons.Outlined.Delete
    }

    /** The symbol of an entry on the selection; null for others. */
    fun icon(item: CommandPalette.Item): ImageVector? = when (val action = item.action) {
        is CommandPalette.Action.OnSelection -> icon(action.command)
        is CommandPalette.Action.AddToAlbum -> Icons.Outlined.LibraryAdd
        is CommandPalette.Action.Rate -> Icons.Outlined.StarOutline
        else -> null
    }
}
