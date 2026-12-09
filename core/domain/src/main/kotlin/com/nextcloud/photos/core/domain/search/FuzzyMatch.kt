/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.search

import kotlin.math.abs

/**
 * Forgiving matching of typed words against names, for the command palette (as iOS `FuzzyMatch`, iOS SPEC §16.2): "lis"
 * finds "Lisbon", "lsbn" and "lisbn" too, "sum 19" finds "Summer 2019". Case and diacritics are ignored.
 *
 * Every typed word must match one word of the name or of its keywords: 1.0 the whole word, 0.9 the start of a word,
 * 0.75 the start of the name across its words ("newal" for "New album"), 0.6 inside a word, 0.45 one typo in a word of
 * at least four letters, 0.3 the letters in order with gaps ("lsbn"), less the more scattered they are. Keywords count
 * three quarters. The score is the mean of the words' scores, with small bonuses for the name's word order and for
 * typing the whole name, and a little less for names with more other words; null when a word matches nothing.
 */
object FuzzyMatch {
    private const val WHOLE = 1.0
    private const val PREFIX = 0.9
    private const val NAME_START = 0.75
    private const val INSIDE = 0.6
    private const val TYPO = 0.45
    private const val LETTERS = 0.3
    private const val KEYWORD = 0.75
    private const val ORDER_BONUS = 0.05
    private const val EXACT_BONUS = 0.05
    private const val EXTRA_WORD = 0.01
    private const val MAX_EXTRA_WORDS = 4
    private const val MIN_INSIDE = 2
    private const val MIN_LETTERS = 3
    private const val MIN_TYPO = 4

    /** The words of a text: letters and digits, folded. "Women's Day" → women, s, day. */
    fun words(text: String): List<String> = NaturalSearch.words(text)

    /** The score of [query] for a name with keywords (0…1.1), null when it does not match. */
    fun score(query: String, name: String, keywords: List<String> = emptyList()): Double? =
        score(words(query), name, keywords)

    /** As [score] for words that are already folded. */
    fun score(typed: List<String>, name: String, keywords: List<String> = emptyList()): Double? {
        if (typed.isEmpty()) return null
        val nameWords = words(name)
        val keywordWords = keywords.flatMap(::words)
        val joined = nameWords.joinToString("")
        var total = 0.0
        val positions = mutableListOf<Int>()
        for (word in typed) {
            var best = 0.0
            var position = -1
            nameWords.forEachIndexed { index, candidate ->
                val value = wordScore(word, candidate)
                if (value > best) {
                    best = value
                    position = index
                }
            }
            val startsName = nameWords.size > 1 && word.length >= MIN_LETTERS && joined.startsWith(word)
            if (best < NAME_START && startsName) {
                best = NAME_START
                position = 0
            }
            for (candidate in keywordWords) best = maxOf(best, wordScore(word, candidate) * KEYWORD)
            if (best <= 0) return null
            total += best
            positions += position
        }
        var result = total / typed.size
        val known = positions.filter { it >= 0 }
        if (known.size > 1 && known == known.sorted()) result += ORDER_BONUS
        if (typed == nameWords) result += EXACT_BONUS
        result -= EXTRA_WORD * (nameWords.size - typed.size).coerceIn(0, MAX_EXTRA_WORDS)
        return result
    }

    /** How well one typed word matches one word of a name. */
    fun wordScore(typed: String, word: String): Double {
        val spread = if (typed.length >= MIN_LETTERS) spread(typed, word) else null
        return when {
            typed == word -> WHOLE
            word.startsWith(typed) -> PREFIX
            typed.length >= MIN_INSIDE && word.contains(typed) -> INSIDE
            typed.length >= MIN_TYPO && oneEditApart(typed, word) -> TYPO
            spread != null -> LETTERS * typed.length / spread
            else -> 0.0
        }
    }

    /** One letter missing, added or changed, or two neighbours swapped; also against the start of a longer word. */
    @Suppress("CyclomaticComplexMethod") // iOS `isOneEditApart`, kept as one walk over both words
    fun oneEditApart(a: String, b: String): Boolean {
        if (abs(a.length - b.length) > 1) {
            if (b.length <= a.length) return false
            return oneEditApart(a, b.take(a.length)) || oneEditApart(a, b.take(a.length + 1))
        }
        var i = 0
        var j = 0
        var edits = 0
        while (i < a.length && j < b.length) {
            if (a[i] == b[j]) {
                i++
                j++
                continue
            }
            edits++
            if (edits > 1) return false
            when {
                a.length > b.length -> i++

                a.length < b.length -> j++

                i + 1 < a.length && j + 1 < b.length && a[i] == b[j + 1] && a[i + 1] == b[j] -> {
                    i += 2
                    j += 2
                }

                else -> {
                    i++
                    j++
                }
            }
        }
        edits += (a.length - i) + (b.length - j)
        return edits <= 1
    }

    /** The shortest stretch of [word] from its first letter with the letters of [typed] in order, or null. */
    private fun spread(typed: String, word: String): Int? {
        if (word.isEmpty() || typed.first() != word.first()) return null
        var index = 0
        var last = 0
        for (character in typed) {
            while (index < word.length && word[index] != character) index++
            if (index >= word.length) return null
            last = index
            index++
        }
        return last + 1
    }
}
