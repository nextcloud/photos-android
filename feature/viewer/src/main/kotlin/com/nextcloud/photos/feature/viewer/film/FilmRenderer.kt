/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.film

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.nextcloud.photos.core.domain.films.FilmContent
import com.nextcloud.photos.core.domain.films.FilmCrop
import com.nextcloud.photos.core.domain.films.FilmLook
import com.nextcloud.photos.core.domain.films.FilmPlan
import com.nextcloud.photos.core.domain.films.FilmShotKind
import com.nextcloud.photos.core.domain.films.KenBurns
import com.nextcloud.photos.core.domain.films.MapFlight
import com.nextcloud.photos.core.domain.films.look
import com.nextcloud.photos.core.domain.films.zoom
import com.nextcloud.photos.core.model.FilmStyle
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The words of a film's title card and map flights, in the user's language. */
class FilmTexts(val title: String, val subtitle: String?, val flight: (from: String?, to: String?) -> String?)

/**
 * Draws a memory film's frames (SPEC §8, as iOS's player and `FilmExporter`) on an Android [Canvas] of [width] ×
 * [height] pixels: the pictures with their Ken Burns move over a blurred fill, the title card, map flights over a
 * night-blue grid, and the style's look (colours, vignette, grain, gate jitter, flicker) and the fades. The player
 * draws each layer with it, the video export whole frames, so both show the same film.
 */
