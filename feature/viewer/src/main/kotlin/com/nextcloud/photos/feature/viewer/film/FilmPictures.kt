/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.film

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.media.FaceDetector
import androidx.core.graphics.scale
import com.nextcloud.photos.core.domain.films.FilmCrop
import com.nextcloud.photos.core.model.MediaItem
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The pictures of a memory film: a photo's (or a video's) preview as a software bitmap at most [maxPixels] on its long
 * edge, or null when it cannot be loaded (offline, no preview). The app loads them through its image cache.
 */
fun interface FilmPictures {
    suspend fun load(item: MediaItem, maxPixels: Int): Bitmap?

    companion object {
        /** Nothing loads (previews, tests): pictures show as black. */
        val None = FilmPictures { _, _ -> null }
    }
}

/** A loaded picture of the film: the bitmap, a small blurred copy for the fill around it, and where to look. */
class FilmPicture(val bitmap: Bitmap, val blurred: Bitmap, val focus: FilmCrop?) {
    val aspectRatio: Double get() = bitmap.width.toDouble() / bitmap.height

    companion object {
        /** Prepares [bitmap]: the blurred fill and the faces to look at (on this device, as iOS). */
        fun of(bitmap: Bitmap, findFaces: Boolean = true): FilmPicture =
            FilmPicture(bitmap, blur(bitmap), if (findFaces) FilmFocus.faces(bitmap) else null)

        /** A soft copy: shrunk to a few dozen pixels and drawn large with filtering, it is a blur. */
        private fun blur(bitmap: Bitmap): Bitmap {
            val scale = BLUR_PIXELS.toDouble() / max(bitmap.width, bitmap.height)
            val width = max(1, (bitmap.width * scale).roundToInt())
            val height = max(1, (bitmap.height * scale).roundToInt())
            // Twice down: smoother than one big step.
            val half = bitmap.scale(width * 2, height * 2, filter = true)
            return half.scale(width, height, filter = true).also { if (it !== half) half.recycle() }
        }

        private const val BLUR_PIXELS = 24
    }
}

/**
 * Where a film's camera looks (as iOS, which uses Vision's face rectangles): the faces Android's own face detector
 * finds on the device (no Play Services, works in the generic build too), the larger ones with room around them; null
 * without faces (the camera then moves around the middle).
 */
object FilmFocus {
    private const val DETECT_PIXELS = 480
    private const val MAX_FACES = 8
    private const val FACE_WIDTH_PER_EYES = 2.4
    private const val FACE_HEIGHT_PER_EYES = 3.0
    private const val SMALLER_FACES = 0.5
    private const val ROOM = 1.6

    /** The eyes are about a third down the face. */
    private const val EYES_FROM_TOP = 1.0 / 3

    fun faces(bitmap: Bitmap): FilmCrop? {
        val scale = DETECT_PIXELS.toDouble() / max(bitmap.width, bitmap.height)
        // The detector needs an even width and RGB 565.
        val width = ((bitmap.width * minOf(1.0, scale)).roundToInt() / 2 * 2).coerceAtLeast(2)
        val height = (bitmap.height * width.toDouble() / bitmap.width).roundToInt().coerceAtLeast(1)
        val small = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
        Canvas(small).drawBitmap(bitmap, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
        val found = arrayOfNulls<FaceDetector.Face>(MAX_FACES)
        val count = runCatching { FaceDetector(width, height, MAX_FACES).findFaces(small, found) }.getOrDefault(0)
        small.recycle()
        val faces = found.take(count).filterNotNull().map { face ->
            val middle = android.graphics.PointF().also(face::getMidPoint)
            val eyes = face.eyesDistance().toDouble()
            val faceWidth = eyes * FACE_WIDTH_PER_EYES / width
            val faceHeight = eyes * FACE_HEIGHT_PER_EYES / height
            FilmCrop(
                middle.x / width - faceWidth / 2,
                middle.y / height - faceHeight * EYES_FROM_TOP,
                faceWidth,
                faceHeight,
            )
        }
        val largest = faces.maxOfOrNull { it.width } ?: return null
        return faces.filter { it.width >= largest * SMALLER_FACES }.reduce(FilmCrop::union).expanded(ROOM)
    }
}
