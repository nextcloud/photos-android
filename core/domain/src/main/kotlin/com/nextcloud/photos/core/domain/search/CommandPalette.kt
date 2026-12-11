/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.search

import com.nextcloud.photos.core.model.CullingTags
import com.nextcloud.photos.core.model.SearchFilter

/**
 * The command palette (Ctrl+K, SPEC §7.7, as iOS `CommandPalette`, iOS SPEC §16.2): one field that goes anywhere —
 * the app's places, albums, smart albums, people, places, tags, years, commands, and searches typed in words ("Lisbon
 * 2019", "favourites of Anna"). This is the part without UI: what an entry is and the order of the entries.
 */
object CommandPalette {
    /** What choosing an entry does. */
    sealed interface Action {
        /** Whether it acts on the selection of the grid or the viewer's photo. */
        val needsSelection: Boolean
            get() = this is OnSelection || this is AddToAlbum || this is Rate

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

        /** A command on the selection of the grid or the viewer's photo ([SelectionCommand]). */
        data class OnSelection(val command: SelectionCommand) : Action

        /** Adds the selection to this album (a typed "add to Summer", [intent]). */
        data class AddToAlbum(val id: Long, val title: String) : Action

        /** Gives the selection this many stars, 0 clears the rating (a typed "rate 4", "★★★★", [intent]). */
        data class Rate(val stars: Int) : Action
    }

    /**
     * What the palette can do with the selection of the grid or the photo in the viewer that was on top when it opened
     * (as iOS `CommandPalette.Command`'s selection commands); offered only where that grid or viewer offers it.
     */
    enum class SelectionCommand {
        FAVORITE,
        UNFAVORITE,
        ADD_TO_ALBUM,
        OPEN,
        INFO,
        EDIT,
        ADJUST_DATE,
        SET_LOCATION,
        TAGS,
        PICK,
        REJECT,
        UNFLAG,

        /** The selected 2–4 photos (or a stack's copies) side by side (SPEC §7.8). */
        COMPARE,
        SHARE,
        SAVE,
        EXPORT,
        ARCHIVE,
        UNARCHIVE,
        DELETE,
    }

    /** What typed words ask of the selection (as iOS `CommandPalette.Intent`). */
    sealed interface Intent {
        /** "add to Summer", "add to album Road trip", "put in summer": the album's name as typed (folded). */
        data class AddToAlbum(val name: String) : Intent

        /** "rate 4", "4 stars", "★★★★": the selection's rating (SPEC §7.8); 0 clears it. */
        data class Rate(val stars: Int) : Intent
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
    ) {
        /** Whether it acts on the selection: offered only while there is one. */
        val needsSelection: Boolean
            get() = action.needsSelection
    }

    /** How many entries the list shows at most. */
    const val LIMIT = 40

    /** How many recent entries are remembered. */
    const val RECENT_LIMIT = 8

    /** The score of a name typed in full. */
    private const val EXACT_SCORE = 1.05
    private const val RECENT_BONUS = 0.12
    private const val SEARCH_BONUS = 0.2
    private const val BELOW = 0.01
    private const val SELECTION_BONUS = 0.04
    private const val EXTRA_BONUS = 0.3

    /** How many albums a typed "add to …" offers at most. */
    const val ALBUM_TARGETS = 5

