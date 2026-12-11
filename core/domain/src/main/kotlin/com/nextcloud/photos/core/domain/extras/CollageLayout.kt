/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.extras

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/** A rectangle of a collage: canvas points, or a picture's unit coordinates (origin top left). */
data class CollageRect(val x: Double, val y: Double, val width: Double, val height: Double) {
    val maxX: Double get() = x + width
    val maxY: Double get() = y + height
    val midX: Double get() = x + width / 2
    val midY: Double get() = y + height / 2
    val isEmpty: Boolean get() = width <= 0 || height <= 0

    fun inset(dx: Double, dy: Double) = CollageRect(x + dx, y + dy, width - 2 * dx, height - 2 * dy)

    fun intersection(other: CollageRect): CollageRect {
        val left = max(x, other.x)
        val top = max(y, other.y)
        val right = min(maxX, other.maxX)
        val bottom = min(maxY, other.maxY)
        return if (right <= left || bottom <= top) EMPTY else CollageRect(left, top, right - left, bottom - top)
    }

    /** With a positive width and height (as CoreGraphics' `standardized`). */
    fun standardized() = CollageRect(min(x, maxX), min(y, maxY), abs(width), abs(height))

    companion object {
        val UNIT = CollageRect(0.0, 0.0, 1.0, 1.0)
        val EMPTY = CollageRect(0.0, 0.0, 0.0, 0.0)
    }
}

/** The arrangements a collage or card can have (SPEC §8, as iOS §15.8.3 `CollageStyle`, with iOS's raw values). */
@Suppress("MagicNumber") // iOS's maximums
enum class CollageStyle(val raw: String, val maxPhotos: Int) {
    /** Equal cells in rows and columns. */
    GRID("grid", 12),

    /** Rows of different heights that keep each photo close to its own shape (justified rows). */
    MOSAIC("mosaic", 12),

    /** Instant-photo prints with white borders, slightly turned, as if laid on a table. */
    POLAROID("polaroid", 9),

    /** One large photo and a column or row of small ones, the title over the large one. */
    MAGAZINE("magazine", 7),
}

/** A photo of a collage: its shape and the part that must stay visible (faces, the subject). */
class CollagePhoto(val id: Long, aspect: Double, focus: CollageRect = CollageRect.UNIT) {
    /** Width / height of the picture. */
    val aspect: Double = if (aspect > 0 && aspect.isFinite()) aspect else 1.0

    /** The important part, in the picture's unit coordinates. The whole picture when unknown. */
    val focus: CollageRect = focus.standardized().intersection(CollageRect.UNIT).takeUnless { it.isEmpty }
        ?: CollageRect.UNIT
}

/** Where one photo goes on the canvas. */
data class CollageCell(
    /** Position of the photo in the list the layout was made for. */
    val index: Int,
    /** The cell (for a print: the whole print with its border), in canvas points. */
    val frame: CollageRect,
    /** Where the picture itself goes, in canvas points (inside [frame]). */
    val photoFrame: CollageRect,
    /** Rotation around the cell's centre, in degrees. */
    val rotation: Double,
    /** The part of the picture shown, in its unit coordinates; it has the shape of [photoFrame]. */
    val crop: CollageRect,
    /** Drawn as a print with a white border and a shadow. */
    val isPrint: Boolean,
)

/** The arrangement of a whole collage. */
data class CollageLayout(
    val canvasWidth: Double,
    val canvasHeight: Double,
    val cells: List<CollageCell>,
    /** Where the title goes, null without a title. */
    val titleFrame: CollageRect?,
    /** The title lies over a photo (light text on a shade) instead of on the background. */
    val titleOverPhoto: Boolean,
)