@Suppress("TooManyFunctions")
class FilmRenderer(
    val width: Int,
    val height: Int,
    val style: FilmStyle,
    /** Reduced motion: the camera does not move and the map does not fly. */
    val still: Boolean = false,
) {
    val look: FilmLook = style.look
    private val viewport = width.toDouble() / height
    private val gradedPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
        if (look.gradesColour) colorFilter = colourFilter(look)
    }
    private val shadePaint = Paint()
    private val matrix = Matrix()
    private val grainTile: Bitmap? by lazy { grainTile(look) }

    /** The Ken Burns move of a picture in a segment ([seed] varies it). */
    fun motion(picture: FilmPicture, seed: Int): KenBurns.Motion =
        KenBurns.motion(picture.aspectRatio, viewport, picture.focus, seed, still, style.zoom)

    /** A picture at [progress] of its time on screen, at [opacity]; shown whole over its blurred fill if needed. */
    fun drawPicture(canvas: Canvas, picture: FilmPicture, seed: Int, progress: Double, opacity: Double) {
        val motion = motion(picture, seed)
        val crop = motion.crop(progress)
        val alpha = alpha(opacity)
        if (motion.fits) {
            // The fill: the picture blurred, covering the frame, a little darker.
            gradedPaint.alpha = alpha
            draw(canvas, picture.blurred, coverCrop(picture.aspectRatio), gradedPaint)
            shadePaint.color = Color.argb((alpha * FILL_SHADE).roundToInt(), 0, 0, 0)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), shadePaint)
        }
        gradedPaint.alpha = alpha
        draw(canvas, picture.bitmap, crop, gradedPaint)
    }

    /**
     * A frame of a video clip (as iOS: videos are not moved), graded with the look; over the still's blurred fill when
     * the clip does not fill the frame.
     */
    fun drawClip(canvas: Canvas, frame: Bitmap, still: FilmPicture?, seed: Int, opacity: Double) {
        val aspect = frame.width.toDouble() / frame.height
        val motion = KenBurns.motion(aspect, viewport, null, seed, true, style.zoom)
        val alpha = alpha(opacity)
        if (motion.fits && still != null) {
            gradedPaint.alpha = alpha
            draw(canvas, still.blurred, coverCrop(still.aspectRatio), gradedPaint)
            shadePaint.color = Color.argb((alpha * FILL_SHADE).roundToInt(), 0, 0, 0)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), shadePaint)
        }
        gradedPaint.alpha = alpha
        draw(canvas, frame, motion.crop(0.0), gradedPaint)
    }

    /**
     * A frame of a Live Photo's motion (as iOS): moving with its still's Ken Burns move, over the still's blurred fill
     * when it does not fill the frame, graded with the look.
     */
    fun drawMotion(canvas: Canvas, frame: Bitmap, still: FilmPicture, seed: Int, progress: Double, opacity: Double) {
        drawPicture(canvas, FilmPicture(frame, still.blurred, still.focus), seed, progress, opacity)
    }

    /** The title card: the cover (moving slowly), darkened, the title and the date line in serif type. */
    fun drawTitle(canvas: Canvas, cover: FilmPicture?, texts: FilmTexts, progress: Double, opacity: Double) {
        if (cover != null) drawPicture(canvas, cover, 0, progress, opacity)
        shadePaint.color = Color.argb((alpha(opacity) * TITLE_SHADE).roundToInt(), 0, 0, 0)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), shadePaint)
        val unit = min(width, height).toFloat()
        val title = layout(texts.title, unit * TITLE_SIZE, Typeface.SERIF, opacity)
        val subtitle = texts.subtitle?.let { layout(it, unit * SUBTITLE_SIZE, Typeface.DEFAULT, opacity) }
        val gap = unit * TITLE_GAP
        val total = title.height + (subtitle?.let { it.height + gap } ?: 0f)
        var top = (height - total) / 2
        for (text in listOfNotNull(title, subtitle)) {
            canvas.save()
            canvas.translate((width - text.layout.width) / 2f, top)
            text.layout.draw(canvas)
            canvas.restore()
            top += text.height + gap
        }
    }

    /**
     * A trip's flight from one stop to the next (as iOS's map flight without a map picture): a night-blue grid with
     * the stops placed by their coordinates, the camera pulling back and coming down while the route is drawn as an
     * arc, and the caption "A to B".
     */
    fun drawFlight(canvas: Canvas, flight: FilmContent.Flight, texts: FilmTexts, progress: Double, opacity: Double) {
        val alpha = alpha(opacity)
        val region = MapFlight.region(flight.from, flight.to, viewport)
        val from = MapFlight.position(flight.from, region)
        val to = MapFlight.position(flight.to, region)
        val camera = MapFlight.camera(progress, from, to, still)
        fun x(point: Double) = ((point - camera.x) / camera.width * width).toFloat()
        fun y(point: Double) = ((point - camera.y) / camera.height * height).toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = withAlpha(NIGHT_BLUE, alpha)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.color = withAlpha(GRID, alpha)
        paint.strokeWidth = max(1f, min(width, height) / GRID_LINE_DIVISOR)
        for (line in -GRID_LINES..GRID_LINES * 2) {
            val at = line.toDouble() / GRID_LINES
            canvas.drawLine(x(at), 0f, x(at), height.toFloat(), paint)
            canvas.drawLine(0f, y(at), width.toFloat(), y(at), paint)
        }
        val travelled = if (still) 1.0 else MapFlight.travelled(progress)
        val path = Path()
        val steps = (travelled * ARC_STEPS).roundToInt()
        for (step in 0..steps) {
            val point = MapFlight.point(step.toDouble() / ARC_STEPS, from, to)
            if (step == 0) path.moveTo(x(point.x), y(point.y)) else path.lineTo(x(point.x), y(point.y))
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = min(width, height) * ROUTE_WIDTH
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = withAlpha(Color.WHITE, alpha)
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.FILL
        val dot = min(width, height) * STOP_RADIUS
        for (stop in listOf(from, to)) canvas.drawCircle(x(stop.x), y(stop.y), dot, paint)
        val plane = MapFlight.point(travelled, from, to)
        paint.color = withAlpha(PLANE, alpha)
        canvas.drawCircle(x(plane.x), y(plane.y), dot * PLANE_SIZE, paint)
        texts.flight(flight.fromName, flight.toName)?.let { caption ->
            val text = layout(caption, min(width, height) * CAPTION_SIZE, Typeface.DEFAULT_BOLD, opacity)
            canvas.save()
            canvas.translate((width - text.layout.width) / 2f, height * CAPTION_TOP)
            text.layout.draw(canvas)
            canvas.restore()
        }
    }

    /**
     * A whole frame of [plan] at [time] (the video export): black, the layers on screen with the gate's jitter, then
     * the look and the fades. [pictures] are the loaded pictures by shot index; a missing one stays black.
     */
    fun drawFrame(
        canvas: Canvas,
        plan: FilmPlan,
        time: Double,
        pictures: Map<Int, FilmPicture>,
        texts: FilmTexts,
        clips: Map<Int, Bitmap> = emptyMap(),
    ) {
        canvas.drawColor(Color.BLACK)
        canvas.save()
        val (x, y) = gate(time)
        val overscan = look.overscan.toFloat()
        canvas.translate(x, y)
        canvas.scale(overscan, overscan, width / 2f, height / 2f)
        for (layer in plan.layers(time)) {
            val segment = plan.segments[layer.segment]
            when (val content = segment.content) {
                FilmContent.Title ->
                    drawTitle(canvas, plan.cover?.let(pictures::get), texts, layer.progress, layer.opacity)

                is FilmContent.Shot -> {
                    val clip = clips[content.index]
                    val picture = pictures[content.index]
                    val live = plan.shots[content.index].kind is FilmShotKind.LivePhoto
                    when {
                        clip != null && live && picture != null ->
                            drawMotion(canvas, clip, picture, segment.seed, layer.progress, layer.opacity)

                        clip != null -> drawClip(canvas, clip, picture, segment.seed, layer.opacity)

                        picture != null -> drawPicture(canvas, picture, segment.seed, layer.progress, layer.opacity)
                    }
                }

                is FilmContent.Flight -> drawFlight(canvas, content, texts, layer.progress, layer.opacity)

                is FilmContent.Card -> Unit
            }
        }
        canvas.restore()
        drawOverlay(canvas, time, plan.brightness(time))
    }

    /** Where the gate stands at [time]: the frame moves this much (pixels), drawn [FilmLook.overscan] larger. */
    fun gate(time: Double): Pair<Float, Float> {
        val (x, y) = look.jitterOffset(time)
        return (x * height).toFloat() to (y * height).toFloat()
    }

    /** The look drawn over the frame (vignette, grain, flicker) and the film's fade from and to black. */
    fun drawOverlay(canvas: Canvas, time: Double, brightness: Double) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (look.vignette > 0) {
            val (inner, outer) = look.vignetteRadii(width.toDouble(), height.toDouble())
            val paint = Paint()
            val edge = Color.argb((look.vignetteOpacity * OPAQUE).roundToInt(), 0, 0, 0)
            paint.shader = RadialGradient(
                w / 2,
                h / 2,
                outer.toFloat(),
                intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, edge),
                floatArrayOf(0f, (inner / outer).toFloat(), 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, w, h, paint)
        }
        grainTile?.let { tile ->
            val (dx, dy) = look.grainOffset(time)
            val grain = FilmLook.grainSize(height.toDouble()).toFloat()
            val shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            val tileSize = tile.width * grain
            shader.setLocalMatrix(
                Matrix().apply {
                    setScale(grain, grain)
                    postTranslate(-(dx * tileSize).toFloat(), -(dy * tileSize).toFloat())
                },
            )
            val paint = Paint().apply {
                this.shader = shader
                xfermode = PorterDuffXfermode(PorterDuff.Mode.OVERLAY)
            }
            canvas.drawRect(0f, 0f, w, h, paint)
        }
        val darkness = 1 - look.light(time) * brightness
        if (darkness > 0) {
            shadePaint.color = Color.argb((darkness.coerceIn(0.0, 1.0) * OPAQUE).roundToInt(), 0, 0, 0)
            canvas.drawRect(0f, 0f, w, h, shadePaint)
        }
    }

    /** The window that covers the frame with a picture of [aspect] (for the blurred fill). */
    private fun coverCrop(aspect: Double): FilmCrop {
        val coverWidth = if (aspect >= viewport) viewport / aspect else 1.0
        val coverHeight = if (aspect >= viewport) 1.0 else aspect / viewport
        return FilmCrop((1 - coverWidth) / 2, (1 - coverHeight) / 2, coverWidth, coverHeight)
    }

    /** Draws [bitmap] so that its window [crop] fills the frame. */
    private fun draw(canvas: Canvas, bitmap: Bitmap, crop: FilmCrop, paint: Paint) {
        val sx = (width / (crop.width * bitmap.width)).toFloat()
        val sy = (height / (crop.height * bitmap.height)).toFloat()
        matrix.setScale(sx, sy)
        matrix.postTranslate((-crop.x * bitmap.width * sx).toFloat(), (-crop.y * bitmap.height * sy).toFloat())
        canvas.drawBitmap(bitmap, matrix, paint)
    }

    private class Text(val layout: StaticLayout) {
        val height: Float get() = layout.height.toFloat()
    }

    private fun layout(text: String, size: Float, typeface: Typeface, opacity: Double): Text {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(Color.WHITE, alpha(opacity))
            textSize = size
            this.typeface = typeface
            setShadowLayer(size * SHADOW, 0f, size * SHADOW / 2, withAlpha(Color.BLACK, alpha(opacity * SHADOW_ALPHA)))
        }
        val maxWidth = (width * TEXT_WIDTH).roundToInt()
        val lineWidth = min(maxWidth, paint.measureText(text).roundToInt() + 1)
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, lineWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(MAX_LINES)
            .setEllipsize(android.text.TextUtils.TruncateAt.END)
            .build()
        return Text(layout)
    }

    private fun alpha(opacity: Double) = (opacity.coerceIn(0.0, 1.0) * OPAQUE).roundToInt()

    private fun withAlpha(color: Int, alpha: Int) = Color.argb(
        alpha * Color.alpha(color) / OPAQUE,
        Color.red(color),
        Color.green(color),
        Color.blue(color),
    )

    companion object {
        private const val OPAQUE = 255
        private const val FILL_SHADE = 0.25
        private const val TITLE_SHADE = 0.4
        private const val TITLE_SIZE = 0.085f
        private const val SUBTITLE_SIZE = 0.042f
        private const val TITLE_GAP = 0.02f
        private const val CAPTION_SIZE = 0.05f
        private const val CAPTION_TOP = 0.8f
        private const val TEXT_WIDTH = 0.84
        private const val MAX_LINES = 3
        private const val SHADOW = 0.12f
        private const val SHADOW_ALPHA = 0.6
        private const val GRID_LINES = 12
        private const val GRID_LINE_DIVISOR = 540f
        private const val ARC_STEPS = 64
        private const val ROUTE_WIDTH = 0.006f
        private const val STOP_RADIUS = 0.012f
        private const val PLANE_SIZE = 1.2f
        private const val GRAIN_TILE = 256
        private const val MID_GREY = 0.5
        private val NIGHT_BLUE = Color.rgb(11, 26, 51)
        private val GRID = Color.argb(70, 120, 160, 220)
        private val PLANE = Color.rgb(255, 214, 102)

        /** The look's colour change as Android's 4 × 5 matrix (bias in 0…255). */
        @Suppress("MagicNumber") // the layout of Android's 4 × 5 colour matrix
        fun colourFilter(look: FilmLook): ColorMatrixColorFilter {
            val m = look.colourMatrix
            val values = FloatArray(20)
            for (row in 0..2) {
                for (column in 0..2) values[row * 5 + column] = m[row][column].toFloat()
                values[row * 5 + 4] = (m[row][3] * OPAQUE).toFloat()
            }
            values[18] = 1f
            return ColorMatrixColorFilter(ColorMatrix(values))
        }

        /** Mid-grey noise pulled away from grey by the look's grain (overlay blended: grey changes nothing). */
        private fun grainTile(look: FilmLook): Bitmap? {
            if (look.grain <= 0) return null
            val strength = look.grainStrength
            val pixels = IntArray(GRAIN_TILE * GRAIN_TILE) { index ->
                val value = MID_GREY + (FilmLook.noise(index.toLong()) - MID_GREY) * strength
                val grey = (value * OPAQUE).roundToInt().coerceIn(0, OPAQUE)
                Color.rgb(grey, grey, grey)
            }
            return Bitmap.createBitmap(pixels, GRAIN_TILE, GRAIN_TILE, Bitmap.Config.ARGB_8888)
        }
    }
}
