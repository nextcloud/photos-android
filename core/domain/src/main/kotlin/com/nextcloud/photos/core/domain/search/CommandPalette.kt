/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.search

import com.nextcloud.photos.core.model.SearchFilter

/**
 * The command palette (Ctrl+K, SPEC §7.7, as iOS `CommandPalette`, iOS SPEC §16.2): one field that goes anywhere —
 * the app's places, albums, smart albums, people, places, tags, years, commands, and searches typed in words ("Lisbon
 * 2019", "favourites of Anna"). This is the part without UI: what an entry is and the order of the entries.
 */
object CommandPalette {
    /** What choosing an entry does. */
    sealed interface Action {
        /** A place of the app, by the app's name for it. */
        data class Go(val destination: String) : Action

        data class OpenAlbum(val id: Long) : Action

        data class OpenSmartAlbum(val id: String) : Action

        data class OpenPerson(val id: Long) : Action

        data class OpenPlace(val name: String) : Action

        data class OpenTag(val id: Long) : Action

        /** The Search tab with these chips. */
        data class Search(val filters: List<SearchFilter>) : Action

        /** A command of the app, by the app's name for it. */
        data class Command(val command: String) : Action
    }

    /** What kind of thing an entry is; the list says it at the end of the row, and equal scores sort by it. */
    enum class Kind { SEARCH, COMMAND, DESTINATION, ALBUM, SMART_ALBUM, PERSON, PLACE, TAG, YEAR }

    /**
     * One entry. [id] is stable across starts of the app (recent entries are remembered by it); [keywords] are other
     * words it is found by ("trash" for Recently deleted).
     */
    data class Item(
        val id: String,
        val title: String,
        val kind: Kind,
        val action: Action,
        val subtitle: String? = null,
        val keywords: List<String> = emptyList(),
    )

    /** How many entries the list shows at most. */
    const val LIMIT = 40

    /** How many recent entries are remembered. */
    const val RECENT_LIMIT = 8

    /** The score of a name typed in full. */
    private const val EXACT_SCORE = 1.05
    private const val RECENT_BONUS = 0.12
    private const val SEARCH_BONUS = 0.2
    private const val BELOW = 0.01

    /**
     * The entries for [query], best first.
     *
     * @param recents ids of recently chosen entries, newest first: shown first when nothing is typed (then the app's
     *   places), and a little higher than others when something is
     * @param understood the typed words read as chips ([NaturalSearch]); when they say more than one name it is the
     *   first entry, unless a name is exactly what was typed (then it comes right after it)
     * @param searchItem the entry that searches for chips (its title is the UI's)
     */
    fun rank(
        query: String,
        items: List<Item>,
        recents: List<String>,
        understood: List<SearchFilter> = emptyList(),
        searchItem: (List<SearchFilter>) -> Item = { searchItem(it, it.joinToString(" · ") { chip -> chip.key }) },
    ): List<Item> {
        val typed = FuzzyMatch.words(query)
        if (typed.isEmpty()) {
            val byId = items.associateBy { it.id }
            val recent = recents.mapNotNull { byId[it] }
            return (recent + items.filter { it.kind == Kind.DESTINATION }).distinctBy { it.id }.take(LIMIT)
        }
        val scored = items.mapNotNull { item ->
            val score = FuzzyMatch.score(typed, item.title, item.keywords) ?: return@mapNotNull null
            val position = recents.indexOf(item.id)
            val bonus = if (position <
                0
            ) {
                0.0
            } else {
                RECENT_BONUS * (1 - position.toDouble() / maxOf(RECENT_LIMIT, recents.size))
            }
            item to score + bonus
        }.toMutableList()
        if (NaturalSearch.saysMore(understood)) {
            val best = scored.maxOfOrNull { it.second } ?: 0.0
            val score = if (best >= EXACT_SCORE) best - BELOW else maxOf(best, 1.0) + SEARCH_BONUS
            scored += searchItem(understood) to score
        }
        val ordered = scored.sortedWith(
            compareByDescending<Pair<Item, Double>> { it.second }
                .thenBy { it.first.kind }
                .thenBy { SearchText.fold(it.first.title) },
        )
        return ordered.map { it.first }.distinctBy { it.id }.take(LIMIT)
    }

    /** The entry that searches for chips. */
    fun searchItem(filters: List<SearchFilter>, title: String): Item = Item(
        id = "search:" + filters.joinToString("|") { it.key },
        title = title,
        kind = Kind.SEARCH,
        action = Action.Search(filters),
    )

    /** [recents] with [id] on top, at most [RECENT_LIMIT]. */
    fun remembering(id: String, recents: List<String>): List<String> =
        (listOf(id) + recents.filter { it != id }).take(RECENT_LIMIT)
}