/** Lays out collages: pure geometry, ported from photos-apple `CollageLayouts` (SPEC §8, as iOS §15.8.3). */
@Suppress("MagicNumber") // the proportions are iOS's
object CollageLayouts {
    /**
     * The layout of [photos] (in this order; for [CollageStyle.MAGAZINE] the first one is the large one) on a canvas of
     * [width] × [height] points. Photos beyond the style's maximum are left out. [seed] varies the turn and offset of
     * the prints; the same seed gives the same layout.
     */
    fun layout(
        style: CollageStyle,
        photos: List<CollagePhoto>,
        width: Double,
        height: Double,
        hasTitle: Boolean,
        seed: ULong = 0u,
    ): CollageLayout {
        val shown = photos.take(style.maxPhotos)
        val side = min(width, height)
        val margin = (side * 0.04).roundHalfAway()
        val gutter = (side * 0.015).roundHalfAway()
        var area = CollageRect(0.0, 0.0, width, height).inset(margin, margin)
        var titleFrame: CollageRect? = null
        if (hasTitle && style != CollageStyle.MAGAZINE) {
            val band = (height * 0.12).roundHalfAway()
            titleFrame = CollageRect(area.x, area.maxY - band, area.width, band)
            area = area.copy(height = area.height - band - gutter)
        }
        if (shown.isEmpty() || area.width <= 0 || area.height <= 0) {
            return CollageLayout(width, height, emptyList(), titleFrame, false)
        }
        return when (style) {
            CollageStyle.GRID -> CollageLayout(width, height, grid(shown, area, gutter), titleFrame, false)

            CollageStyle.MOSAIC -> CollageLayout(width, height, mosaic(shown, area, gutter), titleFrame, false)

            CollageStyle.POLAROID -> CollageLayout(width, height, polaroid(shown, area, seed), titleFrame, false)

            CollageStyle.MAGAZINE -> {
                val cells = magazine(shown, area, gutter)
                val hero = cells.first().photoFrame
                val title = if (hasTitle) {
                    val band = min(hero.height * 0.3, height * 0.16)
                    CollageRect(hero.x, hero.maxY - band, hero.width, band)
                } else {
                    null
                }
                CollageLayout(width, height, cells, title, hasTitle)
            }
        }
    }

    /**
     * Columns and rows for [count] cells about as wide as high in [area] (a shorter last row stretches). On a tie the
     * wider top row wins: 5 photos are 3 over 2.
     */
    fun gridShape(count: Int, area: CollageRect): Pair<Int, Int> {
        var best = Triple(1, count, Double.POSITIVE_INFINITY)
        for (columns in 1..max(1, count)) {
            val rows = ceil(count.toDouble() / columns).toInt()
            val cellAspect = (area.width / columns) / (area.height / rows)
            val cost = abs(ln(cellAspect))
            if (cost <= best.third + EPSILON) best = Triple(columns, rows, cost)
        }
        return best.first to best.second
    }

    internal fun grid(photos: List<CollagePhoto>, area: CollageRect, gutter: Double): List<CollageCell> {
        val (columns, rows) = gridShape(photos.size, area)
        val height = (area.height - gutter * (rows - 1)) / rows
        val cells = mutableListOf<CollageCell>()
        for (row in 0 until rows) {
            val first = row * columns
            val inRow = min(columns, photos.size - first)
            // A shorter last row: its cells share the whole width.
            val width = (area.width - gutter * (inRow - 1)) / inRow
            for (column in 0 until inRow) {
                val frame = CollageRect(
                    area.x + column * (width + gutter),
                    area.y + row * (height + gutter),
                    width,
                    height,
                )
                cells += cell(first + column, photos[first + column], frame)
            }
        }
        return cells
    }

