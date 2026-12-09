/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.search

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.connectivity.NetworkMonitor
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.people.PeopleRepository
import com.nextcloud.photos.core.data.search.RecentSearchStore
import com.nextcloud.photos.core.data.search.SearchRequests
import com.nextcloud.photos.core.data.search.SmartAlbumStore
import com.nextcloud.photos.core.domain.search.DatePhrases
import com.nextcloud.photos.core.domain.search.NaturalSearch
import com.nextcloud.photos.core.domain.search.RecentSearches
import com.nextcloud.photos.core.domain.search.SearchChips
import com.nextcloud.photos.core.domain.search.SearchDates
import com.nextcloud.photos.core.domain.search.SearchSuggestions
import com.nextcloud.photos.core.domain.search.SearchVocabulary
import com.nextcloud.photos.core.domain.search.SmartRules
import com.nextcloud.photos.core.domain.timeline.GridItem
import com.nextcloud.photos.core.domain.timeline.Grouping
import com.nextcloud.photos.core.domain.timeline.TimelineSections
import com.nextcloud.photos.core.model.SearchFilter
import com.nextcloud.photos.feature.library.ContentLoader
import com.nextcloud.photos.feature.library.R
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import javax.inject.Inject

data class SearchUiState(
    /** The words being typed; suggestions show while there are some. */
    val query: String = "",
    /** The chips the results answer (SR-2). */
    val filters: List<SearchFilter> = emptyList(),
    /** Chips for the typed words (SR-1): dates, places, people, tags, albums, and the words themselves last. */
    val suggestions: List<SearchFilter> = emptyList(),
    /**
     * The typed sentence read as several chips ("videos of Anna in Paris 2023" → Videos · Anna · Paris · 2023, iOS
     * `NaturalSearch`); empty when the words are a single name, which the suggestions cover.
     */
    val understood: List<SearchFilter> = emptyList(),
    /** The last searches of the account, newest first, shown before anything is typed. */
    val recents: List<List<SearchFilter>> = emptyList(),
    val results: List<GridItem> = emptyList(),
    /** How many photos and videos [results] has. */
    val count: Int = 0,
    /** True when [results] answer [filters]; false while there are none or the results are not there yet. */
    val searched: Boolean = false,
    /** False while the device has no network; search still covers the index on the device (SPEC §6.3). */
    val online: Boolean = true,
    /** What a chip can be changed to (another person, place, tag or album). */
    val vocabulary: SearchVocabulary = SearchVocabulary(),
    /** The name of the smart album just saved from the chips (SR-5), while its message shows. */
    val savedAs: String? = null,
) {
    val typing: Boolean get() = query.isNotBlank()

    /** A finished search without results (SPEC §6.3 empty state). */
    val noResults: Boolean get() = searched && count == 0
}

