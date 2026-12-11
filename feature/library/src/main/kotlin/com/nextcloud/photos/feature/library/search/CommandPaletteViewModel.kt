/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.search

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.library.LibrarySync
import com.nextcloud.photos.core.data.library.SyncReason
import com.nextcloud.photos.core.data.search.PaletteRecentStore
import com.nextcloud.photos.core.data.search.SearchRequests
import com.nextcloud.photos.core.data.search.SmartAlbumStore
import com.nextcloud.photos.core.domain.search.CommandPalette
import com.nextcloud.photos.core.domain.search.DatePhrases
import com.nextcloud.photos.core.domain.search.NaturalSearch
import com.nextcloud.photos.core.domain.search.SearchDates
import com.nextcloud.photos.core.domain.search.SearchVocabulary
import com.nextcloud.photos.core.model.SearchFilter
import com.nextcloud.photos.core.ui.cullingRatingTitle
import com.nextcloud.photos.core.ui.ratingChipLabel
import com.nextcloud.photos.feature.library.R
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale
import javax.inject.Inject

data class CommandPaletteUiState(
    val query: String = "",
    /** Best first; the first one runs on Return. */
    val items: List<CommandPalette.Item> = emptyList(),
    /** How many photos the commands on the selection act on ("3 selected" beside the field); 0 without. */
    val selected: Int = 0,
)

/**
 * The selection of the grid or viewer on top when the palette opened (SPEC §7.7): how many photos, the commands that
 * grid or viewer offers for it, and the own albums a typed "add to Summer" can add it to (empty: it can't).
 */
data class PaletteSelectionState(
    val count: Int = 0,
    val commands: Set<CommandPalette.SelectionCommand> = emptySet(),
    val albums: List<Pair<Long, String>> = emptyList(),
    /** The selection can be rated (SPEC §7.8): a typed "rate 4" or "★★★" offers the rating. */
    val canRate: Boolean = false,
)

