/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.film

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Rect
import android.media.FaceDetector
import androidx.core.graphics.scale
import com.nextcloud.photos.core.domain.films.FilmCrop
import com.nextcloud.photos.core.domain.films.ThroughTheYears
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The faces of "Through the years" (SPEC §8, as iOS `FaceTimeLapse`), found on the device with Android's own face
 * detector (no Play Services, so the generic build has it too): the face Recognize marked is found among those in the
 * photo and its eyes are taken; each photo is then drawn turned and scaled so the eyes sit on the same line in every
 * frame, over a blurred, darkened copy of itself.
 */
object YearsFaces {
    /** The detector looks at a copy this large (its long edge). */
    private const val DETECT_PIXELS = 640
    private const val MAX_FACES = 8

    /** A face found by the detector is about this many eye distances wide and high. */
    private const val FACE_WIDTH_PER_EYES = 2.4
    private const val FACE_HEIGHT_PER_EYES = 2.8

    /** The eyes are this far down the face box. */
    private const val EYES_FROM_TOP = 0.4

    /** Recognize's box and a found face are the same face from this overlap on (as iOS). */
    private const val SAME_FACE = 0.1

    /** Without a found face, Recognize's box alone when it is at least this wide (as iOS). */
    private const val CLEAR_BOX = 0.08

    /** Turned no further than this from the camera (degrees, as iOS). */
    private const val LARGEST_YAW = 35.0

    /** The fill: blurred from a copy this small, darkened by this much (as iOS). */
    private const val BLUR_PIXELS = 32
    private const val FILL_DIM = 0.45f
    private const val OPAQUE = 255

    /**
     * The eyes of the person's face in [bitmap] (pixels, origin top left): the found face overlapping Recognize's box
     * [hint] (0…1 from the top left) most, else the largest when there is no box; null for a face turned away. When
     * the detector finds nothing there, the eyes are estimated from the box when it is large enough.
     */
    fun eyes(bitmap: Bitmap, hint: FilmCrop?): ThroughTheYears.Eyes? {
        val faces = detect(bitmap)
        val best = bestFace(faces.map { it.box }, hint)
        if (best == null) {
            val box = hint?.takeIf { it.width >= CLEAR_BOX } ?: return null
            return ThroughTheYears.Eyes.estimated(box, bitmap.width.toDouble(), bitmap.height.toDouble())
        }
        val face = faces[best]
        if (!isFrontal(face.yaw)) return null
        return face.eyes
    }

    fun isFrontal(yaw: Double): Boolean = !yaw.isFinite() || abs(yaw) <= LARGEST_YAW

    /** The face that is the person: the one overlapping Recognize's box most (when any does), else the largest. */
    fun bestFace(boxes: List<FilmCrop>, hint: FilmCrop?): Int? {
        if (boxes.isEmpty()) return null
        if (hint != null) {
            val overlaps = boxes.map { overlap(it, hint) }
            val best = overlaps.indices.maxBy { overlaps[it] }
            // Recognize saw the face, the detector did not find it there: the box is better than someone else's face.
            return best.takeIf { overlaps[it] > SAME_FACE }
        }
        return boxes.indices.maxBy { boxes[it].width * boxes[it].height }
    }

    /** Intersection over union of two boxes. */
    fun overlap(a: FilmCrop, b: FilmCrop): Double {
        val width = min(a.maxX, b.maxX) - max(a.x, b.x)
        val height = min(a.maxY, b.maxY) - max(a.y, b.y)
        if (width <= 0 || height <= 0) return 0.0
        val intersection = width * height
        return intersection / (a.width * a.height + b.width * b.height - intersection)
    }

    private class Found(val box: FilmCrop, val eyes: ThroughTheYears.Eyes, val yaw: Double)

