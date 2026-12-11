/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import com.nextcloud.photos.core.domain.search.CommandPalette.SelectionCommand
import com.nextcloud.photos.core.domain.timeline.GridItem
import com.nextcloud.photos.core.model.MetadataEditMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What the command palette can do with the grid's selection (SPEC §7.7): the selection bar's commands. */
class SelectionPaletteTest {
    private val calls = mutableListOf<String>()
    private val actions = SelectionActions(
        onFavorite = { calls += "favorite" },
        onAddToAlbum = { calls += "album" },
        onEditMetadata = { calls += "metadata:$it" },
        onArchive = { calls += "archive" },
        onClear = { calls += "clear" },
        fileIds = { listOf(1L, 2L) },
    )

    private fun state(selection: Set<Long>, items: List<GridItem> = KeyboardTestData.items, archive: Boolean = false) =
        LibraryUiState(items = items, selection = selection, archive = archive)

    private fun selection(state: LibraryUiState) = paletteSelection(
        state,
        actions,
        requestDelete = { calls += "delete" },
        onOpenPhoto = { calls += "open:$it" },
    )

    @Test
    fun nothingSelectedIsNoSelection() = assertNull(selection(state(emptySet())))

    @Test
    fun ownPhotosGetTheSelectionBarsCommands() {
        val two = selection(state(setOf(1L, 3L)))!!
        assertEquals(2, two.count)
        assertEquals(
            listOf(
                SelectionCommand.FAVORITE,
                SelectionCommand.ADD_TO_ALBUM,
                SelectionCommand.ADJUST_DATE,
                SelectionCommand.SET_LOCATION,
                SelectionCommand.SHARE,
                SelectionCommand.SAVE,
                SelectionCommand.EXPORT,
                SelectionCommand.ARCHIVE,
                SelectionCommand.DELETE,
            ),
            two.commands.keys.sortedBy { it.ordinal },
        )
        two.commands.getValue(SelectionCommand.SET_LOCATION)()
        two.commands.getValue(SelectionCommand.DELETE)()
        two.onDone()
        assertEquals(listOf("metadata:${MetadataEditMode.PLACE}", "delete", "clear"), calls)
        assertEquals(listOf(1L, 2L), two.fileIds())
    }

    /** Compare (SPEC §7.8) for 2–4 server photos, by their file ids, where the grid offers it. */
    @Test
    fun twoToFourPhotosCanBeCompared() {
        val compared = mutableListOf<List<Long>>()
        val withCompare = actions.copy(onCompare = { compared += it })
        val two = paletteSelection(state(setOf(1L, 3L)), withCompare, {}, {})!!
        two.commands.getValue(SelectionCommand.COMPARE)()
        assertEquals(listOf(listOf(1L, 3L)), compared)
        assertEquals(
            false,
            SelectionCommand.COMPARE in paletteSelection(state(setOf(2L)), withCompare, {}, {})!!.commands,
        )
        assertEquals(false, SelectionCommand.COMPARE in selection(state(setOf(1L, 3L)))!!.commands)
    }

    @Test
    fun onePhotoOpensAndFavouritesShowAsRemove() {
        // Photo 2 is a favourite.
        val one = selection(state(setOf(2L), archive = true))!!
        assertEquals(true, SelectionCommand.UNFAVORITE in one.commands)
        assertEquals(true, SelectionCommand.UNARCHIVE in one.commands)
        one.commands.getValue(SelectionCommand.OPEN)()
        assertEquals(listOf("open:2"), calls)
    }

    @Test
    fun othersPhotosCanOnlyBeSharedSavedAndAddedTo() {
        val shared = KeyboardTestData.items.map { item ->
            if (item is GridItem.Photo) {
                GridItem.Photo(
                    item.entry.copy(path = "dav:/photos/bob/albums/x/a.jpg"),
                    item.section,
                )
            } else {
                item
            }
        }
        val commands = selection(state(setOf(4L, 5L), shared))!!.commands.keys
        assertEquals(
            setOf(
                SelectionCommand.ADD_TO_ALBUM,
                SelectionCommand.SHARE,
                SelectionCommand.SAVE,
                SelectionCommand.EXPORT,
            ),
            commands,
        )
    }
}
