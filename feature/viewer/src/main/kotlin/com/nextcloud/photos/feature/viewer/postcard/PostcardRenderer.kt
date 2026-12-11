/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.postcard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import com.nextcloud.photos.core.domain.extras.CardRect
import com.nextcloud.photos.core.domain.extras.PostcardContent
import com.nextcloud.photos.core.domain.extras.PostcardLayout
import com.nextcloud.photos.core.domain.extras.PostcardStyle
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** The texts printed on a card in the user's language. */
data class PostcardTexts(val heading: String, val to: String, val dateFormat: (java.time.LocalDate) -> String)

/**
 * Draws the two sides of a postcard (as iOS `PostcardRenderer`) at the size of its [PostcardLayout]: the front with
 * the photo in its style and the lettering, the back with the message in handwriting, a stamp cut from the photo, a
 * postmark and the address lines.
 */
@Suppress("MagicNumber", "TooManyFunctions") // the card's proportions and colours
object PostcardRenderer {
    private val WHITE = Color.WHITE
    private val CREAM = Color.rgb(243, 233, 210)
    private val PAPER = Color.rgb(251, 247, 238)
    private val INK = Color.rgb(30, 58, 138)
    private val AIRMAIL_RED = Color.rgb(200, 40, 50)
    private val AIRMAIL_BLUE = Color.rgb(25, 60, 150)
    private val GREY = Color.rgb(110, 110, 110)
    private val POSTMARK = Color.argb(170, 40, 40, 60)