    private fun detect(bitmap: Bitmap): List<Found> {
        val scale = min(1.0, DETECT_PIXELS.toDouble() / max(bitmap.width, bitmap.height))
        // The detector needs an even width and RGB 565.
        val width = ((bitmap.width * scale).roundToInt() / 2 * 2).coerceAtLeast(2)
        val height = (bitmap.height * width.toDouble() / bitmap.width).roundToInt().coerceAtLeast(1)
        val small = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
        Canvas(small).drawBitmap(bitmap, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
        val found = arrayOfNulls<FaceDetector.Face>(MAX_FACES)
        val count = runCatching { FaceDetector(width, height, MAX_FACES).findFaces(small, found) }.getOrDefault(0)
        small.recycle()
        val back = bitmap.width.toDouble() / width
        return found.take(count).filterNotNull().map { face ->
            val middle = PointF().also(face::getMidPoint)
            val distance = face.eyesDistance().toDouble()
            val faceWidth = distance * FACE_WIDTH_PER_EYES
            val faceHeight = distance * FACE_HEIGHT_PER_EYES
            val box = FilmCrop(
                (middle.x - faceWidth / 2) / width,
                (middle.y - faceHeight * EYES_FROM_TOP) / height,
                faceWidth / width,
                faceHeight / height,
            )
            // The detector tells where between the eyes and how far apart; it does not tell the tilt.
            val eyes = ThroughTheYears.Eyes(
                ThroughTheYears.Point((middle.x - distance / 2) * back, middle.y * back),
                ThroughTheYears.Point((middle.x + distance / 2) * back, middle.y * back),
            )
            Found(box, eyes, face.pose(FaceDetector.Face.EULER_Y).toDouble())
        }
    }

    /**
     * One frame of [width] × [height] pixels (square for the player, 1920 × 1080 for the video): [bitmap] turned and
     * scaled so [eyes] (pixels of a picture [eyesWidth] wide, the same photo at another size) sit on the eye line, over
     * a blurred, darkened copy that fills the rest.
     */
    fun frame(bitmap: Bitmap, eyes: ThroughTheYears.Eyes, eyesWidth: Int, width: Int, height: Int = width): Bitmap {
        val factor = bitmap.width.toDouble() / eyesWidth
        val scaled = ThroughTheYears.Eyes(
            ThroughTheYears.Point(eyes.left.x * factor, eyes.left.y * factor),
            ThroughTheYears.Point(eyes.right.x * factor, eyes.right.y * factor),
        )
        val transform = ThroughTheYears.alignment(scaled, width.toDouble(), height.toDouble())
        val matrix = Matrix().apply {
            setValues(
                floatArrayOf(
                    transform.a.toFloat(), (-transform.b).toFloat(), transform.tx.toFloat(),
                    transform.b.toFloat(), transform.a.toFloat(), transform.ty.toFloat(),
                    0f, 0f, 1f,
                ),
            )
        }
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.drawColor(Color.BLACK)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        // The fill: a tiny copy drawn large with filtering is a blur.
        val shrink = BLUR_PIXELS.toDouble() / max(bitmap.width, bitmap.height)
        val tiny = bitmap.scale(
            max(1, (bitmap.width * shrink).roundToInt()),
            max(1, (bitmap.height * shrink).roundToInt()),
            filter = true,
        )
        val fill = Matrix(matrix).apply {
            preScale(
                bitmap.width.toFloat() / tiny.width,
                bitmap.height.toFloat() / tiny.height,
            )
        }
        // Larger than the frame, so its blurred edges are outside.
        canvas.save()
        canvas.scale(FILL_GROW, FILL_GROW, width / 2f, height / 2f)
        canvas.drawBitmap(tiny, fill, paint)
        canvas.restore()
        canvas.drawColor(Color.argb((FILL_DIM * OPAQUE).roundToInt(), 0, 0, 0))
        canvas.drawBitmap(bitmap, matrix, paint)
        if (tiny !== bitmap) tiny.recycle()
        return result
    }

    private const val FILL_GROW = 1.6f
}
