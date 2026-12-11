/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.collage

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import com.nextcloud.photos.core.domain.extras.CollageCell
import com.nextcloud.photos.core.domain.extras.CollageLayout
import com.nextcloud.photos.core.domain.extras.CollageRect
import kotlin.math.max
import kotlin.math.roundToInt

/** The shape of a collage (as iOS `CollageFormat`, with its raw values). */
@Suppress("MagicNumber") // iOS's shapes and print sizes
enum class CollageFormat(val raw: String, val aspect: Double, val printWidth: Int, val printHeight: Int) {
    SQUARE("square", 1.0, 576, 576),
    PORTRAIT("portrait", 4.0 / 5.0, 576, 720),
    LANDSCAPE("landscape", 3.0 / 2.0, 648, 432),
    STORY("story", 9.0 / 16.0, 324, 576),
    ;

    /** The canvas in logical points: [LOGICAL_SIDE] on the long edge. */
    val canvasWidth: Double get() = if (aspect >= 1) LOGICAL_SIDE else LOGICAL_SIDE * aspect
    val canvasHeight: Double get() = if (aspect >= 1) LOGICAL_SIDE / aspect else LOGICAL_SIDE

    companion object {
        /** Everything is laid out at this size and scaled. */
        const val LOGICAL_SIDE = 1000.0
    }
}

/** Colours and type of a collage (as iOS `CollageTheme`). */
@Suppress("MagicNumber") // iOS's colours
enum class CollageTheme(
    val raw: String,
    val swatch: Int,
    val text: Int,
    val typeface: Typeface,
    val cornerRadius: Float,
) {
    CLASSIC("classic", Color.WHITE, Color.rgb(31, 31, 31), Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD), 2f),
    NIGHT("night", Color.rgb(18, 18, 20), Color.WHITE, Typeface.create("sans-serif-medium", Typeface.BOLD), 10f),
    PAPER("paper", Color.rgb(245, 237, 222), Color.rgb(89, 64, 46), Typeface.create(Typeface.SERIF, Typeface.BOLD), 2f),
    OCEAN("ocean", Color.rgb(0, 130, 201), Color.WHITE, Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD), 10f),
    ;

    /** Ocean is a gradient from Nextcloud blue to a lighter blue. */
    val gradientEnd: Int? get() = if (this == OCEAN) Color.rgb(28, 176, 255) else null
}

/** A loaded picture of a collage and what must stay in view (faces), in its unit coordinates. */
class CollagePicture(val bitmap: Bitmap, val focus: CollageRect?)

/**
 * Draws a collage (as iOS `CollageCanvas`): the same drawing is on screen (scaled to fit) and in the exported image
 * and PDF. Positions are the layout's logical points, scaled by the canvas's matrix.
 */
@Suppress("MagicNumber") // iOS's proportions
object CollageRenderer {
    private val TABLE = Color.rgb(235, 235, 235)
    private val PLACEHOLDER = Color.argb(51, 128, 128, 128)
    private const val SHADOW = 0x40000000
    private const val SHADOW_RADIUS = 8f
    private const val SHADOW_Y = 4f
    private const val SWAP_STROKE = 6f
    private const val SHADE_ALPHA = 140

    /**
     * @param ids the file ids in the layout's order
     * @param swapping the photo picked to be swapped (outlined in [accent]); null in an export
     */
    @Suppress("LongParameterList")
    fun draw(
        canvas: Canvas,
        layout: CollageLayout,
        ids: List<Long>,
        pictures: Map<Long, CollagePicture>,
        theme: CollageTheme,
        title: String,
        subtitle: String,
        swapping: Long? = null,
        accent: Int = Color.BLUE,
    ) {
        val width = layout.canvasWidth.toFloat()
        val height = layout.canvasHeight.toFloat()
        canvas.save()
        canvas.clipRect(0f, 0f, width, height)
        drawBackground(canvas, layout, theme, width, height)
        layout.cells.forEach { cell ->
            val id = ids.getOrNull(cell.index) ?: return@forEach
            drawCell(canvas, cell, pictures[id], theme, swapping == id, accent)
        }
        layout.titleFrame?.let { drawTitle(canvas, it, layout.titleOverPhoto, theme, title, subtitle) }
        canvas.restore()
    }

    private fun drawBackground(
        canvas: Canvas,
        layout: CollageLayout,
        theme: CollageTheme,
        width: Float,
        height: Float,
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val end = theme.gradientEnd
        when {
            // White prints on white paper disappear: Classic lays them on a light grey table.
            theme == CollageTheme.CLASSIC && layout.cells.any { it.isPrint } -> paint.color = TABLE

            end != null ->
                paint.shader =
                    LinearGradient(0f, 0f, width, height, theme.swatch, end, Shader.TileMode.CLAMP)

            else -> paint.color = theme.swatch
        }
        canvas.drawRect(0f, 0f, width, height, paint)
    }