    fun front(photo: Bitmap?, layout: PostcardLayout, content: PostcardContent): Bitmap {
        val card = Bitmap.createBitmap(layout.width.toInt(), layout.height.toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(card)
        val style = content.style
        canvas.drawColor(WHITE)
        when (style) {
            PostcardStyle.AIRMAIL -> airmail(canvas, layout)
            PostcardStyle.VINTAGE -> vintageEdge(canvas, layout)
            PostcardStyle.CLASSIC, PostcardStyle.EDGE_TO_EDGE -> Unit
        }
        val target = layout.photoRect(style).toRectF()
        if (photo != null) {
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            if (style == PostcardStyle.VINTAGE) paint.colorFilter = ColorMatrixColorFilter(warmFaded())
            canvas.drawBitmap(photo, fill(photo, target), target, paint)
            if (style == PostcardStyle.VINTAGE) vignette(canvas, target)
        }
        if (content.greeting.isNotBlank()) {
            greeting(
                canvas,
                layout.greetingRect(style).toRectF(),
                content.greeting.trim(),
            )
        }
        return card
    }

    fun back(photo: Bitmap?, layout: PostcardLayout, content: PostcardContent, texts: PostcardTexts): Bitmap {
        val card = Bitmap.createBitmap(layout.width.toInt(), layout.height.toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(card)
        canvas.drawColor(PAPER)
        if (content.style == PostcardStyle.AIRMAIL) airmail(canvas, layout, inner = PAPER)
        val short = min(layout.width, layout.height).toFloat()
        // Heading.
        val heading = layout.headingRect.toRectF()
        val headingPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = GREY
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            textSize = heading.height() * 0.8f
            letterSpacing = 0.25f
        }
        canvas.drawText(texts.heading, heading.left, heading.bottom - headingPaint.descent(), headingPaint)
        // Divider.
        val (from, to) = layout.divider
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(120, 110, 110, 110)
            strokeWidth = short * 0.003f
        }
        canvas.drawLine(from.x.toFloat(), from.y.toFloat(), to.x.toFloat(), to.y.toFloat(), line)
        message(canvas, layout, PostcardContent.printedMessage(content.message))
        stamp(canvas, layout, photo)
        postmark(canvas, layout, content, texts)
        // Address lines, the first with "To:" and the name.
        layout.addressLines.forEachIndexed { index, (start, end) ->
            canvas.drawLine(start.x.toFloat(), start.y.toFloat(), end.x.toFloat(), end.y.toFloat(), line)
            if (index == 0) {
                val label = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = GREY
                    typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
                    textSize = short * 0.035f
                }
                canvas.drawText(texts.to, start.x.toFloat(), start.y.toFloat() - short * 0.012f, label)
                val name = content.recipient.trim()
                if (name.isNotEmpty()) {
                    val hand = handwriting(short * 0.055f)
                    val x = start.x.toFloat() + label.measureText(texts.to) + short * 0.02f
                    val room = end.x.toFloat() - x
                    canvas.drawText(ellipsized(name, hand, room), x, start.y.toFloat() - short * 0.012f, hand)
                }
            }
        }
        return card
    }

    private fun handwriting(size: Float) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = INK
        typeface = Typeface.create("cursive", Typeface.NORMAL)
        textSize = size
    }

    private fun ellipsized(text: String, paint: TextPaint, width: Float) =
        TextUtils.ellipsize(text, paint, width, TextUtils.TruncateAt.END).toString()

    /** The message as large as fits its area, within the layout's sizes. */
    private fun message(canvas: Canvas, layout: PostcardLayout, text: String) {
        if (text.isEmpty()) return
        val area = layout.messageRect.toRectF()
        if (area.width() <= 0 || area.height() <= 0) return
        val range = layout.messageFontRange
        var size = range.endInclusive.toFloat()
        var built: StaticLayout
        while (true) {
            built = StaticLayout.Builder.obtain(text, 0, text.length, handwriting(size), area.width().roundToInt())
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 1.1f)
                .build()
            if (built.height <= area.height() || size <= range.start) break
            size = max(range.start.toFloat(), size * 0.93f)
        }
        canvas.save()
        canvas.clipRect(area)
        canvas.translate(area.left, area.top)
        built.draw(canvas)
        canvas.restore()
    }

    /** A perforated stamp cut from the middle of the photo. */
    private fun stamp(canvas: Canvas, layout: PostcardLayout, photo: Bitmap?) {
        val rect = layout.stampRect.toRectF()
        val hole = rect.width() * 0.035f
        val paper = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = WHITE
            setShadowLayer(hole, 0f, hole * 0.4f, Color.argb(60, 0, 0, 0))
        }
        canvas.drawRect(rect, paper)
        val inner = RectF(rect).apply { inset(rect.width() * 0.09f, rect.width() * 0.09f) }
        if (photo != null) {
            canvas.drawBitmap(photo, fill(photo, inner), inner, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        // The perforation: holes along the edges in the paper's colour.
        val holes = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PAPER }
        val step = hole * 2.6f
        var x = rect.left
        while (x <= rect.right) {
            canvas.drawCircle(x, rect.top, hole, holes)
            canvas.drawCircle(x, rect.bottom, hole, holes)
            x += step
        }
        var y = rect.top
        while (y <= rect.bottom) {
            canvas.drawCircle(rect.left, y, hole, holes)
            canvas.drawCircle(rect.right, y, hole, holes)
            y += step
        }
    }

    /** A tilted round postmark with place and date, and wavy cancellation lines. */
    private fun postmark(canvas: Canvas, layout: PostcardLayout, content: PostcardContent, texts: PostcardTexts) {
        val center = layout.postmarkCenter
        val radius = layout.postmarkRadius.toFloat()
        val cx = center.x.toFloat()
        val cy = center.y.toFloat()
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = POSTMARK
            style = Paint.Style.STROKE
            strokeWidth = radius * 0.04f
        }
        canvas.save()
        canvas.rotate(-12f, cx, cy)
        canvas.drawCircle(cx, cy, radius, ink)
        canvas.drawCircle(cx, cy, radius * 0.78f, ink)
        val words = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = POSTMARK
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            textSize = radius * 0.22f
        }
        val place = content.place.trim().uppercase()
        if (place.isNotEmpty()) {
            canvas.drawText(ellipsized(place, words, radius * 1.4f), cx, cy - radius * 0.12f, words)
        }
        canvas.drawText(texts.dateFormat(content.date), cx, cy + radius * 0.28f, words)
        // Wavy lines to the left.
        val wave = Path()
        for (index in 0 until 4) {
            val y = cy - radius * 0.45f + index * radius * 0.3f
            wave.moveTo(cx - radius * 3.2f, y)
            var x = cx - radius * 3.2f
            while (x < cx - radius * 1.05f) {
                wave.lineTo(x, y + sin((x / radius) * 6.0).toFloat() * radius * 0.06f)
                x += radius * 0.05f
            }
        }
        canvas.drawPath(wave, ink)
        canvas.restore()
    }

    /** Red and blue diagonal stripes around the card, a white (or [inner]) margin inside. */
    private fun airmail(canvas: Canvas, layout: PostcardLayout, inner: Int = WHITE) {
        val band = layout.airmailStripeWidth.toFloat()
        val width = layout.width.toFloat()
        val height = layout.height.toFloat()
        val stripe = band * 1.4f
        val colors = intArrayOf(AIRMAIL_RED, inner, AIRMAIL_BLUE, inner)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        var offset = -height
        var index = 0
        while (offset < width) {
            paint.color = colors[index % colors.size]
            val path = Path().apply {
                moveTo(offset, height)
                lineTo(offset + stripe, height)
                lineTo(offset + stripe + height, 0f)
                lineTo(offset + height, 0f)
                close()
            }
            canvas.drawPath(path, paint)
            offset += stripe
            index++
        }
        canvas.drawRect(RectF(band, band, width - band, height - band), Paint().apply { color = inner })
    }

    /** A cream border whose edge is scalloped, as old prints have. */
    private fun vintageEdge(canvas: Canvas, layout: PostcardLayout) {
        val radius = layout.scallopRadius.toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = CREAM }
        val inner = RectF(radius, radius, layout.width.toFloat() - radius, layout.height.toFloat() - radius)
        canvas.drawRect(inner, paint)
        val step = radius * 2
        var x = inner.left
        while (x <= inner.right) {
            canvas.drawCircle(x, inner.top, radius, paint)
            canvas.drawCircle(x, inner.bottom, radius, paint)
            x += step
        }
        var y = inner.top
        while (y <= inner.bottom) {
            canvas.drawCircle(inner.left, y, radius, paint)
            canvas.drawCircle(inner.right, y, radius, paint)
            y += step
        }
    }

    /** Warm, faded colours. */
    private fun warmFaded(): ColorMatrix = ColorMatrix().apply {
        setSaturation(0.7f)
        postConcat(
            ColorMatrix(
                floatArrayOf(
                    0.9f, 0f, 0f, 0f, 30f,
                    0f, 0.88f, 0f, 0f, 22f,
                    0f, 0f, 0.8f, 0f, 12f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            ),
        )
    }

    private fun vignette(canvas: Canvas, rect: RectF) {
        val radius = max(rect.width(), rect.height()) * 0.75f
        val paint = Paint().apply {
            shader = RadialGradient(
                rect.centerX(),
                rect.centerY(),
                radius,
                intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(90, 40, 20, 0)),
                floatArrayOf(0f, 0.6f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(rect, paint)
    }

    /** "Greetings from …": condensed heavy type, white with a soft shadow, shrunk to fit. */
    private fun greeting(canvas: Canvas, rect: RectF, text: String) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = WHITE
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            textSize = rect.height() * 0.6f
            setShadowLayer(rect.height() * 0.06f, 0f, rect.height() * 0.02f, Color.argb(150, 0, 0, 0))
        }
        val width = paint.measureText(text)
        if (width > rect.width()) paint.textSize *= rect.width() / width
        val y = rect.centerY() - (paint.ascent() + paint.descent()) / 2
        canvas.drawText(text, rect.centerX(), y, paint)
    }

    /** The part of [bitmap] that fills [target] (aspect fill, centred). */
    private fun fill(bitmap: Bitmap, target: RectF): Rect {
        val scale = max(target.width() / bitmap.width, target.height() / bitmap.height)
        val width = (target.width() / scale).roundToInt().coerceAtMost(bitmap.width)
        val height = (target.height() / scale).roundToInt().coerceAtMost(bitmap.height)
        val left = (bitmap.width - width) / 2
        val top = (bitmap.height - height) / 2
        return Rect(left, top, left + width, top + height)
    }

    private fun CardRect.toRectF() = RectF(x.toFloat(), y.toFloat(), maxX.toFloat(), maxY.toFloat())
}
