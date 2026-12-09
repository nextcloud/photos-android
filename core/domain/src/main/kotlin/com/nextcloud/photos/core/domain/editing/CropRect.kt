/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

import kotlin.math.abs

/**
 * A free-form crop (SPEC §7.16, as iOS `CropRect`) as fractions of the picture the user sees in the editor —
 * straightened, turned and mirrored — with the origin at the top left. Fractions and not pixels: the editor works on
 * a preview and every size of the photo renders the same area.
 */
data class CropRect(val x: Double, val y: Double, val width: Double, val height: Double) {
    val maxX: Double get() = x + width
    val maxY: Double get() = y + height

    /** Nothing is cut off (within rounding). */
    val isFull: Boolean
        get() = abs(x) < EPSILON && abs(y) < EPSILON && abs(width - 1) < EPSILON && abs(height - 1) < EPSILON

    /** Width over height in pixels on a picture of [pictureWidth] × [pictureHeight]. */
    fun pixelAspect(pictureWidth: Double, pictureHeight: Double): Double =
        if (height <= 0 || pictureHeight <= 0) 1.0 else width * pictureWidth / (height * pictureHeight)

    /** The same area after the picture is turned a quarter to the right. */
    fun rotatedClockwise() = CropRect(x = 1 - maxY, y = x, width = height, height = width)

    /** The same area after the picture is turned a quarter to the left. */
    fun rotatedCounterclockwise() = CropRect(x = y, y = 1 - maxX, width = height, height = width)

    /** The same area after the picture is mirrored left to right. */
    fun flippedHorizontally() = copy(x = 1 - maxX)

    /** What the user drags: a corner, an edge or the whole area. */
    enum class Handle {
        TOP_LEFT,
        TOP,
        TOP_RIGHT,
        RIGHT,
        BOTTOM_RIGHT,
        BOTTOM,
        BOTTOM_LEFT,
        LEFT,
        MOVE,
        ;

        internal val movesLeft get() = this == TOP_LEFT || this == LEFT || this == BOTTOM_LEFT
        internal val movesRight get() = this == TOP_RIGHT || this == RIGHT || this == BOTTOM_RIGHT
        internal val movesTop get() = this == TOP_LEFT || this == TOP || this == TOP_RIGHT
        internal val movesBottom get() = this == BOTTOM_LEFT || this == BOTTOM || this == BOTTOM_RIGHT
    }

    /**
     * The area after [handle] was dragged by [dx], [dy] (fractions of the picture's width and height), as iOS
     * `CropRect.dragged`: never off the picture, never smaller than [MINIMUM_SIDE]; with [lockedAspect] (pixel width
     * over height) resizing keeps that aspect on a picture of [pictureWidth] × [pictureHeight].
     */
    @Suppress("ComplexCondition")
    fun dragged(
        handle: Handle,
        dx: Double,
        dy: Double,
        lockedAspect: Double? = null,
        pictureWidth: Double = 1.0,
        pictureHeight: Double = 1.0,
    ): CropRect {
        if (handle == Handle.MOVE) {
            return copy(x = (x + dx).coerceIn(0.0, 1 - width), y = (y + dy).coerceIn(0.0, 1 - height))
        }
        if (lockedAspect != null && lockedAspect > 0 && pictureWidth > 0 && pictureHeight > 0) {
            return resized(handle, dx, dy, ratio = pictureWidth / pictureHeight / lockedAspect)
        }
        var left = x
        var right = maxX
        var top = y
        var bottom = maxY
        if (handle.movesLeft) left = (left + dx).coerceAtLeast(0.0).coerceAtMost(right - MINIMUM_SIDE)
        if (handle.movesRight) right = (right + dx).coerceAtMost(1.0).coerceAtLeast(left + MINIMUM_SIDE)
        if (handle.movesTop) top = (top + dy).coerceAtLeast(0.0).coerceAtMost(bottom - MINIMUM_SIDE)
        if (handle.movesBottom) bottom = (bottom + dy).coerceAtMost(1.0).coerceAtLeast(top + MINIMUM_SIDE)
        return CropRect(left, top, right - left, bottom - top)
    }

