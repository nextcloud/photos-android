/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A 2D affine transform of pixel coordinates (origin top left, y down): `x' = a·x + b·y + c`, `y' = d·x + e·y + f`.
 * The values are in the order of `android.graphics.Matrix.setValues` without the last row.
 */
data class Affine(
    val a: Double = 1.0,
    val b: Double = 0.0,
    val c: Double = 0.0,
    val d: Double = 0.0,
    val e: Double = 1.0,
    val f: Double = 0.0,
) {
    /** This transform, then [next]. */
    fun then(next: Affine) = Affine(
        a = next.a * a + next.b * d,
        b = next.a * b + next.b * e,
        c = next.a * c + next.b * f + next.c,
        d = next.d * a + next.e * d,
        e = next.d * b + next.e * e,
        f = next.d * c + next.e * f + next.f,
    )

    fun mapX(x: Double, y: Double) = a * x + b * y + c
    fun mapY(x: Double, y: Double) = d * x + e * y + f

    /** The transform back (the plans of [EditGeometry] can always be inverted). */
    fun inverted(): Affine {
        val det = a * e - b * d
        return Affine(
            a = e / det,
            b = -b / det,
            c = (b * f - e * c) / det,
            d = -d / det,
            e = a / det,
            f = (d * c - a * f) / det,
        )
    }

    companion object {
        fun translate(x: Double, y: Double) = Affine(c = x, f = y)

        /** Turns by [radians] clockwise as seen (y points down). */
        fun rotate(radians: Double) = Affine(a = cos(radians), b = -sin(radians), d = sin(radians), e = cos(radians))
    }
}

/**
 * Where the pixels of a picture go when its recipe's geometry is applied: the size of the result and the transform
 * from the picture's pixels to the result's.
 */
data class GeometryPlan(val width: Int, val height: Int, val transform: Affine)

/**
 * The geometry of a recipe (docs/EDIT-FORMAT.md §4.8, as iOS `PhotoEditor.applyGeometry`): straighten (and cut the
 * largest centred rectangle of the picture's aspect), quarter turns clockwise, mirror, crop.
 */
object EditGeometry {
    private const val DEGREES = 180.0
    private const val QUARTER = Math.PI / 2

    /** Scale of width and height that keeps the picture filled after turning it by [degrees] (EDIT-FORMAT §4.8). */
    fun straightenScale(degrees: Double, width: Double, height: Double): Double {
        if (degrees == 0.0 || width <= 0 || height <= 0) return 1.0
        val angle = Math.toRadians(degrees)
        return 1 / (abs(cos(angle)) + abs(sin(angle)) * max(width, height) / min(width, height))
    }

    /** The size of the picture after straighten, turns and mirror (what the crop's fractions refer to). */
    fun uncroppedSize(width: Int, height: Int, edits: PhotoEdits): Pair<Double, Double> {
        val scale = straightenScale(edits.straighten, width.toDouble(), height.toDouble())
        val w = width * scale
        val h = height * scale
        return if (edits.rotation % 2 == 1) h to w else w to h
    }

    /**
     * The area [edits] keep of a picture of [width] × [height] (after straighten, turns and mirror): their own crop,
     * else the preset's area in the middle; null for all of it (as iOS `PhotoEditor.cropArea`).
     */
    fun cropArea(edits: PhotoEdits, width: Double, height: Double): CropRect? {
        edits.crop?.let { return it.takeUnless(CropRect::isFull) }
        if (edits.aspect == CropAspect.ORIGINAL) return null
        val aspect = edits.aspect.pixelAspect(width, height) ?: return null
        return CropRect.centered(aspect, width, height).takeUnless(CropRect::isFull)
    }

    /** The plan for a picture of [width] × [height]; without [crop] everything but the crop (the crop tool's view). */
    fun plan(width: Int, height: Int, edits: PhotoEdits, crop: Boolean = true): GeometryPlan {
        // 1. Straighten around the centre (positive: counterclockwise as seen) and cut the centred rectangle.
        val scale = straightenScale(edits.straighten, width.toDouble(), height.toDouble())
        val w1 = width * scale
        val h1 = height * scale
        var transform = Affine.translate(-width / 2.0, -height / 2.0)
            .then(Affine.rotate(-edits.straighten * Math.PI / DEGREES))
            .then(Affine.translate(w1 / 2, h1 / 2))
        // 2. Quarter turns clockwise.
        val turns = ((edits.rotation % PhotoEdits.QUARTER_TURNS) + PhotoEdits.QUARTER_TURNS) % PhotoEdits.QUARTER_TURNS
        val odd = turns % 2 == 1
        val w2 = if (odd) h1 else w1
        val h2 = if (odd) w1 else h1
        if (turns != 0) {
            transform = transform.then(Affine.translate(-w1 / 2, -h1 / 2))
                .then(Affine.rotate(turns * QUARTER))
                .then(Affine.translate(w2 / 2, h2 / 2))
        }
        // 3. Mirror left to right, as the picture is shown.
        if (edits.flipped) transform = transform.then(Affine(a = -1.0, c = w2))
        // 4. Crop, on whole pixels (as iOS `CropRect.rect(in:)`).
        val area = if (crop) cropArea(edits, w2, h2) else null
        if (area == null) return GeometryPlan(max(1, w2.roundToInt()), max(1, h2.roundToInt()), transform)
        val left = (area.x * w2).roundToInt()
        val right = (area.maxX * w2).roundToInt()
        val top = (area.y * h2).roundToInt()
        val bottom = (area.maxY * h2).roundToInt()
        return GeometryPlan(
            width = max(1, right - left),
            height = max(1, bottom - top),
            transform = transform.then(Affine.translate(-left.toDouble(), -top.toDouble())),
        )
    }

    /** The size of the edited picture of a photo of [width] × [height]. */
    fun outputSize(width: Int, height: Int, edits: PhotoEdits): Pair<Int, Int> =
        plan(width, height, edits).let { it.width to it.height }
}
