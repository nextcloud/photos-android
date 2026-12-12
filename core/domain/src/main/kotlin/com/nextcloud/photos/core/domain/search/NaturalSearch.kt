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
 * Turns what people type into chips, on the device and without a language model (SPEC §7.7, as iOS `NaturalSearch`,
 * iOS SPEC §16.2): "videos of Anna in Paris 2023" → Videos · Anna · Paris · 2023.
 *
 * Read from left to right; at each word the longest of these wins:
 *  1. a date ([DatePhrases]),
 *  2. a rating ("5 stars", "4+ stars", "★★★", "rated 3", "at least 4 stars", "three-star"; the last one counts),
 *  3. a media kind or favourites ("videos", "photos only", "no videos", "favourites"),
 *  4. a name the library knows: a person (also by first name when only one person has it, and "Anna's"), a place, a
 *     tag, an album (only next to the word "album"), a camera (also by its model alone, "x100v", when no other camera
 *     has that model) or a lens (iOS SPEC §22.3),
 *  5. a filler word ("of", "at", "the", "photos"…), which is dropped.
 * The words that are left become one free-text chip, so plain text keeps working as before. A person comes first after
 * "with" or "of", a place after "in", "at" or "from".
 *
 * Unlike iOS there are no "shows" chips (no on-device labels, SR-7): such words stay in the free text.
 */
object NaturalSearch {
    /** Words that only join the others. */
    val fillers: Set<String> = setOf(
        "a", "an", "the", "of", "with", "and", "&", "at", "in", "on", "from", "during", "near", "around", "by", "my",
        "our", "me", "us", "show", "find", "all", "any", "some", "photos", "photo", "pictures", "picture", "pics",
        "pic",
        "images", "image", "shots", "shot", "taken", "that", "which", "were", "was", "is", "are", "to", "for", "where",
        "when", "who", "while", "having", "had", "has", "doing", "being", "together", "everything", "stuff", "things",
        "or",
    )
    private val favoriteWords = setOf(
        "favorite", "favorites", "favourite", "favourites", "faves", "fave", "fav", "favs", "loved", "hearted", "liked",
    )
    private val videoWords = setOf("video", "videos", "movie", "movies", "clip", "clips", "film", "films", "footage")
    private val stillWords = setOf("still", "stills")
    private val photoWords = setOf("photos", "photo", "pictures", "pics", "images")
    private val albumWords = setOf("album", "albums")
    private val personPrepositions = setOf("with", "of", "featuring", "and")
    private val placePrepositions = setOf("in", "at", "from", "near", "around", "to")
    private val starWords = setOf("star", "stars")
    private val moreWords = setOf("more", "better", "up", "above")
    private const val STAR_CHARS = "★*+"
    private val RATINGS = 1..CullingTags.MAX_RATING
    private const val RATED_STARS_WORDS = 3
    private const val MORE_OFFSET = 3

    /**
     * The chips [query] stands for: dates, media kinds, favourites, people, places, tags, albums, and last the words
     * that are left as one free-text chip. [SearchVocabulary.keywords] add the words of the user's language for
     * favourites and videos; those for still photos only join the others, as "photos" does.
     */
    fun interpret(query: String, vocabulary: SearchVocabulary, context: DatePhrases.Context): List<SearchFilter> {
        val original = tokens(query)
        val words = original.map(SearchText::fold)
        val names = NameIndex(vocabulary)
        val local = vocabulary.keywords.associate { (word, chip) -> SearchText.fold(word) to chip }
        val filters = mutableListOf<SearchFilter>()
        val leftover = mutableListOf<String>()
        fun add(filter: SearchFilter) {
            if (filter is SearchFilter.Rating) filters.removeAll { it is SearchFilter.Rating }
            if (filters.none { it.key == filter.key }) filters += filter
        }
        var index = 0
        while (index < words.size) {
            val read = read(words, index, words.getOrNull(index - 1), names, local, context)
            if (read == null) {
                leftover += original[index]
                index++
            } else {
                read.first?.let(::add)
                index += read.second
            }
        }
        if (leftover.isNotEmpty()) filters += SearchFilter.Text(leftover.joinToString(" "))
        return filters
    }

    /**
     * Whether the words say more than one name (iOS: the row of understood chips above the suggestions, and the
     * palette's first entry): two chips that are not words, or one with words left over. A single name keeps the
     * usual suggestions.
     */
    fun saysMore(filters: List<SearchFilter>): Boolean {
        val structured = filters.count { it.structured }
        return structured >= 2 || (structured == 1 && filters.any { it is SearchFilter.Text })
    }

