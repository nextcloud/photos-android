/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.film

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import com.nextcloud.photos.core.domain.films.FilmContent
import com.nextcloud.photos.core.domain.films.FilmPlan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/** The words drawn into a "Through the years" video, in the user's language. */
data class YearsExportTexts(
    /** The person's name. */
    val name: String,
    /** "THROUGH THE YEARS". */
    val label: String,
    /** "2019 – 2024". */
    val span: String,
    /** Under each face, in the order of the frames. */
    val captions: List<YearsCaptionText>,
)

/** The date under a face and, with a birthday, the age. */
data class YearsCaptionText(val date: String, val age: String?)

/**
 * "Through the years" as a video (SPEC §8, as iOS FS-1 export): 1920 × 1080, 30 fps, H.264 through the same
 * [FilmVideo] as the memory films, the faces lined up again for the landscape frame from larger previews (2560 px, as
 * iOS), the title and captions drawn in, the calm music looped and faded with the picture. Faces are lined up when
 * first drawn and let go once behind, so a film of 120 faces never holds them all.
 */
class YearsExporter(private val context: Context, private val pictures: FilmPictures) {
    /** Exports [frames] along [plan] to [output]; [onProgress] gets 0…1. Cancelling the coroutine cancels it. */
    @Suppress("LongParameterList")
    suspend fun export(
        frames: List<YearsFrame>,
        plan: FilmPlan,
        texts: YearsExportTexts,
        music: File?,
        output: File,
        onProgress: (Float) -> Unit,
    ) {
        val renderer = YearsRenderer(FilmExporter.WIDTH, FilmExporter.HEIGHT)
        val faces = YearsExportFaces(frames, plan, pictures, FilmExporter.WIDTH, FilmExporter.HEIGHT)
        try {
            FilmVideo.write(context, plan.duration, output, music?.let(FilmVideo::music), onProgress) { canvas, time ->
                renderer.draw(canvas, plan, time, faces.at(time), texts)
            }
        } finally {
            withContext(Dispatchers.Default) { faces.close() }
        }
    }

    companion object {
        /** The previews the faces are lined up from (as iOS: 2560 px for the 1080p frame). */
        const val SOURCE_PIXELS = 2560
    }
}

/** The face each card shows: the first face under the title (card 0), then one per card. */
internal fun yearsCardFace(card: Int): Int = if (card == 0) 0 else card - 1

/** The faces on screen from [behind] seconds before [time] to [ahead] seconds after it. */
internal fun yearsFacesAround(plan: FilmPlan, time: Double, behind: Double, ahead: Double): Set<Int> = plan.segments
    .filter { it.end + behind >= time && it.start <= time + ahead }
    .mapNotNull { segment -> (segment.content as? FilmContent.Card)?.index?.let(::yearsCardFace) }
    .toSet()

/** The aligned faces an export needs at a moment, drawn when first needed (the drawing thread waits). */
private class YearsExportFaces(
    private val frames: List<YearsFrame>,
    private val plan: FilmPlan,
    private val pictures: FilmPictures,
    private val width: Int,
    private val height: Int,
) : AutoCloseable {
    private val loaded = HashMap<Int, Bitmap>()

    fun at(time: Double): Map<Int, Bitmap> {
        val wanted = yearsFacesAround(plan, time, 0.0, AHEAD)
        loaded.keys.filter { it !in wanted }.forEach { loaded.remove(it)?.recycle() }
        for (index in wanted.sorted().filter { it !in loaded }) {
            frames.getOrNull(index)?.let(::draw)?.let { loaded[index] = it }
        }
        return loaded
    }

    /** The face lined up for the frame; null when its picture cannot be loaded (the frame then stays black). */
    private fun draw(frame: YearsFrame): Bitmap? {
        val source = runBlocking { pictures.load(frame.item, YearsExporter.SOURCE_PIXELS) } ?: return null
        return YearsFaces.frame(source, frame.eyes, frame.eyesWidth, width, height)
    }

    override fun close() {
        loaded.values.forEach(Bitmap::recycle)
        loaded.clear()
    }

    private companion object {
        const val AHEAD = 1.0
    }
}

/**
 * Draws a frame of "Through the years" on a [Canvas] of [width] × [height] pixels, as the player shows it (and as iOS
 * `YearsTitle` and `YearsCaption`, sized to the frame's height): the faces dissolving, the title card (name,
 * "THROUGH THE YEARS", the span of years) over the dimmed first face, the date and age under each face, and the fades
 * from and to black.
 */
class YearsRenderer(val width: Int, val height: Int) {
    private val facePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val shadePaint = Paint()
    private val unit = height.toFloat()
    private val bounds = Rect(0, 0, width, height)

    /** The frame at [time]; [faces] are the aligned faces by index ([width] × [height]), missing ones stay black. */
    fun draw(canvas: Canvas, plan: FilmPlan, time: Double, faces: Map<Int, Bitmap>, texts: YearsExportTexts) {
        canvas.drawColor(Color.BLACK)
        for (layer in plan.layers(time)) {
            val card = (plan.segments[layer.segment].content as? FilmContent.Card)?.index ?: continue
            val opacity = layer.opacity
            faces[yearsCardFace(card)]?.let { face ->
                facePaint.alpha = alpha(opacity)
                canvas.drawBitmap(face, null, bounds, facePaint)
            }
            if (card == 0) {
                shade(canvas, TITLE_DIM * opacity)
                drawTitle(canvas, texts, opacity)
            } else {
                texts.captions.getOrNull(card - 1)?.let { drawCaption(canvas, it, opacity) }
            }
        }
        shade(canvas, 1 - plan.brightness(time))
    }