    /** Justified rows: the number of rows whose natural height is closest to the area's, then stretched to fill it. */
    internal fun mosaic(photos: List<CollagePhoto>, area: CollageRect, gutter: Double): List<CollageCell> {
        fun naturalHeight(row: List<Int>) = (area.width - gutter * (row.size - 1)) / row.sumOf { photos[it].aspect }
        var best: Pair<List<List<Int>>, Double>? = null
        for (count in 1..photos.size) {
            val rows = partition(photos.map { it.aspect }, count)
            val natural = rows.sumOf(::naturalHeight) + gutter * (rows.size - 1)
            val error = abs(ln(natural / area.height))
            if (best == null || error < best.second) best = rows to error
        }
        val rows = best?.first ?: listOf(photos.indices.toList())
        val heights = rows.map(::naturalHeight)
        val available = area.height - gutter * (rows.size - 1)
        val scale = available / heights.sum()
        val cells = mutableListOf<CollageCell>()
        var y = area.y
        rows.zip(heights).forEach { (row, natural) ->
            val height = natural * scale
            var x = area.x
            val widthTotal = area.width - gutter * (row.size - 1)
            val aspectTotal = row.sumOf { photos[it].aspect }
            row.forEachIndexed { position, index ->
                // The last cell takes what rounding left over, so the row ends exactly at the edge.
                val width = if (position ==
                    row.size - 1
                ) {
                    area.maxX - x
                } else {
                    widthTotal * photos[index].aspect / aspectTotal
                }
                cells += cell(index, photos[index], CollageRect(x, y, width, height))
                x += width + gutter
            }
            y += height + gutter
        }
        return cells
    }

    /** Splits a sequence of widths into [count] consecutive runs of about equal total (greedy, order kept). */
    fun partition(widths: List<Double>, count: Int): List<List<Int>> {
        val rowCount = max(1, min(count, widths.size))
        val target = widths.sum() / rowCount
        val rows = mutableListOf(mutableListOf<Int>())
        var sum = 0.0
        widths.forEachIndexed { index, width ->
            val remainingItems = widths.size - index
            val remainingRows = rowCount - rows.size
            // A new row when this one is full enough, or when every remaining row needs one of the remaining items.
            val due = sum + width / 2 > target || remainingItems <= remainingRows
            if (rows.last().isNotEmpty() && remainingRows > 0 && due) {
                rows += mutableListOf<Int>()
                sum = 0.0
            }
            rows.last() += index
            sum += width
        }
        return rows
    }

    internal fun polaroid(photos: List<CollagePhoto>, area: CollageRect, seed: ULong): List<CollageCell> {
        val (columns, rows) = gridShape(photos.size, area)
        val slotWidth = area.width / columns
        val slotHeight = area.height / rows
        // A print is a square photo with a narrow border and a wide one at the bottom.
        val printWidth = min(slotWidth * 0.94, slotHeight * 0.94 / 1.16)
        val printHeight = printWidth * 1.16
        val border = printWidth * 0.06
        val generator = SeededGenerator(seed)
        return photos.mapIndexed { index, photo ->
            val row = index / columns
            val column = index % columns
            val inRow = min(columns, photos.size - row * columns)
            // A shorter last row is centred.
            val rowOffset = (columns - inRow) * slotWidth / 2
            val centreX = area.x + rowOffset + (column + 0.5) * slotWidth + (generator.unit() - 0.5) * slotWidth * 0.06
            val centreY = area.y + (row + 0.5) * slotHeight + (generator.unit() - 0.5) * slotHeight * 0.06
            val frame = CollageRect(centreX - printWidth / 2, centreY - printHeight / 2, printWidth, printHeight)
            val photoFrame = CollageRect(
                frame.x + border,
                frame.y + border,
                printWidth - 2 * border,
                printWidth - 2 * border,
            )
            val rotation = (generator.unit() - 0.5) * 12
            CollageCell(index, frame, photoFrame, rotation, crop(photo.aspect, 1.0, photo.focus), isPrint = true)
        }
    }

