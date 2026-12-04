/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.media.ExifInterface
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize
import com.nextcloud.photos.core.logging.PhotosLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * An original opened for decoding parts of it (SPEC §5.4): [BitmapRegionDecoder] on the file, with the EXIF
 * orientation the camera stored it with. One decode at a time; [close] waits for a running one.
 */
internal class RegionSource private constructor(private val decoder: BitmapRegionDecoder, val orientation: Int) {
    private val lock = Mutex()
    private var closed = false

    val raw = IntSize(decoder.width, decoder.height)

    /** The photo's size as shown (turned by its orientation). */
    val size: IntSize = OriginalTiles.orientedSize(raw, orientation)

    /** [tile] as a bitmap turned like the photo is shown, or null when the decoder could not read it. */
    suspend fun decode(tile: Tile): Bitmap? = lock.withLock {
        if (closed) return@withLock null
        withContext(decodeDispatcher) {
            val region = OriginalTiles.rawRect(tile.rect, raw, orientation)
            val options = BitmapFactory.Options().apply { inSampleSize = tile.sample }
            val bitmap = runCatching { decoder.decodeRegion(region.toAndroid(), options) }.getOrNull()
            bitmap?.let { turned(it, orientation) }
        }
    }

    /** Frees the decoder once a running decode is done; safe to call from a scope that is going away. */
    fun close() {
        closeScope.launch {
            lock.withLock {
                closed = true
                decoder.recycle()
            }
        }
    }

    companion object {
        @OptIn(ExperimentalCoroutinesApi::class)
        private val decodeDispatcher = Dispatchers.IO.limitedParallelism(2)
        private val closeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** Opens [file], or null when Android cannot decode parts of its format (the preview stays). */
        suspend fun open(file: File): RegionSource? = withContext(Dispatchers.IO) {
            val decoder = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    BitmapRegionDecoder.newInstance(file.path)
                } else {
                    @Suppress("DEPRECATION")
                    BitmapRegionDecoder.newInstance(file.path, false)
                }
            } catch (e: IOException) {
                PhotosLog.w(TAG, "Original cannot be decoded in parts: ${e.message}")
                null
            } ?: return@withContext null
            val orientation = runCatching {
                ExifInterface(
                    file.path,
                ).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            RegionSource(decoder, orientation)
        }

        private const val TAG = "OriginalImage"
    }
}

private fun IntRect.toAndroid() = android.graphics.Rect(left, top, right, bottom)

/** [bitmap] turned and mirrored as EXIF [orientation] says (as Glide's TransformationUtils). */
@Suppress("MagicNumber") // The EXIF orientation values and quarter turns.
private fun turned(bitmap: Bitmap, orientation: Int): Bitmap {
    val matrix = Matrix()
    when (orientation) {
        2 -> matrix.setScale(-1f, 1f)
        3 -> matrix.setRotate(180f)
        4 -> matrix.apply { setRotate(180f) }.postScale(-1f, 1f)
        5 -> matrix.apply { setRotate(90f) }.postScale(-1f, 1f)
        6 -> matrix.setRotate(90f)
        7 -> matrix.apply { setRotate(-90f) }.postScale(-1f, 1f)
        8 -> matrix.setRotate(-90f)
        else -> return bitmap
    }
    val result = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    if (result !== bitmap) bitmap.recycle()
    return result
}

/**
 * The visible part of the original over the preview, at the resolution the zoom needs (SPEC §5.4, §7.2): tiles of the
 * visible area are decoded once the zoom rests, finer tiles are drawn over coarser ones, and tiles that left the screen
 * or the current resolution are dropped. Drawn in page coordinates under the zoom's graphics layer, so the tiles move
 * with the preview while the fingers are down.
 */
@Composable
internal fun OriginalImage(source: RegionSource, zoom: ZoomState, modifier: Modifier = Modifier) {
    var container by remember { mutableStateOf(Size.Zero) }
    val tiles = remember(source) { mutableStateMapOf<Tile, Bitmap>() }
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    LaunchedEffect(source) {
        snapshotFlow { Triple(container, zoom.scale, zoom.offset) }.collectLatest { (size, scale, offset) ->
            delay(SETTLE_MS)
            val fitted = OriginalTiles.fitRect(size, source.size)
            val visible = OriginalTiles.visibleRect(size, scale, offset)
            val wanted = OriginalTiles.visibleTiles(fitted, source.size, visible, scale)
            // Tiles that left the screen go first, so panning around does not pile them up.
            tiles.keys.filter { tile -> !OriginalTiles.pageRect(tile, fitted, source.size).overlaps(visible) }
                .forEach { tiles.remove(it) }
            wanted.filter { it !in tiles }.forEach { tile -> source.decode(tile)?.let { tiles[tile] = it } }
            // Everything of the current view is there: drop what is no longer needed.
            (tiles.keys - wanted.toSet()).forEach { tiles.remove(it) }
        }
    }
    DisposableEffect(source) { onDispose { tiles.clear() } }
    Canvas(modifier.onSizeChanged { container = it.toSize() }) {
        val fitted = OriginalTiles.fitRect(size, source.size)
        if (fitted.isEmpty) return@Canvas
        drawIntoCanvas { canvas ->
            // Coarse first, so finer tiles cover them.
            tiles.entries.sortedByDescending { it.key.sample }.forEach { (tile, bitmap) ->
                val rect = OriginalTiles.pageRect(tile, fitted, source.size)
                canvas.nativeCanvas.drawBitmap(bitmap, null, RectF(rect.left, rect.top, rect.right, rect.bottom), paint)
            }
        }
    }
}

/** How long the zoom rests before tiles are decoded. */
private const val SETTLE_MS = 60L