    private fun shade(canvas: Canvas, amount: Double) {
        if (amount <= 0) return
        shadePaint.color = Color.argb(alpha(amount), 0, 0, 0)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), shadePaint)
    }

    /** The name, the label and the span, centred together. */
    private fun drawTitle(canvas: Canvas, texts: YearsExportTexts, opacity: Double) {
        val shadow = Shadow(unit * TITLE_SHADOW, TITLE_SHADOW_ALPHA)
        val lineWidth = (width - 2 * unit * TITLE_SIDES).roundToInt()
        val lines = listOf(
            layout(texts.name, Style(NAME_SIZE, SERIF_BOLD), opacity, shadow, lineWidth, NAME_LINES),
            layout(texts.label, Style(LABEL_SIZE, SEMIBOLD, LABEL_TRACKING / LABEL_SIZE), opacity, shadow, lineWidth),
            layout(texts.span, Style(SPAN_SIZE, SERIF_ITALIC), opacity, shadow, lineWidth),
        )
        val spacing = unit * TITLE_SPACING
        val total = lines.sumOf { it.height }.toFloat() + spacing * (lines.size - 1)
        drawColumn(canvas, lines, (height - total) / 2, spacing)
    }

    /** The date and, below it, the age, above the bottom of the frame. */
    private fun drawCaption(canvas: Canvas, caption: YearsCaptionText, opacity: Double) {
        val shadow = Shadow(unit * CAPTION_SHADOW, CAPTION_SHADOW_ALPHA)
        val lines = listOfNotNull(
            layout(caption.date, Style(DATE_SIZE, SERIF_SEMIBOLD), opacity, shadow, width),
            caption.age?.let { layout(it, Style(AGE_SIZE, MEDIUM), opacity * AGE_ALPHA, shadow, width) },
        )
        val spacing = unit * CAPTION_SPACING
        val total = lines.sumOf { it.height }.toFloat() + spacing * (lines.size - 1)
        drawColumn(canvas, lines, height - unit * CAPTION_BOTTOM - total, spacing)
    }

    private fun drawColumn(canvas: Canvas, lines: List<StaticLayout>, top: Float, spacing: Float) {
        var y = top
        for (line in lines) {
            canvas.save()
            canvas.translate((width - line.width) / 2f, y)
            line.draw(canvas)
            canvas.restore()
            y += line.height + spacing
        }
    }

    private class Style(val size: Float, val typeface: Typeface, val letterSpacing: Float = 0f)

    private class Shadow(val radius: Float, val alpha: Double)

    @Suppress("LongParameterList")
    private fun layout(
        text: String,
        style: Style,
        opacity: Double,
        shadow: Shadow,
        maxWidth: Int,
        maxLines: Int = 1,
    ): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(alpha(opacity), OPAQUE, OPAQUE, OPAQUE)
            textSize = unit * style.size
            typeface = style.typeface
            letterSpacing = style.letterSpacing
            setShadowLayer(shadow.radius, 0f, 0f, Color.argb(alpha(opacity * shadow.alpha), 0, 0, 0))
        }
        val lineWidth = minOf(maxWidth, paint.measureText(text).roundToInt() + 1).coerceAtLeast(1)
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, lineWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
    }

    private fun alpha(opacity: Double) = (opacity.coerceIn(0.0, 1.0) * OPAQUE).roundToInt()

    private companion object {
        const val OPAQUE = 255
        const val SEMIBOLD_WEIGHT = 600
        const val MEDIUM_WEIGHT = 500
        val SERIF_BOLD: Typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        val SERIF_ITALIC: Typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
        val SERIF_SEMIBOLD: Typeface = weighted(Typeface.SERIF, SEMIBOLD_WEIGHT, Typeface.BOLD)
        val SEMIBOLD: Typeface = weighted(Typeface.DEFAULT, SEMIBOLD_WEIGHT, Typeface.BOLD)
        val MEDIUM: Typeface = weighted(Typeface.DEFAULT, MEDIUM_WEIGHT, Typeface.NORMAL)

        /** [family] at [weight]; before Android 9, which has no weights, the nearest of bold or regular. */
        fun weighted(family: Typeface, weight: Int, fallback: Int): Typeface =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                Typeface.create(family, weight, false)
            } else {
                Typeface.create(family, fallback)
            }

        /** The sizes, as shares of the frame's height (as iOS and the player). */
        const val NAME_SIZE = 0.085f
        const val NAME_LINES = 2
        const val LABEL_SIZE = 0.026f
        const val LABEL_TRACKING = 0.004f
        const val SPAN_SIZE = 0.032f
        const val DATE_SIZE = 0.05f
        const val AGE_SIZE = 0.03f
        const val AGE_ALPHA = 0.85
        const val TITLE_DIM = 0.55
        const val TITLE_SIDES = 0.08f
        const val TITLE_SPACING = 0.014f
        const val TITLE_SHADOW = 0.02f
        const val TITLE_SHADOW_ALPHA = 0.6
        const val CAPTION_SHADOW = 0.015f
        const val CAPTION_SHADOW_ALPHA = 0.7
        const val CAPTION_SPACING = 0.006f

        /** The captions sit this far above the bottom (as iOS: 8 % of the frame). */
        const val CAPTION_BOTTOM = 0.08f
    }
}
