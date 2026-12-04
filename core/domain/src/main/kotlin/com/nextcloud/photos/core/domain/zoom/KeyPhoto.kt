/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.zoom

import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TimelineEntry

/**
 * Which photo stands for a year, a month or a day in the Library's zoom levels, and which few photos a day shows
 * (SPEC §6.4, as iOS §15.5 `KeyPhoto`): favourites first, then what is known without looking at the picture. iOS also
 * uses Vision's aesthetics score and "utility" pictures; there is no such score here yet.
 */
object KeyPhoto {

    /** What the choice looks at; cheap to collect for 100 000 photos. */
    data class Traits(
        val isFavorite: Boolean,
        val isVideo: Boolean = false,
        val hasPreview: Boolean = true,
        /** Width / height; 1 when unknown. */
        val aspectRatio: Double = 1.0,
        /** A PNG: more often a screenshot or a graphic than a photo. */
        val isPng: Boolean = false,
        /** The server made a BlurHash: its preview is known to exist. */
        val hasBlurHash: Boolean = true,
    )

    fun traits(entry: TimelineEntry): Traits {
        val width = entry.width
        val height = entry.height
        return Traits(
            isFavorite = entry.favorite,
            isVideo = entry.kind == MediaKind.VIDEO,
            hasPreview = entry.hasPreview,
            aspectRatio = if (width != null && height != null && height > 0) width.toDouble() / height else 1.0,
            isPng = entry.mimeType.equals(PNG, ignoreCase = true),
            hasBlurHash = entry.blurHash != null,
        )
    }

    /** Higher is a better key photo. */
    fun score(traits: Traits): Float {
        var score = 0f
        // Nothing to show is never the key photo while there is something else.
        if (!traits.hasPreview) score -= NO_PREVIEW
        if (traits.isFavorite) score += FAVORITE
        if (!traits.hasBlurHash) score -= NO_BLUR_HASH
        if (traits.isVideo) score -= VIDEO
        if (traits.isPng) score -= PNG_PENALTY
        // Panoramas and phone-screen shapes look poor in a card.
        val ratio = traits.aspectRatio.takeIf { it.isFinite() && it > 0 } ?: 1.0
        if (ratio > WIDEST || ratio < NARROWEST) score -= ODD_SHAPE
        return score
    }

    fun score(entry: TimelineEntry): Float = score(traits(entry))

    /** The index of the best-scored item in [range]; ties go to the first (the newest). */
    fun best(range: IntRange, scores: FloatArray): Int? {
        var best: Int? = null
        var bestScore = Float.NEGATIVE_INFINITY
        for (index in range) {
            if (index !in scores.indices) continue
            if (scores[index] > bestScore) {
                best = index
                bestScore = scores[index]
            }
        }
        return best
    }

    /** Up to [count] best-scored items of [range], in their order in the range (newest first), the key photo first. */
    fun highlights(range: IntRange, scores: FloatArray, count: Int): List<Int> {
        if (count <= 0 || range.isEmpty()) return emptyList()
        val clamped = maxOf(range.first, 0)..minOf(range.last, scores.lastIndex)
        if (clamped.isEmpty()) return emptyList()
        // Stable sort: equal scores keep their order, so ties go to the newest as in [best].
        val kept = clamped.sortedByDescending { scores[it] }.take(count)
        val key = kept.first()
        return listOf(key) + kept.drop(1).sorted()
    }

    private const val PNG = "image/png"
    private const val NO_PREVIEW = 10f
    private const val FAVORITE = 2f
    private const val NO_BLUR_HASH = 0.5f
    private const val VIDEO = 0.3f
    private const val PNG_PENALTY = 0.4f
    private const val ODD_SHAPE = 0.3f
    private const val WIDEST = 2.2
    private const val NARROWEST = 0.5
}