    /**
     * The entries for [query], best first.
     *
     * @param recents ids of recently chosen entries, newest first: shown first when nothing is typed (then the app's
     *   places), and a little higher than others when something is
     * @param understood the typed words read as chips ([NaturalSearch]); when they say more than one name it is the
     *   first entry, unless a name is exactly what was typed (then it comes right after it)
     * @param searchItem the entry that searches for chips (its title is the UI's)
     * @param hasSelection whether the grid or viewer has a selection: without one, entries that act on it are left out;
     *   with one, they follow the recent entries when nothing is typed and rank a little higher when something is
     * @param extra entries made for the typed words ("Add to “Summer”"), which rank higher: they are what was asked
     */
    @Suppress("LongParameterList") // as iOS `rank`
    fun rank(
        query: String,
        items: List<Item>,
        recents: List<String>,
        understood: List<SearchFilter> = emptyList(),
        hasSelection: Boolean = false,
        extra: List<Item> = emptyList(),
        searchItem: (List<SearchFilter>) -> Item = { searchItem(it, it.joinToString(" · ") { chip -> chip.key }) },
    ): List<Item> {
        val extraIds = extra.mapTo(HashSet()) { it.id }
        val usable = (items.filter { it.id !in extraIds } + extra).filter { hasSelection || !it.needsSelection }
        val typed = FuzzyMatch.words(query)
        if (typed.isEmpty()) {
            val byId = usable.associateBy { it.id }
            val recent = recents.mapNotNull { byId[it] }
            val onSelection = usable.filter { it.needsSelection && it.kind == Kind.COMMAND }
            val places = usable.filter { it.kind == Kind.DESTINATION }
            return (recent + onSelection + places).distinctBy { it.id }.take(LIMIT)
        }
        val scored = usable.mapNotNull { item ->
            val score = FuzzyMatch.score(typed, item.title, item.keywords) ?: return@mapNotNull null
            val position = recents.indexOf(item.id)
            val bonus = if (position <
                0
            ) {
                0.0
            } else {
                RECENT_BONUS * (1 - position.toDouble() / maxOf(RECENT_LIMIT, recents.size))
            }
            val selection = if (item.needsSelection) SELECTION_BONUS else 0.0
            val asked = if (item.id in extraIds) EXTRA_BONUS else 0.0
            item to score + bonus + selection + asked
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

    /**
     * What [query] asks of the selection, if anything (as iOS `CommandPalette.intent`): "add to Summer", "add to album
     * Road trip", "add Summer", "put in / move to / copy into summer"; "rate 4", "4 stars", "★★★★".
     */
    @Suppress("ReturnCount") // as iOS: stars, then an album, then a rating in words
    fun intent(query: String): Intent? {
        val typed = query.trim()
        if (typed.isNotEmpty() && typed.length <= CullingTags.MAX_RATING && typed.all { it == '★' }) {
            return Intent.Rate(typed.length)
        }
        val words = FuzzyMatch.words(query)
        val first = words.firstOrNull() ?: return null
        val second = words.getOrNull(1)
        val rest = when {
            first == "add" && second in INTO -> words.drop(2)
            first in MOVES && second in PLACES -> words.drop(2)
            first == "add" && second != null -> words.drop(1)
            else -> emptyList()
        }
        val album = if (rest.firstOrNull() == "album") rest.drop(1) else rest
        return if (album.isNotEmpty()) Intent.AddToAlbum(album.joinToString(" ")) else rating(words)
    }

    /** "rate 4", "4 stars" (0–5). */
    private fun rating(words: List<String>): Intent.Rate? {
        val stars = when {
            words.firstOrNull() == "rate" -> words.getOrNull(1)?.toIntOrNull()
            words.size == 2 && words[1] in STAR_WORDS -> words[0].toIntOrNull()
            else -> null
        }
        return stars?.takeIf { it in 0..CullingTags.MAX_RATING }?.let(Intent::Rate)
    }

    /** The albums whose title matches [name], best first, at most [ALBUM_TARGETS], made into entries by [make]. */
    fun albumTargets(name: String, albums: List<Pair<Long, String>>, make: (Long, String) -> Item): List<Item> {
        val typed = FuzzyMatch.words(name)
        return albums.mapNotNull { (id, title) -> FuzzyMatch.score(typed, title)?.let { Triple(id, title, it) } }
            .sortedByDescending { it.third }
            .take(ALBUM_TARGETS)
            .map { (id, title) -> make(id, title) }
    }

    private val INTO = setOf("to", "into")
    private val STAR_WORDS = setOf("star", "stars")
    private val MOVES = setOf("put", "move", "copy")
    private val PLACES = setOf("in", "into", "to")

    /** [recents] with [id] on top, at most [RECENT_LIMIT]. */
    fun remembering(id: String, recents: List<String>): List<String> =
        (listOf(id) + recents.filter { it != id }).take(RECENT_LIMIT)
}