/**
 * The command palette (Ctrl+K, SPEC §7.7, as iOS `CommandPaletteView`): the app's places and commands (given by the
 * app, [setFixed]), and from the index on the device the albums, smart albums, people, places, tags and years; the
 * typed words are also read as a search ([NaturalSearch]) and the last entry searches for them. Recently chosen
 * entries come first and rank higher.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CommandPaletteViewModel @Inject constructor(
    accounts: AccountRepository,
    library: LibraryRepository,
    smartAlbums: SmartAlbumStore,
    private val recentStore: PaletteRecentStore,
    private val requests: SearchRequests,
    private val sync: LibrarySync,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    private val account = accounts.currentAccount
    private val query = MutableStateFlow("")
    private val fixed = MutableStateFlow<List<CommandPalette.Item>>(emptyList())
    private val selection = MutableStateFlow(PaletteSelectionState())
    private val locale: Locale = context.resources.configuration.locales[0] ?: Locale.getDefault()
    private val keywords = SearchKeywords.of(context)

    private val vocabulary: Flow<SearchVocabulary> = account.flatMapLatest { account ->
        if (account == null) flowOf(SearchVocabulary()) else library.searchVocabulary(account.id)
    }

    private val catalog: Flow<List<CommandPalette.Item>> = account.flatMapLatest { account ->
        if (account == null) {
            flowOf(emptyList())
        } else {
            combine(vocabulary, library.years(account.id), smartAlbums.albums(account.id)) { vocabulary, years, smart ->
                catalogItems(vocabulary, years, smart.map { it.id to it.name })
            }
        }
    }

    private val recents: Flow<List<String>> = account.flatMapLatest { account ->
        if (account == null) flowOf(emptyList()) else recentStore.recents(account.id)
    }

    private val given: Flow<Pair<List<CommandPalette.Item>, PaletteSelectionState>> =
        combine(fixed, selection) { fixed, selection -> fixed + selectionItems(selection) to selection }

    val state: StateFlow<CommandPaletteUiState> =
        combine(query, given, catalog, recents, vocabulary) { text, (fixed, selection), catalog, recents, vocabulary ->
            CommandPaletteUiState(
                text,
                items(text, fixed + catalog, recents, vocabulary, selection),
                selected = selection.count,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), CommandPaletteUiState())

    fun setQuery(value: String) {
        query.value = value
    }

    /** The app's places and commands, in the user's language (they depend on what the server offers). */
    fun setFixed(items: List<CommandPalette.Item>) {
        fixed.value = items
    }

    /** The selection the commands act on; a count of 0 leaves them out. */
    fun setSelection(value: PaletteSelectionState) {
        selection.value = value
    }

    /**
     * Runs what the entry does that needs no screen (a search goes to the Search tab's queue; Sync now syncs) and
     * remembers it; the caller then goes where it leads.
     */
    fun choose(item: CommandPalette.Item) {
        val action = item.action
        if (action is CommandPalette.Action.Search) requests.request(action.filters)
        viewModelScope.launch {
            val current = account.first() ?: return@launch
            // The words typed are not an entry that can come back.
            if (!item.id.startsWith(WORDS_ID)) recentStore.remember(current.id, item.id)
            if (action == CommandPalette.Action.Command(SYNC_NOW)) sync.sync(current, SyncReason.SYNC_NOW)
        }
        query.value = ""
    }

    private fun items(
        text: String,
        items: List<CommandPalette.Item>,
        recents: List<String>,
        vocabulary: SearchVocabulary,
        selection: PaletteSelectionState,
    ): List<CommandPalette.Item> {
        val understood = if (text.isBlank()) {
            emptyList()
        } else {
            NaturalSearch.interpret(text, vocabulary.copy(keywords = keywords), DatePhrases.Context(today(), locale))
        }
        val extra = intentItems(text, selection)
        val ranked = CommandPalette.rank(
            text,
            items,
            recents,
            understood,
            hasSelection = selection.count > 0,
            extra = extra,
        ) { chips ->
            CommandPalette.searchItem(chips, chips.joinToString(" · ") { label(it) })
        }
        if (text.isBlank()) return ranked
        // The last entry always searches for the words.
        val words = CommandPalette.Item(
            id = WORDS_ID + text.trim(),
            title = context.getString(R.string.search_text_suggestion, text.trim()),
            kind = CommandPalette.Kind.SEARCH,
            action = CommandPalette.Action.Search(listOf(SearchFilter.Text(text.trim()))),
        )
        return ranked.take(CommandPalette.LIMIT - 1) + words
    }

    /** The commands the grid or viewer offers for its selection, with "3 selected" under each. */
    private fun selectionItems(selection: PaletteSelectionState): List<CommandPalette.Item> {
        if (selection.count == 0) return emptyList()
        val subtitle = selectedText(selection.count)
        return selection.commands.sortedBy { it.ordinal }.map { command ->
            CommandPalette.Item(
                id = PaletteSelectionCommands.id(command),
                title = context.getString(PaletteSelectionCommands.title(command)),
                kind = CommandPalette.Kind.COMMAND,
                action = CommandPalette.Action.OnSelection(command),
                subtitle = subtitle,
                keywords = PaletteSelectionCommands.keywords(command),
            )
        }
    }

    /**
     * What the typed words ask of the selection: "add to Summer" (the best matching own albums as "Add to “Summer”"),
     * "rate 4" or "★★★★" (the rating, SPEC §7.8).
     */
    private fun intentItems(text: String, selection: PaletteSelectionState): List<CommandPalette.Item> {
        if (selection.count == 0) return emptyList()
        return when (val intent = CommandPalette.intent(text)) {
            is CommandPalette.Intent.Rate -> rateItems(text, intent.stars, selection)
            is CommandPalette.Intent.AddToAlbum -> albumItems(intent.name, selection)
            null -> emptyList()
        }
    }

    /** "rate 4", "★★★★": "4 stars" for the selection, where it can be rated. */
    private fun rateItems(text: String, stars: Int, selection: PaletteSelectionState): List<CommandPalette.Item> =
        if (!selection.canRate) {
            emptyList()
        } else {
            listOf(
                CommandPalette.Item(
                    id = "rate:$stars",
                    title = cullingRatingTitle(context.resources, stars),
                    kind = CommandPalette.Kind.COMMAND,
                    action = CommandPalette.Action.Rate(stars),
                    subtitle = selectedText(selection.count),
                    keywords = listOf(text),
                ),
            )
        }

    /** "add to Summer": the best matching own albums. */
    private fun albumItems(name: String, selection: PaletteSelectionState): List<CommandPalette.Item> {
        if (selection.albums.isEmpty()) return emptyList()
        val subtitle = selectedText(selection.count)
        return CommandPalette.albumTargets(name, selection.albums) { id, title ->
            CommandPalette.Item(
                id = "addto:$id",
                title = context.getString(R.string.palette_add_to_named_album, title),
                kind = CommandPalette.Kind.COMMAND,
                action = CommandPalette.Action.AddToAlbum(id, title),
                subtitle = subtitle,
                keywords = listOf("add to $title"),
            )
        }
    }

    private fun selectedText(count: Int): String =
        context.resources.getQuantityString(R.plurals.library_selected, count, count)

    private fun catalogItems(
        vocabulary: SearchVocabulary,
        years: List<Pair<Int, Int>>,
        smart: List<Pair<String, String>>,
    ): List<CommandPalette.Item> = buildList {
        vocabulary.albums.forEach {
            add(item("album:${it.id}", it.title, CommandPalette.Kind.ALBUM, CommandPalette.Action.OpenAlbum(it.id)))
        }
        smart.forEach { (id, name) ->
            add(item("smart:$id", name, CommandPalette.Kind.SMART_ALBUM, CommandPalette.Action.OpenSmartAlbum(id)))
        }
        vocabulary.people.forEach {
            add(item("person:${it.id}", it.name, CommandPalette.Kind.PERSON, CommandPalette.Action.OpenPerson(it.id)))
        }
        vocabulary.places.forEach {
            add(item("place:$it", it, CommandPalette.Kind.PLACE, CommandPalette.Action.OpenPlace(it)))
        }
        vocabulary.tags.forEach {
            add(item("tag:${it.id}", it.name, CommandPalette.Kind.TAG, CommandPalette.Action.OpenTag(it.id)))
        }
        val today = today()
        years.filter { (year, _) -> year in FIRST_YEAR..today.year }.forEach { (year, count) ->
            add(
                CommandPalette.Item(
                    id = "year:$year",
                    title = year.toString(),
                    kind = CommandPalette.Kind.YEAR,
                    action = CommandPalette.Action.Search(listOf(SearchDates.year(year))),
                    subtitle = context.resources.getQuantityString(
                        R.plurals.palette_year_count,
                        count,
                        count.toString(),
                    ),
                ),
            )
        }
    }

    private fun item(id: String, title: String, kind: CommandPalette.Kind, action: CommandPalette.Action) =
        CommandPalette.Item(id = id, title = title, kind = kind, action = action)

    private fun label(chip: SearchFilter): String = when (chip) {
        is SearchFilter.Text -> chip.text
        is SearchFilter.Place -> chip.name
        is SearchFilter.Person -> chip.name
        is SearchFilter.Tag -> chip.name
        is SearchFilter.Album -> chip.title
        is SearchFilter.DateRange -> SearchDates.label(chip, locale)
        SearchFilter.Favorites -> context.getString(R.string.search_chip_favorites)
        SearchFilter.Videos -> context.getString(R.string.search_chip_videos)
        SearchFilter.Photos -> context.getString(R.string.search_chip_photos)
        is SearchFilter.Rating -> ratingChipLabel(context.resources, chip.stars)
        is SearchFilter.Camera -> chip.name
        is SearchFilter.Lens -> chip.name
    }

    private fun today() = LocalDate.now()

    companion object {
        /** The command that syncs the library at once. */
        const val SYNC_NOW = "syncNow"
        private const val WORDS_ID = "words:"
        private const val FIRST_YEAR = 1900
        private const val STOP_TIMEOUT_MS = 5_000L
    }
}