/**
 * Search over the local index with chips (SPEC §7.7, SR-1…SR-3, as iOS `SearchScreen`): typed words suggest chips, the
 * chips find the photos (AND between kinds, OR within a kind) and each chip can be changed or removed.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
@Suppress("TooManyFunctions", "LongParameterList") // one function per thing the search screen does; Hilt injects
class SearchViewModel @Inject constructor(
    accounts: AccountRepository,
    private val library: LibraryRepository,
    network: NetworkMonitor,
    people: PeopleRepository,
    albums: AlbumRepository,
    private val smartAlbums: SmartAlbumStore,
    private val recentSearches: RecentSearchStore,
    requests: SearchRequests,
    private val savedState: SavedStateHandle,
    @ApplicationContext context: Context,
) : ViewModel() {

    private val query = MutableStateFlow(savedState[KEY_QUERY] ?: "")
    private val filters = MutableStateFlow(
        savedState.get<String>(KEY_FILTERS)?.let(SearchFilter::decode).orEmpty(),
    )
    private val account = accounts.currentAccount
    private val savedAs = MutableStateFlow<String?>(null)
    private val keywords = SearchKeywords.of(context)
    private val locale: Locale = context.resources.configuration.locales[0] ?: Locale.getDefault()

    /** Person and album chips need their photos; they are read from the server when the chip is added. */
    private val personContent = ContentLoader<Long>(viewModelScope, account) { account, id ->
        people.refreshContent(account, id)
    }
    private val albumContent = ContentLoader<Long>(viewModelScope, account) { account, id ->
        albums.refreshContent(account, id)
    }

    private val vocabulary: Flow<SearchVocabulary> = account.flatMapLatest { account ->
        if (account == null) flowOf(SearchVocabulary()) else library.searchVocabulary(account.id)
    }.map { it.copy(keywords = keywords) }

    private val suggestions = combine(query.debounce(DEBOUNCE_MS), vocabulary) { text, vocabulary ->
        Typed(
            text,
            SearchSuggestions.suggestions(text, vocabulary, LocalDate.now(), locale),
            understood(text, vocabulary),
        )
    }

    private val recents: Flow<RecentSearches> = account.flatMapLatest { account ->
        if (account == null) flowOf(RecentSearches()) else recentSearches.recents(account.id)
    }

    /** The results with the chips they answer; the previous results stay while the next search runs. */
    private val results = combine(account, filters) { account, filters -> account to filters }
        .flatMapLatest { (account, filters) ->
            if (account == null || filters.isEmpty()) {
                flowOf(null)
            } else {
                library.searchTimeline(account.id, filters).map { entries ->
                    val zone = ZoneId.systemDefault()
                    Results(
                        filters,
                        TimelineSections.flatten(TimelineSections.group(entries, Grouping.MONTH, zone)),
                        entries.size,
                    )
                }
            }
        }

    val state: StateFlow<SearchUiState> = combine(query, filters, suggestions, results, network.online) {
            text,
            filters,
            suggestions,
            results,
            online,
        ->
        SearchUiState(
            query = text,
            filters = filters,
            suggestions = if (text.isNotBlank() && suggestions.text == text) suggestions.suggestions else emptyList(),
            understood = if (text.isNotBlank() && suggestions.text == text) suggestions.understood else emptyList(),
            results = results?.items.orEmpty(),
            count = results?.count ?: 0,
            searched = filters.isNotEmpty() && results?.filters == filters,
            online = online,
        )
    }.combine(vocabulary) { state, vocabulary -> state.copy(vocabulary = vocabulary) }
        .combine(savedAs) { state, saved -> state.copy(savedAs = saved) }
        .combine(recents) { state, recents -> state.copy(recents = recents.entries) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SearchUiState())

    init {
        // A search chosen in the command palette (a year, a typed sentence).
        viewModelScope.launch {
            requests.requests.filterNotNull().collect { chips ->
                search(chips)
                requests.consume(chips)
            }
        }
        // The words of a `search?q=` link (an assistant's "search photos", SPEC §7.23): a new search, read as typed.
        viewModelScope.launch {
            requests.texts.filterNotNull().collect { text ->
                search(chipsFor(text, vocabulary.first()))
                requests.consumeText(text)
            }
        }
    }

    /** What Return would add for [text] in an empty field: the sentence's chips, else the top suggestion or words. */
    private fun chipsFor(text: String, vocabulary: SearchVocabulary): List<SearchFilter> {
        understood(text, vocabulary).takeIf { it.isNotEmpty() }?.let { return it }
        val suggestions = SearchSuggestions.suggestions(text, vocabulary, LocalDate.now(), locale)
        return listOf(SearchChips.commit(text, suggestions, emptyList()) ?: SearchFilter.Text(text.trim()))
    }

    fun setQuery(value: String) {
        query.value = value
        savedState[KEY_QUERY] = value
    }

    /**
     * Return in the field: a sentence read as several chips adds them all; otherwise the top suggestion, else the typed
     * words, becomes a chip (iOS `SearchCommit`).
     */
    fun commit() {
        val typed = query.value
        val understood = understood(typed, state.value.vocabulary)
        if (understood.isNotEmpty()) {
            addAll(understood)
            return
        }
        val current = state.value.suggestions.takeIf { state.value.query == typed }
            ?: SearchSuggestions.suggestions(typed, state.value.vocabulary, LocalDate.now(), locale)
        val chip = SearchChips.commit(typed, current, filters.value) ?: return
        add(chip)
    }

    /** Adds a suggestion or quick chip and clears the field; a date or media kind replaces the one there. */
    fun add(chip: SearchFilter) {
        setQuery("")
        setFilters(SearchChips.add(filters.value, chip))
        load(chip)
    }

    /** Adds the chips a typed sentence was read as (a date or media kind replaces the one there). */
    fun addAll(chips: List<SearchFilter>) {
        setQuery("")
        setFilters(chips.fold(filters.value) { active, chip -> SearchChips.add(active, chip) })
        chips.forEach(::load)
    }

    /** Searches for these chips again (a recent search). */
    fun search(chips: List<SearchFilter>) {
        setQuery("")
        setFilters(chips)
        chips.forEach(::load)
    }

    /** Takes a search out of the recent searches. */
    fun forget(search: List<SearchFilter>) {
        viewModelScope.launch { account.first()?.let { recentSearches.remove(it.id, search) } }
    }

    fun clearRecents() {
        viewModelScope.launch { account.first()?.let { recentSearches.clear(it.id) } }
    }

    /** Changes the words of a words chip; without words the chip goes. */
    fun changeWords(chip: SearchFilter.Text, words: String) {
        val text = words.trim()
        if (text.isEmpty()) remove(chip) else replace(chip, SearchFilter.Text(text))
    }

    fun replace(old: SearchFilter, new: SearchFilter) {
        setFilters(SearchChips.replace(filters.value, old, new))
        load(new)
    }

    fun remove(chip: SearchFilter) = setFilters(SearchChips.remove(filters.value, chip))

    fun clear() {
        setFilters(emptyList())
        setQuery("")
    }

    /** The period before or after a date chip; null when it would be in the future. */
    fun shifted(chip: SearchFilter.DateRange, step: Int): SearchFilter.DateRange? =
        SearchDates.shifted(chip, step, LocalDate.now())

    /**
     * Saves the chips as a smart album (SR-5) shared with the user's other devices and the iOS app
     * (`/.nextcloud-photos/smart-albums.json`).
     */
    fun saveSmartAlbum(name: String) {
        val chips = filters.value
        val title = name.trim()
        if (chips.isEmpty() || title.isEmpty()) return
        viewModelScope.launch {
            val current = account.first() ?: return@launch
            smartAlbums.create(current, title, SmartRules.fromSearch(chips, ZoneId.systemDefault()))
            savedAs.value = title
        }
    }

    fun dismissSaved() {
        savedAs.value = null
    }

    /** The chips as they go to the viewer, which pages through the same results. */
    fun encoded(): String = SearchFilter.encode(filters.value)

    private fun setFilters(value: List<SearchFilter>) {
        filters.value = value
        savedState[KEY_FILTERS] = SearchFilter.encode(value)
        // Every search is remembered (iOS remembers each search that ran).
        if (value.isNotEmpty()) viewModelScope.launch { account.first()?.let { recentSearches.add(it.id, value) } }
    }

    private fun understood(text: String, vocabulary: SearchVocabulary): List<SearchFilter> {
        if (text.isBlank()) return emptyList()
        val chips = NaturalSearch.interpret(text, vocabulary, DatePhrases.Context(LocalDate.now(), locale))
        return chips.takeIf(NaturalSearch::saysMore).orEmpty()
    }

    private fun load(chip: SearchFilter) {
        when (chip) {
            is SearchFilter.Person -> personContent.refresh(chip.id)
            is SearchFilter.Album -> albumContent.refresh(chip.id)
            else -> Unit
        }
    }

    private data class Typed(val text: String, val suggestions: List<SearchFilter>, val understood: List<SearchFilter>)

    private data class Results(val filters: List<SearchFilter>, val items: List<GridItem>, val count: Int)

    private companion object {
        const val DEBOUNCE_MS = 150L
        const val STOP_TIMEOUT_MS = 5_000L
        const val KEY_QUERY = "search_query"
        const val KEY_FILTERS = "search_filters"
    }
}

/** The words that mean favourites, videos or still photos, in the user's language. */
internal object SearchKeywords {
    fun of(context: Context): List<Pair<String, SearchFilter>> = listOf(
        R.string.search_words_favorites to SearchFilter.Favorites,
        R.string.search_words_videos to SearchFilter.Videos,
        R.string.search_words_photos to SearchFilter.Photos,
    ).flatMap { (words, chip) ->
        context.getString(words).split(',').map { it.trim() }.filter { it.isNotEmpty() }.map { it to chip }
    }
}
