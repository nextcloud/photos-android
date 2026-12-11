/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.stickers

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.core.graphics.scale
import com.nextcloud.photos.core.domain.extras.CollageRect
import com.nextcloud.photos.core.domain.extras.StickerSubject
import com.nextcloud.photos.core.domain.extras.StickerSubjects
import com.nextcloud.photos.core.editing.PictureObject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/** How a sticker looks (as iOS `StickerStyle`, with its raw values); Outline is the default. */
enum class StickerStyle(val raw: String) { ORIGINAL("original"), OUTLINE("outline"), SHADOW("shadow"), COMIC("comic") }

/**
 * Lifts the subjects of a photo into a sticker (SPEC §8, as iOS `StickerMaker`): the device's segmentation finds
 * them, [StickerSubjects] chooses which, and the cut-out gets its style. At most [MAX_SIZE] pixels.
 */
@Suppress("MagicNumber") // iOS's proportions
object StickerMaker {
    const val MAX_SIZE = 1024
    private const val BYTE = 0xFF
    private const val HALF = 128
    private const val BORDER_SHARE = 0.03
    private const val MIN_BORDER = 3.0
    private const val RING_STEPS = 24

    /** The subjects of [objects] with their boxes and coverage. */
    fun subjects(objects: List<PictureObject>): List<StickerSubject> = objects.mapIndexedNotNull { index, item ->
        var minX = item.width
        var minY = item.height
        var maxX = -1
        var maxY = -1
        var inside = 0
        for (y in 0 until item.height) {
            for (x in 0 until item.width) {
                if ((item.mask[y * item.width + x].toInt() and BYTE) >= HALF) {
                    inside++
                    if (x < minX) minX = x
                    if (y < minY) minY = y
                    if (x > maxX) maxX = x
                    if (y > maxY) maxY = y
                }
            }
        }
        if (inside == 0) return@mapIndexedNotNull null
        val box = CollageRect(
            minX.toDouble() / item.width,
            minY.toDouble() / item.height,
            (maxX - minX + 1).toDouble() / item.width,
            (maxY - minY + 1).toDouble() / item.height,
        )
        StickerSubject(index, box, inside.toDouble() / (item.width * item.height))
    }

    /**
     * The cut-out of [picture]: the chosen subjects of [objects] (found on [picture]) with their soft edges, cropped
     * to them; null when there is none (or none holds the [face]).
     */
    fun lift(picture: Bitmap, objects: List<PictureObject>, face: CollageRect? = null): Bitmap? {
        val chosen = StickerSubjects.choose(subjects(objects), face).map { objects[it] }
        if (chosen.isEmpty()) return null
        val width = chosen.first().width
        val height = chosen.first().height
        val source = if (picture.width == width && picture.height == height) picture else picture.scale(width, height)
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        for (index in pixels.indices) {
            val alpha = chosen.maxOf { it.mask[index].toInt() and BYTE }
            pixels[index] = (pixels[index] and 0x00FFFFFF) or (alpha shl 24)
            if (alpha >= HALF) {
                val x = index % width
                val y = index / width
                if (x < minX) minX = x
                if (y < minY) minY = y
                if (x > maxX) maxX = x
                if (y > maxY) maxY = y
            }
        }
        if (maxX < 0) return null
        val cut = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        return Bitmap.createBitmap(cut, minX, minY, maxX - minX + 1, maxY - minY + 1)
    }