    private fun drawCell(
        canvas: Canvas,
        cell: CollageCell,
        picture: CollagePicture?,
        theme: CollageTheme,
        picked: Boolean,
        accent: Int,
    ) {
        canvas.save()
        canvas.rotate(cell.rotation.toFloat(), cell.frame.midX.toFloat(), cell.frame.midY.toFloat())
        val radius = if (cell.isPrint) 0f else theme.cornerRadius
        if (cell.isPrint) {
            val print = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                setShadowLayer(SHADOW_RADIUS, 0f, SHADOW_Y, SHADOW)
            }
            canvas.drawRect(cell.frame.toRectF(), print)
        }
        val photo = cell.photoFrame.toRectF()
        canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(photo, radius, radius, Path.Direction.CW) })
        canvas.drawRect(photo, Paint().apply { color = PLACEHOLDER })
        picture?.let { drawCropped(canvas, it.bitmap, cell.crop, photo) }
        canvas.restore()
        if (picked) {
            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = SWAP_STROKE
                color = accent
            }
            val frame = cell.frame.toRectF().apply { inset(SWAP_STROKE / 2, SWAP_STROKE / 2) }
            canvas.drawRoundRect(frame, radius + 2, radius + 2, stroke)
        }
        canvas.restore()
    }

    /** The part [crop] (unit coordinates) of [bitmap], filling [target]. */
    private fun drawCropped(canvas: Canvas, bitmap: Bitmap, crop: CollageRect, target: RectF) {
        val source = Rect(
            (crop.x * bitmap.width).roundToInt(),
            (crop.y * bitmap.height).roundToInt(),
            (crop.maxX * bitmap.width).roundToInt(),
            (crop.maxY * bitmap.height).roundToInt(),
        )
        canvas.drawBitmap(bitmap, source, target, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    }

    private fun drawTitle(
        canvas: Canvas,
        frame: CollageRect,
        over: Boolean,
        theme: CollageTheme,
        title: String,
        subtitle: String,
    ) {
        val rect = frame.toRectF()
        if (over) drawShade(canvas, rect)
        val color = if (over) Color.WHITE else theme.text
        val padding = rect.width() * 0.04f
        val available = rect.width() - 2 * padding
        val titleSize = rect.height() * if (subtitle.isEmpty()) 0.42f else 0.34f
        val lines = listOf(
            title to textPaint(theme.typeface, titleSize, color, available, title, MIN_TITLE_SCALE),
            subtitle to textPaint(
                Typeface.create(theme.typeface, Typeface.NORMAL),
                rect.height() * 0.2f,
                color,
                available,
                subtitle,
                MIN_SUBTITLE_SCALE,
            ).apply { alpha = (255 * 0.85f).roundToInt() },
        ).filter { it.first.isNotEmpty() }
        val gap = rect.height() * 0.06f
        val block = lines.sumOf { it.second.textSize.toDouble() }.toFloat() + gap * (lines.size - 1).coerceAtLeast(0)
        // Over a photo: bottom left above a little room; on the background: centred.
        var top = if (over) rect.bottom - rect.height() * 0.12f - block else rect.centerY() - block / 2
        val x = if (over) rect.left + padding else rect.centerX()
        lines.forEach { (text, paint) ->
            paint.textAlign = if (over) Paint.Align.LEFT else Paint.Align.CENTER
            canvas.drawText(fit(text, paint, available), x, top - paint.ascent() * 0.9f, paint)
            top += paint.textSize + gap
        }
    }

    /** A shade from clear to dark, so light text reads over a photo. */
    private fun drawShade(canvas: Canvas, rect: RectF) {
        val shade = Paint().apply {
            shader = LinearGradient(
                0f,
                rect.top,
                0f,
                rect.bottom,
                Color.TRANSPARENT,
                Color.argb(SHADE_ALPHA, 0, 0, 0),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(rect, shade)
    }

    /** A paint for one line of [text], shrunk to fit [width] down to [minScale] of [size]. */
    private fun textPaint(
        typeface: Typeface,
        size: Float,
        color: Int,
        width: Float,
        text: String,
        minScale: Float,
    ): TextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        this.color = color
        textSize = size
        val measured = measureText(text)
        if (measured > width && measured > 0) textSize = max(size * minScale, size * width / measured)
    }

    private fun fit(text: String, paint: TextPaint, width: Float): String =
        TextUtils.ellipsize(text, paint, width, TextUtils.TruncateAt.END).toString()

    private fun CollageRect.toRectF() = RectF(x.toFloat(), y.toFloat(), maxX.toFloat(), maxY.toFloat())

    /** The cell at [x], [y] (logical points), topmost first; rotation is small enough to be left out. */
    fun cellAt(layout: CollageLayout, x: Double, y: Double): CollageCell? = layout.cells.lastOrNull { cell ->
        x >= cell.frame.x && x <= cell.frame.maxX && y >= cell.frame.y && y <= cell.frame.maxY
    }

    private const val MIN_TITLE_SCALE = 0.4f
    private const val MIN_SUBTITLE_SCALE = 0.5f
}