    /** The first photo large (left on a wide canvas, on top on a tall one), the others in a column or row beside it. */
    internal fun magazine(photos: List<CollagePhoto>, area: CollageRect, gutter: Double): List<CollageCell> {
        if (photos.size <= 1) return listOf(cell(0, photos[0], area))
        val others = photos.indices.drop(1)
        val wide = area.width >= area.height
        val hero: CollageRect
        val rest: CollageRect
        if (wide) {
            val width = (area.width - gutter) * 0.64
            hero = CollageRect(area.x, area.y, width, area.height)
            rest = CollageRect(hero.maxX + gutter, area.y, area.maxX - hero.maxX - gutter, area.height)
        } else {
            val height = (area.height - gutter) * 0.62
            hero = CollageRect(area.x, area.y, area.width, height)
            rest = CollageRect(area.x, hero.maxY + gutter, area.width, area.maxY - hero.maxY - gutter)
        }
        val cells = mutableListOf(cell(0, photos[0], hero))
        // Up to three in one line beside the large photo; more in two lines.
        val lines = if (others.size > 3) 2 else 1
        val perLine = ceil(others.size.toDouble() / lines).toInt()
        for (line in 0 until lines) {
            val members = others.drop(line * perLine).take(perLine)
            members.forEachIndexed { position, index ->
                val frame = if (wide) {
                    val lineWidth = (rest.width - gutter * (lines - 1)) / lines
                    val height = (rest.height - gutter * (members.size - 1)) / members.size
                    CollageRect(
                        rest.x + line * (lineWidth + gutter),
                        rest.y + position * (height + gutter),
                        lineWidth,
                        height,
                    )
                } else {
                    val lineHeight = (rest.height - gutter * (lines - 1)) / lines
                    val width = (rest.width - gutter * (members.size - 1)) / members.size
                    CollageRect(
                        rest.x + position * (width + gutter),
                        rest.y + line * (lineHeight + gutter),
                        width,
                        lineHeight,
                    )
                }
                cells += cell(index, photos[index], frame)
            }
        }
        return cells
    }

    private fun cell(index: Int, photo: CollagePhoto, frame: CollageRect): CollageCell {
        val aspect = if (frame.height > 0) frame.width / frame.height else 1.0
        return CollageCell(index, frame, frame, 0.0, crop(photo.aspect, aspect, photo.focus), isPrint = false)
    }

    /**
     * The part of a picture shown in a cell of another shape: as large as possible, centred on the focus and inside the
     * picture. When the focus does not fit, its top (where faces are) is kept. Unit coordinates, origin top left.
     */
    fun crop(imageAspect: Double, cellAspect: Double, focus: CollageRect): CollageRect {
        if (imageAspect <= 0 || cellAspect <= 0) return CollageRect.UNIT
        return if (cellAspect > imageAspect) {
            // The cell is wider: full width, part of the height.
            val height = imageAspect / cellAspect
            val y = if (focus.height <= height) focus.midY - height / 2 else focus.y
            CollageRect(0.0, y.coerceIn(0.0, 1 - height), 1.0, height)
        } else {
            val width = cellAspect / imageAspect
            val x = focus.midX - width / 2
            CollageRect(x.coerceIn(0.0, 1 - width), 0.0, width, 1.0)
        }
    }

    /** Swift's `rounded()`: to the nearest, halves away from zero. */
    private fun Double.roundHalfAway(): Double = if (this >= 0) floor(this + 0.5) else -floor(-this + 0.5)

    private const val EPSILON = 1e-9
}

/** A small deterministic random generator (SplitMix64, as photos-apple `SeededGenerator`). */
internal class SeededGenerator(seed: ULong) {
    private var state: ULong = seed + GOLDEN

    fun next(): ULong {
        state += GOLDEN
        var z = state
        z = (z xor (z shr SHIFT_1)) * MIX_1
        z = (z xor (z shr SHIFT_2)) * MIX_2
        return z xor (z shr SHIFT_3)
    }

    /** A number in 0 until 1. */
    fun unit(): Double = (next() shr UNIT_SHIFT).toDouble() / UNIT_SCALE

    private companion object {
        const val GOLDEN = 0x9E37_79B9_7F4A_7C15uL
        const val MIX_1 = 0xBF58_476D_1CE4_E5B9uL
        const val MIX_2 = 0x94D0_49BB_1331_11EBuL
        const val SHIFT_1 = 30
        const val SHIFT_2 = 27
        const val SHIFT_3 = 31
        const val UNIT_SHIFT = 11
        const val UNIT_SCALE = 9_007_199_254_740_992.0 // 2^53
    }
}
