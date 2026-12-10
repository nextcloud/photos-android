/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.films

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * A window onto a picture in the picture's own coordinates: 0…1 across and down, origin at the top left. It may reach
 * outside the picture (a portrait photo in a landscape film); the part outside is a blurred copy of the picture.
 */
data class FilmCrop(val x: Double, val y: Double, val width: Double, val height: Double) {
    val midX: Double get() = x + width / 2
    val midY: Double get() = y + height / 2
    val maxX: Double get() = x + width
    val maxY: Double get() = y + height

    /** The window between this one (0) and [other] (1). */
    fun interpolated(other: FilmCrop, amount: Double): FilmCrop = FilmCrop(
        x + (other.x - x) * amount,
        y + (other.y - y) * amount,
        width + (other.width - width) * amount,
        height + (other.height - height) * amount,
    )

    /** The smallest window containing both. */
    fun union(other: FilmCrop): FilmCrop {
        val left = min(x, other.x)
        val top = min(y, other.y)
        return FilmCrop(left, top, max(maxX, other.maxX) - left, max(maxY, other.maxY) - top)
    }

    /** Grown around its middle by [factor], kept inside the picture. */
    fun expanded(factor: Double): FilmCrop {
        val grownWidth = min(1.0, width * factor)
        val grownHeight = min(1.0, height * factor)
        val left = min(max(0.0, midX - grownWidth / 2), 1 - grownWidth)
        val top = min(max(0.0, midY - grownHeight / 2), 1 - grownHeight)
        return FilmCrop(left, top, grownWidth, grownHeight)
    }

    companion object {
        val FULL = FilmCrop(0.0, 0.0, 1.0, 1.0)
    }
}

/**
 * The slow camera move over a still picture of a memory film (as photos-apple `KenBurns`): it zooms in on the focus
 * (faces or the salient part), pulls back from it, or pans across to it. Pure geometry, shared by the player and the
 * video export so both show the same film.
 */
object KenBurns {
    /** A move from one window to another while the picture is on screen; [fits]: shown whole over a blurred fill. */
    data class Motion(val from: FilmCrop, val to: FilmCrop, val fits: Boolean) {
        /** The window at [progress] (0…1) of the picture's time on screen, eased at both ends. */
        fun crop(progress: Double): FilmCrop = from.interpolated(to, ease(progress.coerceIn(0.0, 1.0)))
    }

    /** Filling the frame must keep at least this share of a picture; otherwise it is shown whole. */
    const val MINIMUM_COVERAGE = 0.55

    /** How far the camera zooms in (the closer window is 1/1.15 of the wide one). */
    const val ZOOM = 1.15

    /** The zoom of a pan: just enough to have room to move. */
    const val PAN_ZOOM = 1.08

    private const val DEFAULT_VIEWPORT = 16.0 / 9
    private const val MOVES = 3
    private const val SAME_PLACE = 0.02
    private const val SQUARE_MARGIN = 1.1

    /** Smoothstep: slow at both ends. */
    @Suppress("MagicNumber")
    fun ease(value: Double): Double = value * value * (3 - 2 * value)

    /** The window that fills the frame with the picture, or ([Pair.second]) shows all of it. */
    fun base(imageAspect: Double, viewportAspect: Double): Pair<FilmCrop, Boolean> {
        val image = if (imageAspect > 0 && imageAspect.isFinite()) imageAspect else 1.0
        val viewport = if (viewportAspect > 0 && viewportAspect.isFinite()) viewportAspect else DEFAULT_VIEWPORT
        val coverWidth = if (image >= viewport) viewport / image else 1.0
        val coverHeight = if (image >= viewport) 1.0 else image / viewport
        if (coverWidth * coverHeight >= MINIMUM_COVERAGE) {
            return FilmCrop((1 - coverWidth) / 2, (1 - coverHeight) / 2, coverWidth, coverHeight) to false
        }
        val fitWidth = if (image >= viewport) 1.0 else viewport / image
        val fitHeight = if (image >= viewport) image / viewport else 1.0
        return FilmCrop((1 - fitWidth) / 2, (1 - fitHeight) / 2, fitWidth, fitHeight) to true
    }

    /**
     * The move for a picture. [focus] is the region to frame, in picture coordinates; [seed] varies the kind of move;
     * [still] (reduced motion) keeps the camera still; [closeness] is the style's zoom.
     */
    fun motion(
        imageAspect: Double,
        viewportAspect: Double,
        focus: FilmCrop?,
        seed: Int,
        still: Boolean,
        closeness: Double = ZOOM,
    ): Motion {
        val (base, fits) = base(imageAspect, viewportAspect)
        if (still) return Motion(base, base, fits)
        val target = focus?.let(::valid)
        val close = window(base, closeness, target)
        val panZoom = min(PAN_ZOOM, closeness)
        return when (abs(seed) % MOVES) {
            0 -> Motion(base, close, fits)

            1 -> Motion(close, base, fits)

            else -> {
                // A pan ends on the focus; it starts on the far side of the picture from it.
                val end = window(base, panZoom, target)
                val startCentre = FilmCrop(2 * base.midX - end.midX, 2 * base.midY - end.midY, 0.0, 0.0)
                var start = window(base, panZoom, startCentre)
                if (abs(start.midX - end.midX) < SAME_PLACE && abs(start.midY - end.midY) < SAME_PLACE) {
                    // Nothing to pan across (the focus is in the middle): drift sideways instead.
                    val side = if (seed % 2 == 0) 1.0 else -1.0
                    start = window(base, panZoom, FilmCrop(base.midX + side * base.width, base.midY, 0.0, 0.0))
                }
                Motion(start, end, fits)
            }
        }
    }

    /** A window [zoom] times closer than [base], centred on [focus] as far as [base] allows, never cutting it off. */
    fun window(base: FilmCrop, zoom: Double, focus: FilmCrop?): FilmCrop {
        var factor = zoom
        if (focus != null && focus.width > 0 && focus.height > 0) {
            factor = minOf(factor, base.width / focus.width, base.height / focus.height)
        }
        factor = max(1.0, factor)
        val width = base.width / factor
        val height = base.height / factor
        val centreX = focus?.midX ?: base.midX
        val centreY = focus?.midY ?: base.midY
        val left = min(max(base.x, centreX - width / 2), base.maxX - width)
        val top = min(max(base.y, centreY - height / 2), base.maxY - height)
        return FilmCrop(left, top, width, height)
    }

    /** A focus inside the picture, or null for an empty or nonsensical one. */
    fun valid(focus: FilmCrop): FilmCrop? {
        val left = max(0.0, focus.x)
        val top = max(0.0, focus.y)
        val right = min(1.0, focus.maxX)
        val bottom = min(1.0, focus.maxY)
        val empty = right <= left || bottom <= top
        if (empty || !left.isFinite() || !top.isFinite()) return null
        return FilmCrop(left, top, right - left, bottom - top)
    }

    /** A square window round a face, for round people pictures. */
    fun square(focus: FilmCrop, imageAspect: Double): FilmCrop {
        val aspect = if (imageAspect > 0 && imageAspect.isFinite()) imageAspect else 1.0
        val largest = min(1.0, 1 / aspect)
        val width = min(largest, max(focus.width, focus.height / aspect) * SQUARE_MARGIN)
        val height = width * aspect
        val left = min(max(0.0, focus.midX - width / 2), 1 - width)
        val top = min(max(0.0, focus.midY - height / 2), 1 - height)
        return FilmCrop(left, top, width, height)
    }
}
