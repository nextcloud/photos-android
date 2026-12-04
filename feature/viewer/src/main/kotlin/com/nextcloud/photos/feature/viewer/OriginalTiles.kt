/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * The geometry of originals in the viewer (SPEC §5.4, §7.2): when the zoom goes beyond the 4096 preview, which part of
 * the original is on screen, at which subsampling, in which tiles, and where those are in the file when the camera
 * stored the photo turned (EXIF orientation). All in the page's own (unzoomed) coordinates, as drawn under
 * [zoomable]'s graphics layer.
 */
internal object OriginalTiles {
    /** The largest edge of the server's biggest preview. */
    const val PREVIEW_EDGE = 4096

    /** Edge of a decoded tile in bitmap pixels. */
    const val TILE_EDGE = 512

    /** Beyond the preview by this much before the original is worth loading (the preview still looks sharp). */
    private const val SHARPNESS_TOLERANCE = 1.1f

    /** Where a photo of [image] pixels lies when fitted, centred, into a page of [container]. */
    fun fitRect(container: Size, image: IntSize): Rect {
        if (image.width <= 0 || image.height <= 0 || container.isEmpty()) return Rect.Zero
        val scale = min(container.width / image.width, container.height / image.height)
        val width = image.width * scale
        val height = image.height * scale
        val left = (container.width - width) / 2
        val top = (container.height - height) / 2
        return Rect(left, top, left + width, top + height)
    }

    /**
     * Whether the photo at [scale] shows more pixels than the 4096 preview has: the original is sharper then. Photos
     * no bigger than the preview never need it.
     */
    fun beyondPreview(container: Size, image: IntSize, scale: Float): Boolean {
        val longest = max(image.width, image.height)
        if (longest <= PREVIEW_EDGE) return false
        val fitted = fitRect(container, image)
        if (fitted.isEmpty) return false
        val previewWidth = image.width * PREVIEW_EDGE.toFloat() / longest
        return fitted.width * scale > previewWidth * SHARPNESS_TOLERANCE
    }

    /**
     * The part of the page that is on screen, in page coordinates, with the page drawn at [scale] around its centre
     * and moved by [offset] (as [ZoomState] does).
     */
    fun visibleRect(container: Size, scale: Float, offset: Offset): Rect {
        val center = Offset(container.width / 2, container.height / 2)
        fun toPage(screen: Offset) = center + (screen - center - offset) / scale
        val topLeft = toPage(Offset.Zero)
        val bottomRight = toPage(Offset(container.width, container.height))
        return Rect(topLeft, bottomRight)
    }

    /**
     * The power of two to subsample by so that one decoded pixel covers at most one screen pixel ([screenPerImage] is
     * how many screen pixels one image pixel takes).
     */
    fun sampleSize(screenPerImage: Float): Int {
        var sample = 1
        while (screenPerImage * sample * 2 <= 1f) sample *= 2
        return sample
    }

    /**
     * The tiles (in the turned image's pixels) to decode at [sample] that cover [visible] of an image of [image]
     * pixels. A tile spans [TILE_EDGE] × [sample] image pixels.
     */
    fun tiles(image: IntSize, visible: IntRect, sample: Int): List<Tile> {
        val span = TILE_EDGE * sample
        val area = visible.intersect(IntRect(0, 0, image.width, image.height))
        if (area.width <= 0 || area.height <= 0) return emptyList()
        val columns = area.left / span..(area.right - 1) / span
        val rows = area.top / span..(area.bottom - 1) / span
        return rows.flatMap { row ->
            columns.map { column ->
                val left = column * span
                val top = row * span
                Tile(
                    sample = sample,
                    column = column,
                    row = row,
                    rect = IntRect(left, top, min(left + span, image.width), min(top + span, image.height)),
                )
            }
        }
    }

    /**
     * The tiles for the page shown as [visibleRect] tells, of a photo fitted at [fitted] with [image] pixels (turned),
     * or none when nothing of it is visible.
     */
    fun visibleTiles(fitted: Rect, image: IntSize, visible: Rect, scale: Float): List<Tile> {
        if (fitted.isEmpty || image.width <= 0) return emptyList()
        val pagePerImage = fitted.width / image.width
        val area = visible.intersect(fitted)
        if (area.isEmpty) return emptyList()
        val imageArea = IntRect(
            floor((area.left - fitted.left) / pagePerImage).toInt(),
            floor((area.top - fitted.top) / pagePerImage).toInt(),
            ceil((area.right - fitted.left) / pagePerImage).toInt(),
            ceil((area.bottom - fitted.top) / pagePerImage).toInt(),
        )
        return tiles(image, imageArea, sampleSize(pagePerImage * scale))
    }

    /** Where [tile] is drawn on the page, for a photo fitted at [fitted] with [image] pixels. */
    fun pageRect(tile: Tile, fitted: Rect, image: IntSize): Rect {
        val pagePerImage = fitted.width / image.width
        return Rect(
            fitted.left + tile.rect.left * pagePerImage,
            fitted.top + tile.rect.top * pagePerImage,
            fitted.left + tile.rect.right * pagePerImage,
            fitted.top + tile.rect.bottom * pagePerImage,
        )
    }

    /** The size of the photo as shown, for a file of [raw] pixels stored with EXIF [orientation]. */
    fun orientedSize(raw: IntSize, orientation: Int): IntSize =
        if (swapsAxes(orientation)) IntSize(raw.height, raw.width) else raw

    /**
     * The rectangle in the file's pixels (as stored, of [raw] size) that holds [rect] of the photo as shown, for EXIF
     * [orientation] 1–8.
     */
    fun rawRect(rect: IntRect, raw: IntSize, orientation: Int): IntRect {
        val (x1, y1) = rawPoint(rect.left, rect.top, raw, orientation)
        val (x2, y2) = rawPoint(rect.right, rect.bottom, raw, orientation)
        return IntRect(min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2))
    }

    /** Where the shown point (x, y) is in the stored file (edges, so `width - x` without −1). */
    @Suppress("MagicNumber") // The EXIF orientation values.
    private fun rawPoint(x: Int, y: Int, raw: IntSize, orientation: Int): Pair<Int, Int> = when (orientation) {
        2 -> raw.width - x to y
        3 -> raw.width - x to raw.height - y
        4 -> x to raw.height - y
        5 -> y to x
        6 -> y to raw.height - x
        7 -> raw.width - y to raw.height - x
        8 -> raw.width - y to x
        else -> x to y
    }

    /** EXIF orientations 5–8 store the photo turned by a quarter. */
    @Suppress("MagicNumber")
    fun swapsAxes(orientation: Int): Boolean = orientation in 5..8
}

/** A piece of the original: [rect] in the photo's pixels as shown, decoded at 1/[sample]. */
internal data class Tile(val sample: Int, val column: Int, val row: Int, val rect: IntRect)

/**
 * Formats Android's [android.graphics.BitmapRegionDecoder] can read a part of (SPEC §5.4). Others (RAW, TIFF, GIF)
 * keep the 4096 preview, so their originals are never downloaded for zooming. HEIF and AVIF depend on the Android
 * version; a file that still cannot be opened falls back to the preview as well.
 */
internal object RegionDecoding {
    private const val ANDROID_P = 28
    private const val ANDROID_S = 31

    fun supported(mimeType: String, sdk: Int): Boolean = when (mimeType.lowercase()) {
        "image/jpeg", "image/jpg", "image/pjpeg", "image/png", "image/webp" -> true
        "image/heic", "image/heif" -> sdk >= ANDROID_P
        "image/avif" -> sdk >= ANDROID_S
        else -> false
    }
}
