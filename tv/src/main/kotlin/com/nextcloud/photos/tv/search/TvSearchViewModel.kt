/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.search

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.people.PeopleRepository
import com.nextcloud.photos.core.data.search.RecentSearchStore
import com.nextcloud.photos.core.domain.search.DatePhrases
import com.nextcloud.photos.core.domain.search.NaturalSearch
import com.nextcloud.photos.core.domain.search.RecentSearches
import com.nextcloud.photos.core.domain.search.SearchChips
import com.nextcloud.photos.core.domain.search.SearchSuggestions
import com.nextcloud.photos.core.domain.search.SearchVocabulary
import com.nextcloud.photos.core.model.SearchFilter
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.tv.R
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale
import javax.inject.Inject

/** The TV's search (SPEC §9 beyond iOS): the phone's on-device search, typed with the remote or spoken. */
data class TvSearchUiState(
    val query: String = "",
    val filters: List<SearchFilter> = emptyList(),
    /** A typed sentence read as several chips ("anna lisbon 2023"); empty when it is one name or words. */
    val understood: List<SearchFilter> = emptyList(),
    val suggestions: List<SearchFilter> = emptyList(),
    val results: List<TimelineEntry> = emptyList(),
    /** The results answer [filters] (false while the search runs). */
    val searched: Boolean = false,
    val recents: List<List<SearchFilter>> = emptyList(),
)

/** What the search tab can do. */
data class TvSearchActions(
    val onQueryChange: (String) -> Unit = {},
    val onCommit: () -> Unit = {},
    val onAdd: (List<SearchFilter>) -> Unit = {},
    val onSearch: (List<SearchFilter>) -> Unit = {},
    val onRemove: (SearchFilter) -> Unit = {},
    val onClear: () -> Unit = {},
    /** A result in the viewer, paging through the results. */
    val onOpen: (List<SearchFilter>, Long) -> Unit = { _, _ -> },
    val onPlay: (List<SearchFilter>) -> Unit = {},
)

@HiltViewModel
class TvSearchViewModel @Inject constructor(
    accounts: AccountRepository,
    private val library: LibraryRepository,
    private val people: PeopleRepository,
    private val albums: AlbumRepository,
    private val recentSearches: RecentSearchStore,
    @ApplicationContext context: Context,
) : ViewModel() {
    private val account = accounts.currentAccount.distinctUntilChanged { a, b -> a?.id == b?.id }
    private val query = MutableStateFlow("")
    private val filters = MutableStateFlow<List<SearchFilter>>(emptyList())
    private val locale: Locale = context.resources.configuration.locales[0] ?: Locale.getDefault()
    private val keywords = keywords(context)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val vocabulary: Flow<SearchVocabulary> = account.flatMapLatest { account ->
        if (account == null) flowOf(SearchVocabulary()) else library.searchVocabulary(account.id)
    }.map { it.copy(keywords = keywords) }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val results: Flow<Pair<List<SearchFilter>, List<TimelineEntry>>?> =
        combine(account, filters) { account, filters -> account to filters }
            .flatMapLatest { (account, filters) ->
                if (account == null || filters.isEmpty()) {
                    flowOf(null)
                } else {
                    library.searchTimeline(account.id, filters).map { filters to it }
                }
            }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val recents: Flow<RecentSearches> = account.flatMapLatest { account ->
        if (account == null) flowOf(RecentSearches()) else recentSearches.recents(account.id)
    }

    val state: StateFlow<TvSearchUiState> = combine(query, filters, vocabulary, results, recents) {
            text,
            active,
            vocabulary,
            results,
            recents,
        ->
        TvSearchUiState(
            query = text,
            filters = active,
            understood = understood(text, vocabulary),
            suggestions = SearchSuggestions.suggestions(text, vocabulary, LocalDate.now(), locale)
                .filter { chip -> active.none { it.key == chip.key } },
            results = results?.second.orEmpty(),
            searched = active.isNotEmpty() && results?.first == active,
            recents = recents.entries,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MILLIS), TvSearchUiState())

    fun setQuery(value: String) {
        query.value = value
    }

    /** The keyboard's Search: a sentence read as several chips adds them all, else the top suggestion or the words. */
    fun commit() {
        viewModelScope.launch {
            val typed = query.value
            val vocabulary = vocabulary.first()
            val understood = understood(typed, vocabulary)
            if (understood.isNotEmpty()) {
                addAll(understood)
                return@launch
            }
            val suggestions = SearchSuggestions.suggestions(typed, vocabulary, LocalDate.now(), locale)
            SearchChips.commit(typed, suggestions, filters.value)?.let { addAll(listOf(it)) }
        }
    }

    /** A suggestion, quick chip or the understood row; the field is cleared. */
    fun addAll(chips: List<SearchFilter>) {
        query.value = ""
        setFilters(chips.fold(filters.value) { active, chip -> SearchChips.add(active, chip) })
        chips.forEach(::load)
    }

    /** A recent search, again. */
    fun search(chips: List<SearchFilter>) {
        query.value = ""
        setFilters(chips)
        chips.forEach(::load)
    }

    fun remove(chip: SearchFilter) = setFilters(SearchChips.remove(filters.value, chip))

    fun clear() {
        query.value = ""
        setFilters(emptyList())
    }

    private fun setFilters(value: List<SearchFilter>) {
        filters.value = value
        if (value.isNotEmpty()) viewModelScope.launch { account.first()?.let { recentSearches.add(it.id, value) } }
    }

    private fun understood(text: String, vocabulary: SearchVocabulary): List<SearchFilter> {
        if (text.isBlank()) return emptyList()
        val chips = NaturalSearch.interpret(text, vocabulary, DatePhrases.Context(LocalDate.now(), locale))
        return chips.takeIf(NaturalSearch::saysMore).orEmpty()
    }

    /** People's and albums' photos are read from the server when their chip is added (as on the phone). */
    private fun load(chip: SearchFilter) {
        viewModelScope.launch {
            val current = account.first() ?: return@launch
            runCatching {
                when (chip) {
                    is SearchFilter.Person -> people.refreshContent(current, chip.id)
                    is SearchFilter.Album -> albums.refreshContent(current, chip.id)
                    else -> Unit
                }
            }
        }
    }

    companion object {
        private const val STOP_MILLIS = 5_000L

        /** The words for Favourites, Videos and Photos in the user's language, as the phone's search reads them. */
        fun keywords(context: Context): List<Pair<String, SearchFilter>> = listOf(
            R.string.tv_search_words_favorites to SearchFilter.Favorites,
            R.string.tv_search_words_videos to SearchFilter.Videos,
            R.string.tv_search_words_photos to SearchFilter.Photos,
        ).flatMap { (words, chip) ->
            context.getString(words).split(',').map { it.trim() }.filter { it.isNotEmpty() }.map { it to chip }
        }
    }
}
