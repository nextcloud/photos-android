/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.places

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.nextcloud.photos.core.domain.places.ThenAndNowSpot
import com.nextcloud.photos.core.domain.places.TimeLapsePlan
import com.nextcloud.photos.core.ui.video.CanvasVideo
import com.nextcloud.photos.core.ui.video.PreviewBitmaps
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.min

/**
 * The time-lapse of a "Then and now" spot as a video (as iOS `TimeLapseVideo`): each year's photo held 1.6 s,
 * cross-fading 0.9 s into the next with a slow zoom, once through; the year in bold white in the lower left. 1920 ×
 * 1080, or 1080 × 1920 when most of the photos are portrait; H.264, 30 fps.
 */
class TimeLapseVideo(private val years: List<Int>, private val pictures: List<Bitmap>) {
    val plan = TimeLapsePlan(count = pictures.size)

    /** Landscape, or portrait when more than half of the pictures are. */
    val width: Int get() = if (portrait) SHORT else LONG
    val height: Int get() = if (portrait) LONG else SHORT
    private val portrait: Boolean get() = pictures.count { it.height > it.width } * 2 > pictures.size

    private val photoPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val captionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.DEFAULT_BOLD
    }

    /** The frame at [time] seconds: the photo shown, the next one fading in, the year. */
    fun draw(canvas: Canvas, time: Double) {
        val w = canvas.width.toFloat()
        val h = canvas.height.toFloat()
        canvas.drawColor(Color.BLACK)
        val moment = plan.moment(time)
        drawFilled(canvas, pictures[moment.from], moment.fromScale, 1f)
        if (moment.mix > 0) drawFilled(canvas, pictures[moment.to], moment.toScale, moment.mix.toFloat())
        val side = min(w, h)
        captionPaint.textSize = side * CAPTION
        captionPaint.setShadowLayer(captionPaint.textSize * SHADOW_BLUR, 0f, 0f, SHADOW)
        val margin = side * MARGIN
        canvas.drawText(years[moment.captioned].toString(), margin, h - margin, captionPaint)
    }

    /** [bitmap] filling the frame (aspect fill), [scale] larger around the middle, at [alpha]. */
    private fun drawFilled(canvas: Canvas, bitmap: Bitmap, scale: Double, alpha: Float) {
        val w = canvas.width.toFloat()
        val h = canvas.height.toFloat()
        val fill = max(w / bitmap.width, h / bitmap.height) * scale.toFloat()
        val drawnWidth = bitmap.width * fill
        val drawnHeight = bitmap.height * fill
        photoPaint.alpha = (alpha.coerceIn(0f, 1f) * OPAQUE).toInt()
        val left = (w - drawnWidth) / 2
        val top = (h - drawnHeight) / 2
        canvas.drawBitmap(bitmap, null, RectF(left, top, left + drawnWidth, top + drawnHeight), photoPaint)
    }

    /** Writes the video to [output]. */
    suspend fun write(context: Context, output: File, onProgress: (Float) -> Unit) {
        CanvasVideo(context, width, height).export(plan.duration, output, onProgress) { canvas, time ->
            draw(canvas, time)
        }
    }

    companion object {
        private const val LONG = 1920
        private const val SHORT = 1080
        private const val PIXELS = 1920
        private const val CAPTION = 0.09f
        private const val MARGIN = 0.06f
        private const val SHADOW_BLUR = 0.35f
        private const val OPAQUE = 255
        private val SHADOW = Color.argb(178, 0, 0, 0)

        /** At least two years' photos must load (as iOS); else "The photos could not be loaded". */
        private const val MINIMUM = 2

        /** The years' covers of [spot], loaded through [bitmaps]; fails when fewer than two load. */
        suspend fun of(spot: ThenAndNowSpot, etags: Map<Long, String>, bitmaps: PreviewBitmaps): TimeLapseVideo {
            val loaded = spot.years.mapNotNull { year ->
                bitmaps.load(year.cover, etags[year.cover].orEmpty(), PIXELS)?.let { year.year to it }
            }
            if (loaded.size < MINIMUM) throw IOException("The photos could not be loaded")
            return TimeLapseVideo(loaded.map { it.first }, loaded.map { it.second })
        }

        /** The video's title as iOS names it: "Lisbon 2014–2025" ([fallback] without a place). */
        fun title(spot: ThenAndNowSpot, fallback: String): String {
            val first = spot.years.firstOrNull()?.year
            val last = spot.years.lastOrNull()?.year
            val place = spot.placeName ?: fallback
            return if (first != null && last != null) "$place $first–$last" else place
        }
    }
}