    /** [cutout] in [style], at most [MAX_SIZE] pixels plus room for the border and shadow. */
    fun styled(cutout: Bitmap, style: StickerStyle): Bitmap {
        val long = max(cutout.width, cutout.height)
        val subject = if (long > MAX_SIZE) {
            val scale = MAX_SIZE.toDouble() / long
            cutout.scale(
                (cutout.width * scale).roundToInt().coerceAtLeast(1),
                (cutout.height * scale).roundToInt().coerceAtLeast(1),
            )
        } else {
            cutout
        }
        val side = max(subject.width, subject.height)
        val border = max(MIN_BORDER, (side * BORDER_SHARE).roundToInt().toDouble()).toFloat()
        val pad = (border * 4).roundToInt()
        val output = Bitmap.createBitmap(subject.width + 2 * pad, subject.height + 2 * pad, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val x = pad.toFloat()
        val y = pad.toFloat()
        when (style) {
            StickerStyle.ORIGINAL -> canvas.drawBitmap(subject, x, y, null)

            StickerStyle.OUTLINE -> {
                // The white border with a faint shadow under both.
                val outlined = Bitmap.createBitmap(output.width, output.height, Bitmap.Config.ARGB_8888)
                val outlineCanvas = Canvas(outlined)
                whiteBorder(outlineCanvas, subject, x, y, border)
                outlineCanvas.drawBitmap(subject, x, y, null)
                shadow(canvas, outlined, 0f, 0f, border * 0.8f, border * 0.4f, 0.25f)
                canvas.drawBitmap(outlined, 0f, 0f, null)
            }

            StickerStyle.SHADOW -> {
                shadow(canvas, subject, x, y, border * 1.6f, border, 0.45f)
                canvas.drawBitmap(subject, x, y, null)
            }

            StickerStyle.COMIC -> {
                whiteBorder(canvas, subject, x, y, border * 1.3f)
                canvas.drawBitmap(comic(subject), x, y, null)
            }
        }
        return output
    }

    /** The subject's shape grown by [radius] in white (as iOS's morphology maximum). */
    private fun whiteBorder(canvas: Canvas, subject: Bitmap, x: Float, y: Float, radius: Float) {
        val alpha = subject.extractAlpha()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            color =
                android.graphics.Color.WHITE
        }
        val rings = max(1, (radius / 2).roundToInt())
        for (ring in 1..rings) {
            val distance = radius * ring / rings
            for (step in 0 until RING_STEPS) {
                val angle = 2 * PI * step / RING_STEPS
                canvas.drawBitmap(
                    alpha,
                    x + (cos(angle) * distance).toFloat(),
                    y + (sin(angle) * distance).toFloat(),
                    paint,
                )
            }
        }
        alpha.recycle()
    }

    /** A soft dark copy of [shape]'s outline, [offset] lower. */
    private fun shadow(
        canvas: Canvas,
        shape: Bitmap,
        x: Float,
        y: Float,
        radius: Float,
        offset: Float,
        opacity: Float,
    ) {
        val alpha = shape.extractAlpha()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb((opacity * BYTE).roundToInt(), 0, 0, 0)
            maskFilter = BlurMaskFilter(radius.coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawBitmap(alpha, x, y + offset, paint)
        alpha.recycle()
    }

    /** A drawn look: few, strong colours and dark edges, inside the subject's shape. */
    private fun comic(subject: Bitmap): Bitmap {
        val output = Bitmap.createBitmap(subject.width, subject.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val saturated = ColorMatrix().apply { setSaturation(1.6f) }
        val contrast = 1.5f
        val shift = (1 - contrast) * HALF
        saturated.postConcat(
            ColorMatrix(
                floatArrayOf(
                    contrast, 0f, 0f, 0f, shift,
                    0f, contrast, 0f, 0f, shift,
                    0f, 0f, contrast, 0f, shift,
                    0f, 0f, 0f, 1f, 0f,
                ),
            ),
        )
        canvas.drawBitmap(subject, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(saturated) })
        // Posterised: four levels a channel.
        val pixels = IntArray(output.width * output.height)
        output.getPixels(pixels, 0, output.width, 0, 0, output.width, output.height)
        for (index in pixels.indices) {
            val pixel = pixels[index]
            val a = pixel ushr 24
            fun level(value: Int) = (value / LEVEL_STEP) * LEVEL_STEP + LEVEL_STEP / 2
            val r = level((pixel shr 16) and BYTE)
            val g = level((pixel shr 8) and BYTE)
            val b = level(pixel and BYTE)
            pixels[index] =
                (a shl 24) or (r.coerceAtMost(BYTE) shl 16) or (g.coerceAtMost(BYTE) shl 8) or b.coerceAtMost(BYTE)
        }
        output.setPixels(pixels, 0, output.width, 0, 0, output.width, output.height)
        // The subject's own alpha keeps its soft edge.
        canvas.drawBitmap(subject, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
        return output
    }

    private const val LEVEL_STEP = 64
}