    /** The chip at [index] (null for a filler) and how many words it took; null when the word is not understood. */
    @Suppress("ReturnCount") // one return per kind of word, in the order they win
    private fun read(
        words: List<String>,
        index: Int,
        previous: String?,
        names: NameIndex,
        local: Map<String, SearchFilter>,
        context: DatePhrases.Context,
    ): Pair<SearchFilter?, Int>? {
        val word = words[index]
        // "album Summer": the album, not the season.
        if (word in albumWords) {
            names.match(words, index + 1, word)?.takeIf { it.first is SearchFilter.Album }?.let {
                return it.first to 1 + it.second
            }
        }
        val name = names.match(words, index, previous)
        val date = DatePhrases.match(words, index, context)
        if (name != null && (date == null || wins(name.first, name.second, date, previous))) return name
        if (date != null) return date.filter to date.length
        rating(words, index)?.let { (stars, length) -> return SearchFilter.Rating(stars) to length }
        media(words, index, local)?.let { return it }
        if (word in fillers || word.isEmpty() || local[word] == SearchFilter.Photos) return null to 1
        return null
    }

    private fun media(words: List<String>, index: Int, local: Map<String, SearchFilter>): Pair<SearchFilter, Int>? {
        val word = words[index]
        val next = words.getOrNull(index + 1)
        return when {
            word in favoriteWords || local[word] == SearchFilter.Favorites -> SearchFilter.Favorites to 1
            word in videoWords || local[word] == SearchFilter.Videos -> SearchFilter.Videos to 1
            word in stillWords -> SearchFilter.Photos to if (next in photoWords) 2 else 1
            word == "only" && next in photoWords -> SearchFilter.Photos to 2
            word in photoWords && next == "only" -> SearchFilter.Photos to 2
            word == "no" && next in videoWords -> SearchFilter.Photos to 2
            else -> null
        }
    }

    /**
     * A rating at [index] and how many words it took (as iOS `NaturalSearch.rating`): "5 stars", "5-star", "five star",
     * "4+ stars", "★★★", "rated 3", "3 stars or more", "at least 4 stars".
     */
    @Suppress("ReturnCount", "CyclomaticComplexMethod") // the phrasings of iOS, in its order
    fun rating(words: List<String>, index: Int): Pair<Int, Int>? {
        val word = words[index]
        if (word.isNotEmpty() && word.all { it in STAR_CHARS } && word.any { it != '+' }) {
            val stars = word.count { it != '+' }
            return if (stars in RATINGS) stars to 1 else null
        }
        if (word == "rated") {
            val stars = words.getOrNull(index + 1)?.let(DatePhrases::number)?.takeIf { it in RATINGS } ?: return null
            return stars to if (words.getOrNull(index + 2) in starWords) RATED_STARS_WORDS else 2
        }
        var start = index
        var length = 0
        if (word == "at" && words.getOrNull(index + 1) == "least" && index + 2 < words.size) {
            start = index + 2
            length = 2
        }
        val first = words.getOrNull(start) ?: return null
        val compact = first.replace("-stars", "").replace("-star", "")
        val digits = compact.removeSuffix("+")
        val stars = DatePhrases.number(digits)?.takeIf { it in RATINGS && digits != "a" && digits != "an" }
            ?: return null
        if (first.endsWith("-star") || first.endsWith("-stars")) return stars to length + 1
        if (words.getOrNull(start + 1) !in starWords + "★") return null
        length += 2
        // "3 stars or more", "3 stars or better", "3 stars and up".
        if (words.getOrNull(start + 2) in setOf("or", "and") && words.getOrNull(start + MORE_OFFSET) in moreWords) {
            length += 2
        }
        return stars to length
    }

    /**
     * Whether a name wins over a date at the same word: an album next to the word "album", a person after "with"
     * ("with Jan", not January), a place after "in", or a name that is longer.
     */
    private fun wins(filter: SearchFilter, length: Int, date: DatePhrases.Match, previous: String?): Boolean = when {
        length > date.length -> true
        filter is SearchFilter.Album -> true
        filter is SearchFilter.Person -> previous in personPrepositions
        filter is SearchFilter.Place -> previous in placePrepositions
        else -> false
    }

    /** The words as typed, without the punctuation around them; typographic apostrophes become plain ones. */
    fun tokens(query: String): List<String> = query.replace('’', '\'')
        .split(Regex("[\\s,;?!]+"))
        .map { it.trim('"', '“', '”', '(', ')', '[', ']', '.', ':') }
        .filter { it.isNotEmpty() }

