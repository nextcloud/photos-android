/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.search

import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.search.CommandPalette
import com.nextcloud.photos.core.domain.search.SearchDates
import com.nextcloud.photos.core.model.SearchFilter
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The command palette on a phone and on a wide window, light and dark (SPEC §7.7). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class CommandPaletteScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val chips = listOf(SearchFilter.Place("Lisbon"), SearchDates.year(2019))
    private val state = CommandPaletteUiState(
        query = "lisbon 2019",
        items = listOf(
            CommandPalette.searchItem(chips, "Lisbon · 2019"),
            CommandPalette.Item(
                "place:Lisbon",
                "Lisbon",
                CommandPalette.Kind.PLACE,
                CommandPalette.Action.OpenPlace("Lisbon"),
            ),
            CommandPalette.Item(
                "album:1",
                "Lisbon 2025",
                CommandPalette.Kind.ALBUM,
                CommandPalette.Action.OpenAlbum(1),
            ),
            CommandPalette.Item(
                "year:2019",
                "2019",
                CommandPalette.Kind.YEAR,
                CommandPalette.Action.Search(listOf(SearchDates.year(2019))),
                subtitle = "1,204 photos",
            ),
            CommandPalette.Item(
                "words:lisbon 2019",
                "Search for “lisbon 2019”",
                CommandPalette.Kind.SEARCH,
                CommandPalette.Action.Search(listOf(SearchFilter.Text("lisbon 2019"))),
            ),
        ),
    )

    private fun capture(state: CommandPaletteUiState, darkTheme: Boolean = false) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                Surface { CommandPaletteContent(state, onQuery = {}, onChoose = {}, onDismiss = {}, focus = false) }
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun typedWords() = capture(state)

    @Test
    @Config(qualifiers = "+night")
    fun typedWordsDark() = capture(state, darkTheme = true)

    @Test
    @Config(qualifiers = "w1280dp-h800dp-mdpi")
    fun wideWindow() = capture(state)

    private fun onSelection(command: CommandPalette.SelectionCommand, title: String) = CommandPalette.Item(
        "selection:${command.name.lowercase()}",
        title,
        CommandPalette.Kind.COMMAND,
        CommandPalette.Action.OnSelection(command),
        subtitle = "3 selected",
    )

    /** Nothing typed while 3 photos are selected: the commands on them, then the places of the app. */
    private val selection = CommandPaletteUiState(
        selected = 3,
        items = listOf(
            onSelection(CommandPalette.SelectionCommand.FAVORITE, "Add to favourites"),
            onSelection(CommandPalette.SelectionCommand.ADD_TO_ALBUM, "Add to album…"),
            onSelection(CommandPalette.SelectionCommand.ADJUST_DATE, "Adjust date and time…"),
            onSelection(CommandPalette.SelectionCommand.SHARE, "Share…"),
            onSelection(CommandPalette.SelectionCommand.ARCHIVE, "Archive"),
            onSelection(CommandPalette.SelectionCommand.DELETE, "Delete"),
            CommandPalette.Item(
                "go:library",
                "Library",
                CommandPalette.Kind.DESTINATION,
                CommandPalette.Action.Go("LIBRARY"),
            ),
        ),
    )

    /** "add to sum": the matching album as an entry for the selection. */
    private val addTo = CommandPaletteUiState(
        query = "add to sum",
        selected = 3,
        items = listOf(
            CommandPalette.Item(
                "addto:7",
                "Add to “Summer”",
                CommandPalette.Kind.COMMAND,
                CommandPalette.Action.AddToAlbum(7, "Summer"),
                subtitle = "3 selected",
            ),
            onSelection(CommandPalette.SelectionCommand.ADD_TO_ALBUM, "Add to album…"),
        ),
    )

    @Test
    fun withSelection() = capture(selection)

    @Test
    @Config(qualifiers = "+night")
    fun withSelectionDark() = capture(selection, darkTheme = true)

    @Test
    fun addToAlbumByName() = capture(addTo)
}
