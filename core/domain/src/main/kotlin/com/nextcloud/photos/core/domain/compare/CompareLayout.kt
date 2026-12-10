/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.compare

/** A width and height (pixels, dp or px, as the caller uses them). */
data class Extent(val width: Double, val height: Double) {
    val isPositive: Boolean get() = width > 0 && height > 0
}

/** A point as fractions of a picture's width and height; (0.5, 0.5) is its middle. */
data class Fraction(val x: Double, val y: Double) {
    companion object {
        val CENTER = Fraction(HALF, HALF)
    }
}

private const val HALF = 0.5

/**
 * Where the photos of the compare view go, and the synchronised zoom they share (SPEC §7.8 compare, as iOS
 * `CompareLayout`, iOS SPEC §15.2).
 */
object CompareLayout {
    /** 2-up and 4-up, as in Lightroom's Survey view: more would make each photo too small to judge. */
    const val MAX_PHOTOS = 4
    const val MIN_PHOTOS = 2

    /**
     * Columns and rows for [count] photos in an area of this shape: two side by side in a wide area, one above the
     * other in a tall one; three and four in a 2 × 2 grid.
     */
    fun grid(count: Int, size: Extent): Pair<Int, Int> = when {
        count <= 1 -> 1 to 1
        count == 2 -> if (size.width >= size.height) 2 to 1 else 1 to 2
        else -> 2 to 2
    }

    /** The scale at which a picture of [pixels] fills [area] (area units per pixel), keeping its shape. */
    fun fitScale(pixels: Extent, area: Extent): Double {
        if (!pixels.isPositive || !area.isPositive) return 1.0
        return minOf(area.width / pixels.width, area.height / pixels.height)
    }

    /**
     * The zoom (relative to "fit") that shows one pixel of the photo on one pixel of the screen: 100 %. [area] is in
     * dp, [density] screen pixels per dp. Never below fitting.
     */
    fun actualPixelsZoom(pixels: Extent, area: Extent, density: Double): Double =
        maxOf(1.0, 1 / (density * fitScale(pixels, area)))

    /** The centre kept inside the picture, so no zoomed picture is panned off its pane. */
    fun clampedCenter(center: Fraction, shown: Extent, area: Extent): Fraction {
        fun clamp(value: Double, shownLength: Double, areaLength: Double): Double {
            if (shownLength <= areaLength || shownLength <= 0) return HALF
            val half = areaLength / 2 / shownLength
            return value.coerceIn(half, 1 - half)
        }
        return Fraction(clamp(center.x, shown.width, area.width), clamp(center.y, shown.height, area.height))
    }

    /**
     * Pixels the photo must have for this zoom to be sharp on screen; a smaller preview is replaced by the original.
     */
    fun pixelsNeeded(zoom: Double, fitScale: Double, pixels: Extent, density: Double): Double =
        maxOf(pixels.width, pixels.height) * fitScale * zoom * density

    /** Where focus goes from [focused] with an arrow key in a grid of [columns] (−1/+1 sideways, ∓columns up/down). */
    fun move(focused: Int, count: Int, columns: Int, dx: Int, dy: Int): Int {
        val target = focused + dx + dy * columns
        return when {
            dy != 0 -> if (target in 0 until count) target else focused
            else -> target.coerceIn(0, count - 1)
        }
    }
}

/** Zoom and pan shared by all photos of the compare view: zoom into one and all follow, to check focus side by side. */
data class CompareZoom(val zoom: Double = 1.0, val center: Fraction = Fraction.CENTER) {
    val isZoomed: Boolean get() = zoom > ZOOMED

    /** This zoom, kept between fitting and [MAXIMUM]; back at fit the photos are centred again. */
    fun zoomedTo(value: Double): CompareZoom {
        val zoom = value.coerceIn(1.0, MAXIMUM)
        return if (zoom > ZOOMED) copy(zoom = zoom) else CompareZoom()
    }

    companion object {
        const val MAXIMUM = 16.0

        /** Z or a double tap zooms to at least this. */
        const val MIN_ACTUAL = 2.0
        private const val ZOOMED = 1.001
    }
}