    /** The words of a name, folded and without punctuation ("São Paulo" → sao, paulo). */
    fun words(name: String): List<String> =
        SearchText.fold(name).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    /** "anna's" → "anna". */
    private fun withoutPossessive(word: String): String = when {
        word.endsWith("'s") -> word.dropLast(2)
        word.endsWith("s'") -> word.dropLast(1)
        else -> word
    }

    /** The names the library knows, by their first word. */
    private class NameIndex(vocabulary: SearchVocabulary) {
        private enum class Kind { PERSON, PLACE, TAG, ALBUM, CAMERA }

        private class Entry(val words: List<String>, val filter: SearchFilter, val kind: Kind)

        private val byFirstWord = mutableMapOf<String, MutableList<Entry>>()

        init {
            val firstNames = mutableMapOf<String, MutableList<SearchFilter.Person>>()
            for (person in vocabulary.people) {
                insert(person.name, person, Kind.PERSON)
                val words = words(person.name)
                if (words.size > 1) firstNames.getOrPut(words.first()) { mutableListOf() } += person
            }
            // A first name stands for the person when only one person has it.
            for ((first, people) in firstNames) {
                val taken = byFirstWord[first]?.any { it.words.size == 1 } == true
                if (people.size == 1 && !taken) {
                    byFirstWord.getOrPut(first) { mutableListOf() } +=
                        Entry(listOf(first), people.single(), Kind.PERSON)
                }
            }
            vocabulary.places.forEach { insert(it, SearchFilter.Place(it), Kind.PLACE) }
            vocabulary.tags.forEach { insert(it.name, it, Kind.TAG) }
            vocabulary.albums.forEach { insert(it.title, it, Kind.ALBUM) }
            // A camera also by its model alone ("x100v", "eos r5"), when no other camera has that model name.
            val models = mutableMapOf<List<String>, MutableList<String>>()
            for (camera in vocabulary.cameras) {
                insert(camera, SearchFilter.Camera(camera), Kind.CAMERA)
                val words = words(camera)
                if (words.size > 1) models.getOrPut(words.drop(1)) { mutableListOf() } += camera
            }
            for ((words, cameras) in models) {
                if (cameras.size == 1) {
                    byFirstWord.getOrPut(words.first()) { mutableListOf() } +=
                        Entry(words, SearchFilter.Camera(cameras.single()), Kind.CAMERA)
                }
            }
            vocabulary.lenses.forEach { insert(it, SearchFilter.Lens(it), Kind.CAMERA) }
        }

        private fun insert(name: String, filter: SearchFilter, kind: Kind) {
            val words = words(name)
            val first = words.firstOrNull() ?: return
            byFirstWord.getOrPut(first) { mutableListOf() } += Entry(words, filter, kind)
        }

        /** The longest known name at [index]; albums only right after or before the word "album". */
        @Suppress("CyclomaticComplexMethod") // the iOS rules for which kind of name wins, kept together
        fun match(typed: List<String>, index: Int, previous: String?): Pair<SearchFilter, Int>? {
            if (index !in typed.indices) return null
            val words = typed.drop(index).map { words(withoutPossessive(it)).joinToString(" ") }
            val first = words.first().substringBefore(' ').takeIf { it.isNotEmpty() } ?: return null
            val afterAlbum = previous in albumWords
            val candidates = byFirstWord[first].orEmpty().filter { entry ->
                entry.words.size <= words.size &&
                    (
                        entry.kind != Kind.ALBUM || afterAlbum || typed.getOrNull(
                            index + entry.words.size,
                        ) in albumWords
                        ) &&
                    words.take(entry.words.size).flatMap { it.split(' ') } == entry.words
            }
            val longest = candidates.maxOfOrNull { it.words.size } ?: return null
            val beforeAlbum = typed.getOrNull(index + longest) in albumWords
            fun rank(entry: Entry): Int = when (entry.kind) {
                Kind.ALBUM -> -1
                Kind.PERSON -> if (previous in personPrepositions) 0 else 1
                Kind.PLACE -> if (previous in placePrepositions) 0 else 2
                Kind.TAG -> THIRD
                Kind.CAMERA -> FOURTH
            }
            val chosen = candidates.filter { it.words.size == longest }.minBy(::rank)
            // "summer album": the word "album" goes with it.
            val length = if (chosen.kind == Kind.ALBUM && beforeAlbum) longest + 1 else longest
            return chosen.filter to length
        }

        private companion object {
            const val THIRD = 3
            const val FOURTH = 4
        }
    }
}