    /**
     * Resizing with a fixed aspect: [ratio] is height over width in fractions. A corner keeps the opposite corner in
     * place; an edge keeps the opposite edge and the middle of the other direction (as iOS).
     */
    @Suppress("CyclomaticComplexMethod") // a port of iOS `CropRect.resized`, kept alike to compare
    private fun resized(handle: Handle, dx: Double, dy: Double, ratio: Double): CropRect {
        val minimum = maxOf(MINIMUM_SIDE, MINIMUM_SIDE / ratio)
        val horizontal = handle.movesLeft || handle.movesRight
        val vertical = handle.movesTop || handle.movesBottom
        val fromX = if (handle.movesLeft) width - dx else width + dx
        val fromY = (if (handle.movesTop) height - dy else height + dy) / ratio
        var newWidth = when {
            horizontal && vertical -> if (abs(fromX - width) >= abs(fromY - width)) fromX else fromY
            horizontal -> fromX
            else -> fromY
        }
        val centerX = x + width / 2
        val centerY = y + height / 2
        val maxWidth = when {
            handle.movesLeft -> maxX
            handle.movesRight -> 1 - x
            else -> 2 * minOf(centerX, 1 - centerX)
        }
        val maxHeight = when {
            handle.movesTop -> maxY
            handle.movesBottom -> 1 - y
            else -> 2 * minOf(centerY, 1 - centerY)
        }
        newWidth = minOf(newWidth, maxWidth, maxHeight / ratio)
        newWidth = maxOf(newWidth, minOf(minimum, maxWidth, maxHeight / ratio))
        val newHeight = newWidth * ratio
        val newX = when {
            handle.movesLeft -> maxX - newWidth
            handle.movesRight -> x
            else -> centerX - newWidth / 2
        }
        val newY = when {
            handle.movesTop -> maxY - newHeight
            handle.movesBottom -> y
            else -> centerY - newHeight / 2
        }
        return CropRect(newX, newY, newWidth, newHeight)
    }

    companion object {
        val FULL = CropRect(0.0, 0.0, 1.0, 1.0)

        /** The smallest side, as a fraction of the picture's side (as iOS). */
        const val MINIMUM_SIDE = 0.05
        private const val EPSILON = 1e-6

        /** The largest area with [aspect] (pixel width over height) in the middle of a picture of that size. */
        fun centered(aspect: Double, pictureWidth: Double, pictureHeight: Double): CropRect {
            if (aspect <= 0 || pictureWidth <= 0 || pictureHeight <= 0) return FULL
            val pictureAspect = pictureWidth / pictureHeight
            return if (pictureAspect > aspect) {
                val width = aspect / pictureAspect
                CropRect((1 - width) / 2, 0.0, width, 1.0)
            } else {
                val height = pictureAspect / aspect
                CropRect(0.0, (1 - height) / 2, 1.0, height)
            }
        }

        /**
         * A crop from a file, kept inside the picture and never smaller than the crop tool allows (as iOS
         * `EditRecipe.sanitized`); null for a broken one or the whole picture.
         */
        fun sanitized(crop: CropRect): CropRect? {
            if (!listOf(crop.x, crop.y, crop.width, crop.height).all(Double::isFinite)) return null
            val width = crop.width.coerceIn(MINIMUM_SIDE, 1.0)
            val height = crop.height.coerceIn(MINIMUM_SIDE, 1.0)
            val result = CropRect(
                x = crop.x.coerceAtMost(1 - width).coerceAtLeast(0.0),
                y = crop.y.coerceAtMost(1 - height).coerceAtLeast(0.0),
                width = width,
                height = height,
            )
            return result.takeUnless { it.isFull }
        }
    }
}
