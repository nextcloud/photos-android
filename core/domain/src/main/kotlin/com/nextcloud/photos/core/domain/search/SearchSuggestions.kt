/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.search

import com.nextcloud.photos.core.model.SearchFilter
import java.text.Normalizer
import java.time.LocalDate
import java.util.Locale

/** Case- and diacritic-insensitive text for matching ("Évora" and "evora"). */
object SearchText {
    private val marks = Regex("\\p{Mn}+")

    fun fold(text: String): String =
        marks.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)
}

/** What the library knows by name, for suggestions (SR-1, as iOS `SearchSuggestions.Vocabulary`). */
data class SearchVocabulary(
    val places: List<String> = emptyList(),
    val people: List<SearchFilter.Person> = emptyList(),
    val tags: List<SearchFilter.Tag> = emptyList(),
    val albums: List<SearchFilter.Album> = emptyList(),
    /** Words for the chips without a name, in the user's language ("favourites", "videos", "photos"). */
    val keywords: List<Pair<String, SearchFilter>> = emptyList(),
    /** The cameras and lenses the library's photos were taken with, most used first (as iOS, iOS SPEC §22.3). */
    val cameras: List<String> = emptyList(),
    val lenses: List<String> = emptyList(),
)

/**
 * Suggestions for the typed text (SR-1, as iOS `SearchSuggestions.suggestions`): dates, keywords, places, people,
 * tags, albums, cameras (also by the model alone: "x100" finds "Fujifilm X100V") and lenses, prefix matches before
 * matches inside a name, at most [PER_GROUP] of each, and last the words themselves.
 */
object SearchSuggestions {
    const val PER_GROUP = 6
    private const val MIN_KEYWORD = 3

    fun suggestions(query: String, vocabulary: SearchVocabulary, today: LocalDate, locale: Locale): List<SearchFilter> {
        val typed = query.trim()
        if (typed.isEmpty()) return emptyList()
        val folded = SearchText.fold(typed)
        val keywords = if (folded.length < MIN_KEYWORD) {
            emptyList()
        } else {
            vocabulary.keywords.filter { (word, _) -> SearchText.fold(word).startsWith(folded) }
                .map { it.second }.distinct()
        }
        return SearchDates.dateFilters(typed, today, locale) +
            keywords +
            matches(vocabulary.places, folded) { it }.map { SearchFilter.Place(it) } +
            matches(vocabulary.people, folded) { it.name } +
            matches(vocabulary.tags, folded) { it.name } +
            matches(vocabulary.albums, folded) { it.title } +
            cameraMatches(vocabulary.cameras, folded).map { SearchFilter.Camera(it) } +
            matches(vocabulary.lenses, folded) { it }.map { SearchFilter.Lens(it) } +
            SearchFilter.Text(typed)
    }

    /** Cameras for the typed text: as [matches], and also by the model alone, after the make (as iOS). */
    private fun cameraMatches(names: List<String>, folded: String): List<String> {
        val direct = matches(names, folded) { it }
        val byModel = names.filter { name ->
            name !in direct && NaturalSearch.words(name).drop(1).any { it.startsWith(folded) }
        }.sorted()
        return (direct + byModel).take(PER_GROUP)
    }

    private fun <T> matches(items: List<T>, folded: String, name: (T) -> String): List<T> {
        val named = items.map { it to SearchText.fold(name(it)) }
        val prefix = named.filter { it.second.startsWith(folded) }
        val inside = named.filter { !it.second.startsWith(folded) && it.second.contains(folded) }
        val order = compareBy<Pair<T, String>> { it.second }
        return (prefix.sortedWith(order) + inside.sortedWith(order)).take(PER_GROUP).map { it.first }
    }
}

/** Adding, changing and removing chips (SR-2, as iOS `SearchScreen.apply` and `SearchCommit`). */
object SearchChips {
    /**
     * Adds [chips], replacing a date, media-kind or rating chip already there; chips already there stay where they
     * are.
     */
    fun add(active: List<SearchFilter>, vararg chips: SearchFilter): List<SearchFilter> {
        var result = active
        for (chip in chips) {
            if (result.any { it.key == chip.key }) continue
            result = when (chip) {
                is SearchFilter.DateRange -> result.filterNot { it is SearchFilter.DateRange }

                SearchFilter.Videos, SearchFilter.Photos ->
                    result.filterNot { it == SearchFilter.Videos || it == SearchFilter.Photos }

                is SearchFilter.Rating -> result.filterNot { it is SearchFilter.Rating }

                else -> result
            } + chip
        }
        return result
    }

    fun replace(active: List<SearchFilter>, old: SearchFilter, new: SearchFilter): List<SearchFilter> =
        if (active.any { it.key == new.key }) {
            active.filterNot { it.key == old.key }
        } else {
            active.map { if (it.key == old.key) new else it }
        }

    fun remove(active: List<SearchFilter>, chip: SearchFilter): List<SearchFilter> = active.filterNot {
        it.key ==
            chip.key
    }

    /** Return in the field: the top suggestion that is not a chip yet, else the typed words (iOS `SearchCommit`). */
    fun commit(typed: String, suggestions: List<SearchFilter>, active: List<SearchFilter>): SearchFilter? {
        val text = typed.trim()
        if (text.isEmpty()) return null
        return suggestions.firstOrNull { chip -> active.none { it.key == chip.key } }
            ?: SearchFilter.Text(text).takeIf { free -> active.none { it.key == free.key } }
    }
}
