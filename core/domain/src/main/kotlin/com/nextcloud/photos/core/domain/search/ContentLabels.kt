/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.search

/**
 * What the on-device recognition (SR-7, as iOS `ContentLabeler`) keeps of a picture for search: the labels the
 * classifier is confident about, as lower-case English words ("sports_car" becomes "sports car"), and the text read
 * in the picture, one line per line. Both go into the search index of the account on this device and are never
 * uploaded.
 */
object ContentLabels {
    /** A label must be this certain to be kept (ML Kit's confidence; iOS keeps labels at 90 % precision). */
    const val MINIMUM_CONFIDENCE = 0.7f

    /** As iOS `ContentLabeler.maximumLabels`. */
    const val MAXIMUM_LABELS = 10

    /** Text kept per photo: enough for signs, posters and documents, not whole pages of small print. */
    const val MAXIMUM_TEXT = 2000

    /** A recognised label with the classifier's confidence (0…1). */
    data class Label(val name: String, val confidence: Float)

    /** The most confident labels as words, without duplicates, the most confident first. */
    fun words(labels: List<Label>): List<String> = labels
        .filter { it.confidence >= MINIMUM_CONFIDENCE }
        .sortedByDescending { it.confidence }
        .map { it.name.replace('_', ' ').trim().lowercase() }
        .filter { it.isNotEmpty() }
        .distinct()
        .take(MAXIMUM_LABELS)

    /**
     * The lines of text, trimmed, with runs of white space as one space and without empty lines, cut at
     * [MAXIMUM_TEXT] characters (at a line's end when one fits).
     */
    fun text(lines: List<String>): String {
        val clean = lines.map { it.trim().replace(WHITE_SPACE, " ") }.filter { it.isNotEmpty() }
        if (clean.isEmpty()) return ""
        // The lines that fit whole, each after a line break.
        var length = -1
        val kept = clean.takeWhile { line ->
            length += line.length + 1
            length <= MAXIMUM_TEXT
        }
        return if (kept.isEmpty()) clean.first().take(MAXIMUM_TEXT) else kept.joinToString("\n")
    }

    private val WHITE_SPACE = Regex("\\s+")
}
